// Conversación con Avelino (#100, #107): the phase machine of a Consulta. Pure: the model, the search and the photo
// loader come in as parameters, and the caller (index.ts) claims the message, appends `messages` to the stored
// history and saves the turn. Claude proposes one action per turn; the server validates it against the phase and
// applies the caps (3 questions, 2 searches per Consulta, one search per turn, refs p1…pN, date tomorrow…+60 days).
// Any failure of the model gives the safe response of the phase.
import { TRADES } from "../_shared/catalogue.ts";
import { addDays, daysBetween, isIsoDate, longDate } from "./dates.ts";
import { isProblemType, type ProblemType, tradeOf } from "./problem_types.ts";
import {
  type Action,
  ACTIONS,
  type ApiMessage,
  buildRequest,
  type ClaudeRequest,
  type ContentBlock,
  type PhotoLoader,
  PROBLEM_MAX,
  SEARCH_TOOL_NAME,
  type Slot,
  SLOTS,
  type ToolUseBlock,
  URGENCIES,
} from "./prompt.ts";
import type { MinRating, Recommendation, Recommended } from "./recommendation.ts";
import { type Danger, dangerIn, safetyAdvice } from "./safety.ts";

export const PHASES = [
  "saludo",
  "aclarando",
  "recomendando",
  "fecha",
  "preparada",
  "sin_resultados",
  "fuera_de_oficio",
  "derivada",
] as const;
export type Phase = typeof PHASES[number];

export const MAX_QUESTIONS = 3;
export const MAX_SEARCHES = 2;
export const MAX_DAYS_AHEAD = 60;
export const SLOT_HOURS: Record<Slot, [string, string]> = { manana: ["09:00", "14:00"], tarde: ["15:00", "20:00"] };

/** Phases where the client is still describing the problem (side exits included: they can keep writing). */
const CLARIFYING: Phase[] = ["aclarando", "sin_resultados", "fuera_de_oficio", "derivada"];
const ALLOWED: Record<Phase, Action[]> = {
  saludo: ["preguntar", "responder", "recomendar", "sin_resultados", "fuera_de_oficio"],
  aclarando: ["preguntar", "responder", "recomendar", "sin_resultados", "fuera_de_oficio"],
  sin_resultados: ["preguntar", "responder", "recomendar", "sin_resultados", "fuera_de_oficio"],
  fuera_de_oficio: ["preguntar", "responder", "recomendar", "sin_resultados", "fuera_de_oficio"],
  derivada: ["preguntar", "responder", "recomendar", "sin_resultados", "fuera_de_oficio"],
  recomendando: ["preguntar", "responder", "recomendar", "sin_resultados", "elegir"],
  fecha: ["pedir_fecha", "preparar", "responder"],
  preparada: ["responder"],
};

// ---------------------------------------------------------------- Types

/** A recommended professional as the app shows it: the data of its motive plus its reference in this Consulta. */
export interface Card extends Recommended {
  ref: string;
}

export interface Diagnosis {
  oficio: string | null;
  tipo_problema: ProblemType | null;
  /** First person, ≤ 600 characters: the problem of the appointment request. */
  resumen: string;
  urgencia: string;
}

/** Saved as `p_state` with each turn and returned by the next claim as `state` (null → initialState()). */
export interface ConsultationState {
  phase: Phase;
  questions: number;
  searches: number;
  next_ref: number;
  /** Every reference given in this Consulta → profile_id. The model only ever sees the references. */
  refs: Record<string, string>;
  /** Profiles already shown: never recommended again in this Consulta. */
  shown: string[];
  /** The cards of the last recommendation. */
  recommended: Card[];
  /** Problem type of the last search (the experience on the cards refers to it). */
  problem_type: ProblemType | null;
  relaxed_min_rating: boolean;
  /** References the client chose. */
  chosen: string[];
  diagnosis: Diagnosis;
  date: string | null;
  slot: Slot | null;
}

/** A photo already uploaded to the avelino-photos bucket and accepted by the claim. */
export interface Photo {
  path: string;
  media_type: string;
}

export type TurnInput =
  | { type: "mensaje"; text: string; photos?: Photo[] }
  | { type: "elegir"; refs: string[] }
  | { type: "fijar_cita"; fecha: string; franja: Slot }
  /** «Ninguno me convence». */
  | { type: "rechazar"; text?: string };

export interface TurnContext {
  /** Europe/Madrid, YYYY-MM-DD (claim context.today). */
  today: string;
  /** Name of the home's concejo; only sent in the first message of the Consulta. */
  concejo: string | null;
  /** Every stored api_message of the Consulta, in order (claim history). */
  history: ApiMessage[];
}

export interface Usage {
  input_tokens?: number;
  output_tokens?: number;
  cache_read_input_tokens?: number;
  cache_creation_input_tokens?: number;
}
/** What POST /v1/messages answers (only the fields used). */
export interface ClaudeResponse {
  content: ContentBlock[];
  stop_reason: string | null;
  usage?: Usage;
}

/** Claude or the simulated script. The real one sends `body` as is and throws on HTTP or network errors. */
export interface ConversationModel {
  readonly simulated: boolean;
  create(body: ClaudeRequest): Promise<ClaudeResponse>;
}

export interface SearchRequest {
  trade: string;
  problemType: ProblemType | null;
  minRating: MinRating | null;
  shown: string[];
}
/** recommendProfessionals with the client's home already bound. */
export type Searcher = (req: SearchRequest) => Promise<Recommendation>;

export interface TurnDeps {
  model: ConversationModel;
  search: Searcher;
  loadPhoto: PhotoLoader;
}

/** The shared draft of the appointment requests (#99). */
export interface ProposedRequest {
  problem: string;
  problem_type: ProblemType | null;
  date: string | null;
  slot: Slot | null;
  start_time: string | null;
  end_time: string | null;
  profile_ids: string[];
}

/** What the app shows for this turn. */
export interface TurnView {
  message: string;
  /** Shown highlighted before the message. */
  safety: string | null;
  phase: Phase;
  /** Cards shown in this turn (null when the turn shows none). */
  recommended: Card[] | null;
  problem_type: ProblemType | null;
  relaxed_min_rating: boolean;
  /** In phases fecha and preparada. */
  request: ProposedRequest | null;
  /** Trade of the diagnosis, to open the Búsqueda with it (derivada, sin_resultados). */
  trade: string | null;
}

export interface TurnResult {
  state: ConsultationState;
  view: TurnView;
  /** Raw messages to append to the stored history, exactly as they will be sent back to Claude. */
  messages: ApiMessage[];
  called_model: boolean;
  /** The text came from the simulated script. */
  simulated: boolean;
  /** The model failed or its output did not validate: the server answered. */
  safe: boolean;
  usage: Usage | null;
}

/** A button the phase does not allow, or with invalid data. */
export class TurnInputError extends Error {
  constructor(reason: string) {
    super(reason);
  }
}

export function initialState(): ConsultationState {
  return {
    phase: "saludo",
    questions: 0,
    searches: 0,
    next_ref: 1,
    refs: {},
    shown: [],
    recommended: [],
    problem_type: null,
    relaxed_min_rating: false,
    chosen: [],
    diagnosis: { oficio: null, tipo_problema: null, resumen: "", urgencia: "no_se" },
    date: null,
    slot: null,
  };
}

/** Whether the input goes to the model (and so spends a message of the day): the caller claims with p_counts. */
export function needsModel(state: ConsultationState, input: TurnInput): boolean {
  if (input.type === "mensaje") return true;
  // Out of its phase it is refused by turn(): it must not spend a message first.
  if (input.type === "rechazar") return state.phase === "recomendando" && state.searches < MAX_SEARCHES;
  return false;
}

// ---------------------------------------------------------------- Turn

export function turn(
  state: ConsultationState,
  ctx: TurnContext,
  input: TurnInput,
  deps: TurnDeps,
): Promise<TurnResult> {
  const s: ConsultationState = structuredClone(state);
  if (s.phase === "saludo") s.phase = "aclarando";
  switch (input.type) {
    case "elegir": {
      const refs = [...new Set(input.refs)];
      if (s.phase !== "recomendando") throw new TurnInputError("action_not_allowed");
      if (!refs.length || !refs.every((r) => s.recommended.some((c) => c.ref === r))) {
        throw new TurnInputError("invalid_refs");
      }
      const text = choose(s, refs);
      return buttonTurnAsync(s, `[El cliente elige en las tarjetas: ${refs.join(", ")}]`, text);
    }
    case "fijar_cita": {
      if (s.phase !== "fecha") throw new TurnInputError("action_not_allowed");
      if (!dateInRange(ctx.today, input.fecha) || !SLOTS.includes(input.franja)) {
        throw new TurnInputError("invalid_date");
      }
      s.date = input.fecha;
      s.slot = input.franja;
      s.phase = "preparada";
      return buttonTurnAsync(s, `[El cliente elige fecha ${input.fecha} y franja ${input.franja}]`, preparedText(s));
    }
    case "rechazar": {
      if (s.phase !== "recomendando") throw new TurnInputError("action_not_allowed");
      const text = (input.text ?? "").trim();
      if (s.searches >= MAX_SEARCHES) {
        s.phase = "derivada";
        const name = TRADE_NAMES[s.diagnosis.oficio ?? ""];
        return buttonTurnAsync(
          s,
          `[El cliente rechaza a todos otra vez] ${text}`.trim(),
          `Vaya, no te he dado con el adecuado. En la Búsqueda puedes ver a todos los de ${
            name ?? "la zona"
          } con tus propios filtros.`,
        );
      }
      return modelTurn(s, ctx, `[El cliente no quiere a ninguno de los recomendados] ${text}`.trim(), [], deps);
    }
    case "mensaje":
      return modelTurn(s, ctx, input.text.trim(), input.photos ?? [], deps);
  }
}

/**
 * The fixed notice when the claim answers avelino_daily_limit or avelino_consultation_full: no model, nothing added
 * to the history, the phase unchanged (choosing, fixing the date and sending keep working).
 */
export function limitNotice(state: ConsultationState, reason: "daily" | "consultation" = "daily"): TurnResult {
  const s = structuredClone(state);
  return result(
    s,
    {
      message: reason === "daily"
        ? "Por hoy ya hemos hablado bastante. Mañana seguimos donde lo dejamos; mientras, tienes la Búsqueda de la app."
        : "En esta Consulta ya no me caben más mensajes. Puedes seguir con los botones que tengas a mano o empezar " +
          "otra Consulta.",
      safety: null,
    },
    [],
    { called: false, simulated: false, safe: false, usage: null },
  );
}

/** Spanish name of each trade, for the texts. */
export const TRADE_NAMES: Record<string, string> = {
  plumbing: "fontanería",
  electrical: "electricidad",
  carpentry: "carpintería",
  painting: "pintura",
  masonry: "albañilería",
  general: "reparaciones generales",
  cleaning: "limpieza",
};

function dateInRange(today: string, date: unknown): date is string {
  if (!isIsoDate(date)) return false;
  const days = daysBetween(today, date);
  return days >= 1 && days <= MAX_DAYS_AHEAD;
}

function choose(s: ConsultationState, refs: string[]): string {
  s.chosen = s.recommended.filter((c) => refs.includes(c.ref)).map((c) => c.ref);
  s.phase = "fecha";
  const n = s.chosen.length;
  return `Buena elección. ¿Qué día te vendría bien${
    n > 1 ? ` (les propongo a los ${n} el mismo día)` : ""
  }? ¿Mejor por la mañana (9 a 14) o por la tarde (15 a 20)?`;
}

function preparedText(s: ConsultationState): string {
  const n = s.chosen.length;
  return `Te dejo ${n > 1 ? `preparadas ${n} solicitudes` : "preparada la solicitud"} para el ${
    longDate(s.date!)
  } por la ${s.slot === "manana" ? "mañana" : "tarde"}. Revísala${n > 1 ? "s" : ""} y envíala${
    n > 1 ? "s" : ""
  } tú; el profesional te confirmará.`;
}

const serverText = (reply: string, s?: ConsultationState): ContentBlock => ({
  type: "text",
  text: JSON.stringify({
    respuesta_del_servidor: reply,
    recomendados: s ? s.recommended.map((c) => ({ ref: c.ref, nombre: c.name })) : undefined,
  }),
});

const buttonTurnAsync = (s: ConsultationState, userText: string, reply: string) =>
  Promise.resolve(buttonTurn(s, userText, reply));

/** A button handled by the server: the history records it so the next turn knows. */
function buttonTurn(s: ConsultationState, userText: string, reply: string): TurnResult {
  return result(s, { message: reply, safety: null }, [
    { role: "user", content: [{ type: "text", text: userText }] },
    { role: "assistant", content: [serverText(reply)] },
  ], { called: false, simulated: false, safe: false, usage: null });
}

function result(
  s: ConsultationState,
  shown: { message: string; safety: string | null; cards?: Card[] },
  messages: ApiMessage[],
  meta: { called: boolean; simulated: boolean; safe: boolean; usage: Usage | null },
): TurnResult {
  const request = s.phase === "fecha" || s.phase === "preparada"
    ? {
      problem: s.diagnosis.resumen.slice(0, PROBLEM_MAX),
      problem_type: s.problem_type,
      date: s.date,
      slot: s.slot,
      start_time: s.slot ? SLOT_HOURS[s.slot][0] : null,
      end_time: s.slot ? SLOT_HOURS[s.slot][1] : null,
      profile_ids: s.chosen.map((r) => s.refs[r]),
    }
    : null;
  return {
    state: s,
    view: {
      message: shown.message,
      safety: shown.safety,
      phase: s.phase,
      recommended: shown.cards ?? null,
      problem_type: s.problem_type,
      relaxed_min_rating: s.relaxed_min_rating,
      request,
      trade: s.diagnosis.oficio,
    },
    messages,
    called_model: meta.called,
    simulated: meta.simulated,
    safe: meta.safe,
    usage: meta.usage,
  };
}

function serverNote(s: ConsultationState, today: string): string {
  let note = `[Nota del servidor] Hoy es ${
    longDate(today)
  } (${today}). Fase: ${s.phase}. Preguntas usadas: ${s.questions} de ${MAX_QUESTIONS}. Búsquedas usadas: ${s.searches} de ${MAX_SEARCHES}.`;
  if (s.questions >= MAX_QUESTIONS && CLARIFYING.includes(s.phase)) {
    note += " No hagas más preguntas: llama ya a buscar_profesionales con lo que sepas o, si no sabes el oficio, dilo.";
  }
  if (s.phase === "recomendando") {
    note += ` Recomendados: ${s.recommended.map((c) => `${c.ref} ${c.name}`).join(", ")}.`;
  }
  if (s.phase === "fecha") {
    note += ` El cliente ya eligió: ${
      s.recommended.filter((c) => s.chosen.includes(c.ref)).map((c) => `${c.ref} ${c.name}`).join(", ")
    }. Falta fecha y franja. Mañana es ${addDays(today, 1)}.`;
  }
  return note;
}

// ---------------------------------------------------------------- Turns that go to the model

interface Outcome {
  output?: TurnOutput;
  failure?: string;
  /** The parsed output even when it did not validate (its diagnosis guides the safe response). */
  parsed?: unknown;
  searched: boolean;
  results: Card[];
}

interface TurnOutput {
  accion: Action;
  mensaje: string;
  seguridad: string | null;
  diagnostico: Diagnosis;
  recomendaciones: string[];
  elegidos: string[];
  cita: { fecha: string | null; franja: Slot | null };
}

async function modelTurn(
  s: ConsultationState,
  ctx: TurnContext,
  clientText: string,
  photos: Photo[],
  deps: TurnDeps,
): Promise<TurnResult> {
  const history = [...ctx.history];
  const added: ApiMessage[] = [];
  const push = (m: ApiMessage) => (history.push(m), added.push(m));
  const danger = dangerIn(clientText);
  const lines = [serverNote(s, ctx.today)];
  if (ctx.history.length === 0) lines.push(`[Contexto] Concejo de la casa: ${ctx.concejo ?? "desconocido"}.`);
  lines.push(clientText || "(el cliente envía la foto sin texto)");
  push({
    role: "user",
    content: [
      ...photos.map((p): ContentBlock => ({
        type: "image",
        source: { type: "storage", media_type: p.media_type, path: p.path },
      })),
      { type: "text", text: lines.join("\n") },
    ],
  });

  const usage: Usage = {};
  const addUsage = (u?: Usage) => {
    for (
      const k of ["input_tokens", "output_tokens", "cache_read_input_tokens", "cache_creation_input_tokens"] as const
    ) {
      if (u?.[k]) usage[k] = (usage[k] ?? 0) + u[k]!;
    }
  };
  const outcome = await converse(s, history, push, danger, ctx.today, deps, addUsage);
  const meta = { called: true, simulated: deps.model.simulated, safe: !!outcome.failure, usage };
  if (outcome.output) {
    const shown = apply(s, outcome.output, outcome.results);
    return result(s, { ...shown, safety: safetyAdvice(clientText, outcome.output.seguridad) }, added, meta);
  }
  const shown = await safeResponse(s, outcome, deps, danger);
  push({ role: "assistant", content: [serverText(shown.message, shown.cards ? s : undefined)] });
  return result(s, { ...shown, safety: safetyAdvice(clientText, null) }, added, meta);
}

/** Up to two requests: one search by tool call, then the final JSON. */
async function converse(
  s: ConsultationState,
  history: ApiMessage[],
  push: (m: ApiMessage) => void,
  danger: Danger | null,
  today: string,
  deps: TurnDeps,
  addUsage: (u?: Usage) => void,
): Promise<Outcome> {
  const outcome: Outcome = { searched: false, results: [] };
  for (let call = 0; call < 2; call++) {
    let response: ClaudeResponse;
    try {
      response = await deps.model.create(await buildRequest(history, deps.loadPhoto));
    } catch (e) {
      return { ...outcome, failure: `error: ${e instanceof Error ? e.message : e}` };
    }
    addUsage(response.usage);
    if (response.stop_reason === "refusal") return { ...outcome, failure: "refusal" };
    if (response.stop_reason === "max_tokens") return { ...outcome, failure: "max_tokens" };
    const content = Array.isArray(response.content) ? response.content : [];
    if (response.stop_reason === "tool_use") {
      const use = content.find((b): b is ToolUseBlock => b.type === "tool_use");
      if (!use) return { ...outcome, failure: "tool_use without block" };
      push({ role: "assistant", content });
      let toolResult: Record<string, unknown>;
      if (use.name !== SEARCH_TOOL_NAME) toolResult = { error: "Herramienta desconocida." };
      else if (outcome.searched || call > 0) {
        toolResult = { error: "Solo una búsqueda por turno. Responde ya con el JSON." };
      } else if (s.searches >= MAX_SEARCHES) toolResult = { error: "No quedan búsquedas en esta consulta." };
      else if (danger === "gas") toolResult = { error: "Con olor a gas no se busca: usa accion fuera_de_oficio." };
      else toolResult = await toolSearch(s, use.input, danger, deps, outcome);
      push({
        role: "user",
        content: [{
          type: "tool_result",
          tool_use_id: use.id,
          content: JSON.stringify(toolResult),
          is_error: "error" in toolResult,
        }],
      });
      continue;
    }
    const text = content.filter((b): b is { type: "text"; text: string } => b.type === "text").map((b) => b.text).join(
      "",
    );
    let parsed: unknown;
    try {
      parsed = JSON.parse(text);
    } catch {
      return { ...outcome, failure: "invalid_json" };
    }
    const error = validate(parsed, s, outcome, today);
    if (error) return { ...outcome, parsed, failure: `invalid_output: ${error}` };
    push({ role: "assistant", content });
    return { ...outcome, output: parsed as TurnOutput };
  }
  return { ...outcome, failure: "second tool call" };
}

/** Runs the search tool: the server adds the home, the shown profiles and the references. */
async function toolSearch(
  s: ConsultationState,
  input: unknown,
  danger: Danger | null,
  deps: TurnDeps,
  outcome: Outcome,
): Promise<Record<string, unknown>> {
  const i = (input ?? {}) as { oficio?: unknown; tipo_problema?: unknown; valoracion_minima?: unknown };
  if (typeof i.oficio !== "string" || !TRADES.includes(i.oficio)) return { error: "Oficio no válido." };
  const type = isProblemType(i.tipo_problema) && tradeOf(i.tipo_problema) === i.oficio ? i.tipo_problema : null;
  const minRating = danger === "electrical"
    ? null
    : i.valoracion_minima === 3 || i.valoracion_minima === 4
    ? i.valoracion_minima
    : null;
  const found = await search(s, i.oficio, type, minRating, deps);
  if (!found) return { error: "La búsqueda ha fallado. Responde sin recomendar." };
  outcome.searched = true;
  outcome.results = found.cards;
  return {
    resultados: found.cards.map((c) => ({
      ref: c.ref,
      nombre: c.name,
      valoracion: c.rating,
      resenas: c.review_count,
      experiencia_en_el_problema: c.experience,
      distancia_aprox_km: c.distance_band_m / 1000,
      en_su_concejo: c.in_zone,
      tiempo_de_respuesta: c.response_band,
    })),
    tipo_problema: found.problem_type,
    valoracion_minima_relajada: found.relaxed,
    nota: found.cards.length ? undefined : "Sin resultados: usa accion sin_resultados.",
  };
}

async function search(
  s: ConsultationState,
  trade: string,
  problemType: ProblemType | null,
  minRating: MinRating | null,
  deps: TurnDeps,
): Promise<{ cards: Card[]; problem_type: ProblemType | null; relaxed: boolean } | null> {
  let rec: Recommendation;
  try {
    rec = await deps.search({ trade, problemType, minRating, shown: [...s.shown] });
  } catch {
    return null;
  }
  s.searches++;
  const cards = rec.recommended.map((r) => ({ ...r, ref: `p${s.next_ref++}` }));
  for (const c of cards) s.refs[c.ref] = c.profile_id;
  if (cards.length) {
    s.problem_type = rec.problem_type;
    s.relaxed_min_rating = rec.relaxed_min_rating;
  }
  return { cards, problem_type: rec.problem_type, relaxed: rec.relaxed_min_rating };
}

/** Null when valid, or why not. */
function validate(o: unknown, s: ConsultationState, outcome: Outcome, today: string): string | null {
  if (!o || typeof o !== "object" || Array.isArray(o)) return "not an object";
  const out = o as Partial<TurnOutput>;
  if (!ACTIONS.includes(out.accion as Action)) return "unknown action";
  const action = out.accion as Action;
  if (typeof out.mensaje !== "string" || !out.mensaje.trim() || out.mensaje.length > 600) {
    return "empty or long message";
  }
  if (out.seguridad != null && typeof out.seguridad !== "string") return "bad safety";
  if (!ALLOWED[s.phase].includes(action)) return `action ${action} not allowed in ${s.phase}`;
  const d = out.diagnostico;
  if (!d || typeof d !== "object") return "no diagnosis";
  if (d.oficio != null && !TRADES.includes(d.oficio)) return "unknown trade";
  if (d.tipo_problema != null && !isProblemType(d.tipo_problema)) return "unknown problem type";
  if (typeof d.resumen !== "string" || d.resumen.length > PROBLEM_MAX) return "bad summary";
  if (!URGENCIES.includes(d.urgencia as typeof URGENCIES[number])) return "bad urgency";
  const capped = s.questions >= MAX_QUESTIONS && CLARIFYING.includes(s.phase);
  if (action === "preguntar" && capped) return "question over the cap";
  if (action === "responder" && capped && /\?\s*$/.test(out.mensaje)) {
    return "question disguised as an answer over the cap";
  }
  const refs = outcome.results.map((c) => c.ref);
  if (outcome.searched && refs.length && action !== "recomendar") return "results not recommended";
  if (action === "recomendar") {
    const recs = out.recomendaciones;
    if (!refs.length) return "recommends without results in this turn";
    if (!Array.isArray(recs) || recs.length !== refs.length || !refs.every((r) => recs.includes(r))) {
      return "recommendations do not match the results";
    }
  }
  if (action === "sin_resultados" && (!outcome.searched || refs.length)) {
    return "sin_resultados without an empty search";
  }
  if (action === "elegir") {
    const chosen = out.elegidos;
    if (!Array.isArray(chosen) || !chosen.length || !chosen.every((r) => s.recommended.some((c) => c.ref === r))) {
      return "invalid choice";
    }
  }
  if (action === "preparar") {
    if (!dateInRange(today, out.cita?.fecha)) return "date out of range";
    if (!SLOTS.includes(out.cita?.franja as Slot)) return "bad slot";
  }
  return null;
}

function apply(s: ConsultationState, o: TurnOutput, results: Card[]): { message: string; cards?: Card[] } {
  const d = o.diagnostico;
  s.diagnosis = {
    oficio: d.oficio ?? s.diagnosis.oficio,
    tipo_problema: d.tipo_problema && (!d.oficio || tradeOf(d.tipo_problema) === d.oficio)
      ? d.tipo_problema
      : s.diagnosis.tipo_problema,
    resumen: d.resumen.trim() || s.diagnosis.resumen,
    urgencia: d.urgencia,
  };
  let action = o.accion;
  if (action === "responder" && CLARIFYING.includes(s.phase) && /\?\s*$/.test(o.mensaje)) action = "preguntar";
  switch (action) {
    case "preguntar":
      s.questions++;
      break;
    case "responder":
      if (s.questions >= MAX_QUESTIONS && !s.diagnosis.oficio && (s.phase === "aclarando" || s.phase === "derivada")) {
        s.phase = "derivada";
      }
      break;
    case "recomendar":
      return { message: o.mensaje, cards: show(s, results) };
    case "sin_resultados":
      s.phase = "sin_resultados";
      break;
    case "fuera_de_oficio":
      s.phase = "fuera_de_oficio";
      break;
    case "elegir":
      choose(s, o.elegidos);
      break;
    case "pedir_fecha":
      break;
    case "preparar":
      s.date = o.cita.fecha;
      s.slot = o.cita.franja;
      s.phase = "preparada";
      break;
  }
  return { message: o.mensaje };
}

function show(s: ConsultationState, cards: Card[]): Card[] {
  s.recommended = cards;
  s.shown.push(...cards.map((c) => c.profile_id));
  s.chosen = [];
  s.phase = "recomendando";
  return cards;
}

/** Never hangs, never invents: what the server says when the model fails, by phase. */
async function safeResponse(
  s: ConsultationState,
  outcome: Outcome,
  deps: TurnDeps,
  danger: Danger | null,
): Promise<{ message: string; cards?: Card[] }> {
  const parsed = (outcome.parsed ?? {}) as { diagnostico?: { oficio?: unknown; tipo_problema?: unknown } };
  const parsedTrade = parsed.diagnostico?.oficio;
  const trade = typeof parsedTrade === "string" && TRADES.includes(parsedTrade) ? parsedTrade : s.diagnosis.oficio;
  const parsedType = parsed.diagnostico?.tipo_problema;
  const type = isProblemType(parsedType) ? parsedType : s.diagnosis.tipo_problema;
  const clarifying = CLARIFYING.includes(s.phase);
  const name = TRADE_NAMES[trade ?? ""];

  if (outcome.searched && outcome.results.length) {
    return { message: "Estos son los que mejor encajan cerca de tu casa:", cards: show(s, outcome.results) };
  }
  if (outcome.searched) {
    s.phase = "sin_resultados";
    return {
      message: `Ahora mismo no encuentro profesionales de ${name} cerca de tu casa. Prueba la Búsqueda de la app.`,
    };
  }
  const askedOverCap = (outcome.failure ?? "").includes("over the cap");
  if (
    clarifying && trade && danger !== "gas" && (s.questions >= 1 || askedOverCap) && s.searches < MAX_SEARCHES
  ) {
    s.diagnosis.oficio = trade;
    const found = await search(s, trade, type && tradeOf(type) === trade ? type : null, null, deps);
    if (found?.cards.length) {
      return {
        message: `Con lo que me has contado, estos profesionales de ${name} encajan cerca de tu casa:`,
        cards: show(s, found.cards),
      };
    }
    if (found) {
      s.phase = "sin_resultados";
      return {
        message: `Ahora mismo no encuentro profesionales de ${name} cerca de tu casa. Prueba la Búsqueda de la app.`,
      };
    }
  }
  if (clarifying && s.questions >= MAX_QUESTIONS) {
    s.phase = "derivada";
    return {
      message:
        "No acabo de dar con quién te lo arregla. Puedes mirar en la Búsqueda de la app o contármelo de otra forma.",
    };
  }
  if (clarifying) {
    return {
      message: "Perdona, no te he entendido bien. ¿Me cuentas en una frase qué pasa y en qué parte de la casa?",
    };
  }
  if (s.phase === "fecha") {
    return { message: "¿Qué día te viene bien y prefieres mañana (9 a 14) o tarde (15 a 20)? Puedes elegirlo abajo." };
  }
  return { message: "Perdona, se me ha cruzado algo. ¿Me lo repites?" };
}
