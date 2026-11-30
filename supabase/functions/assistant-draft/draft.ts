// Asistente (#92): prepares a draft (chat reply or proposal) for a Pro Asistente professional. It never sends
// anything; the app puts the draft in the editable box or form. Order: claim (plan and daily limit, on the server),
// then context, then Claude. Without a client (no ANTHROPIC_API_KEY) or on any error or unusable answer, a simulated
// draft marked `simulated: true` is returned instead, so the button never hangs.
//
// Privacy: the context from the database never selects the client's address, contact phone or name, and the database
// already scrubs them from free text the client typed (messages, problem); those terms never reach this function.
// scrub() runs again here as a second guard against anything that looks like a phone number.

export const MODEL = "claude-haiku-5-5";
export type DraftKind = "message" | "proposal";
export type DraftReason = "assistant_plan_required" | "assistant_daily_limit" | "permission_denied" | "invalid_input";

export class DraftError extends Error {
  constructor(readonly reason: DraftReason) { super(reason); }
}

export interface Quota { used: number; limit: number; remaining: number }
export interface ContextMessage { author: "client" | "professional"; text: string; at: string; photo: string | null }
export interface StoredContext {
  context: {
    messages: ContextMessage[];
    profile: { name: string; trades: string[]; services: string[]; prices: unknown[] } | null;
    appointment: { problem: string; requested_start: string; requested_end: string; stage: string } | null;
    agenda: { default_duration_minutes: number | null; free: { start: string; end: string }[] };
  };
  /** Extra terms to scrub; the database never sends them (it scrubs itself), tests may. */
  redact?: string[];
}

/** Database boundary: RPCs run with the professional's own session. */
export interface DraftStore {
  claim(conversationId: string, kind: DraftKind): Promise<Quota>;
  context(conversationId: string): Promise<StoredContext>;
  photo(path: string): Promise<{ media_type: string; data: string } | null>;
}

/** Claude Messages API boundary: the real HTTP client in production, a fake in tests. */
export interface ClaudeClient {
  create(body: Record<string, unknown>): Promise<unknown>;
}

export interface ProposalFields { scope: string; amount_cents: number | null; start_at: string | null; duration_minutes: number }
export interface Draft {
  kind: DraftKind;
  simulated: boolean;
  remaining: number;
  text?: string;
  proposal?: ProposalFields;
}

const MAX_PHOTOS = 3;

function escape(term: string): string {
  return term.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function label(term: string): string {
  if (/^[+\d\s]+$/.test(term)) return "[teléfono]";
  if (/\d/.test(term)) return "[dirección]";
  return "[nombre]";
}

/** Removes every private term and anything that looks like a phone number (9 or more digits) from free text. */
export function scrub(text: string, redact: string[]): string {
  let out = text;
  for (const term of [...redact].filter((t) => t.trim().length >= 3).sort((a, b) => b.length - a.length)) {
    out = out.replace(new RegExp(escape(term.trim()), "giu"), label(term));
  }
  return out.replace(/\+?\d(?:[\s.\-]?\d){8,}/g, "[teléfono]");
}

function safeContext(stored: StoredContext) {
  const { context } = stored;
  const redact = stored.redact ?? [];
  return {
    messages: context.messages.map((m) => ({ author: m.author, at: m.at, text: scrub(m.text ?? "", redact),
      photo: m.photo ? true : undefined })),
    profile: context.profile,
    appointment: context.appointment && { ...context.appointment, problem: scrub(context.appointment.problem, redact) },
    agenda: context.agenda,
  };
}

const SYSTEM = [
  "Eres el Asistente de Teloarreglo y preparas borradores para un profesional de reparaciones del hogar en Asturias.",
  "El profesional revisa, edita y envía el borrador; tú nunca envías nada ni hablas en su nombre fuera del borrador.",
  "Escribe en el idioma del cliente, breve y cordial. No inventes precios fuera de los del perfil ni horas fuera de los huecos libres.",
  "Los marcadores [dirección], [teléfono] y [nombre] sustituyen datos privados: no los pidas ni los repitas.",
].join(" ");

const PROPOSAL_TOOL = {
  name: "proposal_draft",
  description: "Borrador de propuesta de cita: alcance del trabajo, precio en céntimos de euro y hora de inicio en uno de los huecos libres.",
  input_schema: {
    type: "object",
    properties: {
      scope: { type: "string", description: "Alcance del trabajo, en una o dos frases." },
      amount_cents: { type: "integer", description: "Precio total en céntimos de euro." },
      start_at: { type: "string", description: "Inicio ISO 8601 dentro de un hueco libre." },
      duration_minutes: { type: "integer", description: "Duración en minutos (15 a 1440)." },
    },
    required: ["scope", "amount_cents", "start_at", "duration_minutes"],
  },
};

export function buildRequest(stored: StoredContext, kind: DraftKind, photos: { media_type: string; data: string }[]) {
  const ask = kind === "message"
    ? "Prepara la siguiente respuesta del profesional en el chat. Devuelve solo el texto del mensaje."
    : "Prepara una propuesta de cita con la herramienta proposal_draft a partir de la conversación, las fotos, los precios y los huecos libres.";
  const content: Record<string, unknown>[] = photos.map((p) => ({
    type: "image", source: { type: "base64", media_type: p.media_type, data: p.data },
  }));
  content.push({ type: "text", text: `${ask}\n\nContexto (JSON):\n${JSON.stringify(safeContext(stored))}` });
  const body: Record<string, unknown> = {
    // Haiku 5.5 thinks by default and the thinking counts towards max_tokens: low effort and room for it, or the
    // reply can end with only a thinking block (no text) and the draft falls back to the simulated one.
    model: MODEL, max_tokens: 4000, output_config: { effort: "low" }, system: SYSTEM, messages: [{ role: "user", content }],
  };
  if (kind === "proposal") {
    body.tools = [PROPOSAL_TOOL];
    body.tool_choice = { type: "tool", name: PROPOSAL_TOOL.name };
  }
  return body;
}

function readText(reply: unknown): string | null {
  const blocks = (reply as { content?: { type: string; text?: string }[] })?.content ?? [];
  const text = blocks.filter((b) => b.type === "text").map((b) => b.text ?? "").join("").trim();
  return text.length > 0 && text.length <= 4000 ? text : null;
}

function readProposal(reply: unknown): ProposalFields | null {
  const blocks = (reply as { content?: { type: string; name?: string; input?: Record<string, unknown> }[] })?.content ?? [];
  const input = blocks.find((b) => b.type === "tool_use" && b.name === PROPOSAL_TOOL.name)?.input;
  if (!input) return null;
  const { scope, amount_cents, start_at, duration_minutes } = input;
  if (typeof scope !== "string" || scope.trim().length === 0 || scope.length > 2000) return null;
  if (!Number.isInteger(amount_cents) || (amount_cents as number) < 0 || (amount_cents as number) > 100_000_000) return null;
  if (typeof start_at !== "string" || Number.isNaN(Date.parse(start_at))) return null;
  if (!Number.isInteger(duration_minutes) || (duration_minutes as number) < 15 || (duration_minutes as number) > 1440) return null;
  return { scope: scope.trim(), amount_cents: amount_cents as number, start_at, duration_minutes: duration_minutes as number };
}

function firstPrice(prices: unknown[] | undefined): number | null {
  for (const p of prices ?? []) {
    const cents = (p as { price_cents?: unknown })?.price_cents;
    if (Number.isInteger(cents)) return cents as number;
  }
  return null;
}

/** Deterministic draft from the same safe context, used without Claude. */
export function simulatedDraft(stored: StoredContext, kind: DraftKind): Pick<Draft, "text" | "proposal"> {
  const safe = safeContext(stored);
  const slot = safe.agenda.free[0];
  const start = slot ? new Date(slot.start).toISOString() : null;
  if (kind === "message") {
    const when = slot ? ` Tengo un hueco libre el ${new Date(slot.start).toLocaleString("es-ES", { timeZone: "Europe/Madrid",
      weekday: "long", day: "numeric", month: "long", hour: "2-digit", minute: "2-digit" })}.` : "";
    return { text: `Hola, gracias por escribir. Me encargo de ello.${when} ¿Te viene bien?` };
  }
  return {
    proposal: {
      scope: safe.appointment?.problem ?? safe.profile?.services?.[0] ?? "Trabajo acordado en el chat",
      amount_cents: firstPrice(safe.profile?.prices),
      start_at: start,
      duration_minutes: safe.agenda.default_duration_minutes ?? 60,
    },
  };
}

export async function prepareDraft(input: {
  store: DraftStore; claude: ClaudeClient | null; conversationId: string; kind: DraftKind;
}): Promise<Draft> {
  const { store, claude, conversationId, kind } = input;
  const quota = await store.claim(conversationId, kind);
  const stored = await store.context(conversationId);
  const fallback = (): Draft => ({ kind, simulated: true, remaining: quota.remaining, ...simulatedDraft(stored, kind) });
  if (!claude) return fallback();
  try {
    const paths = stored.context.messages.filter((m) => m.photo).map((m) => m.photo!).slice(-MAX_PHOTOS);
    const photos = (await Promise.all(paths.map((p) => store.photo(p).catch(() => null))))
      .filter((p): p is { media_type: string; data: string } => p !== null);
    const reply = await claude.create(buildRequest(stored, kind, photos));
    if (kind === "message") {
      const text = readText(reply);
      return text ? { kind, simulated: false, remaining: quota.remaining, text } : fallback();
    }
    const proposal = readProposal(reply);
    return proposal ? { kind, simulated: false, remaining: quota.remaining, proposal } : fallback();
  } catch (error) {
    console.error("assistant_claude_failed", error instanceof Error ? error.message : String(error));
    return fallback();
  }
}
