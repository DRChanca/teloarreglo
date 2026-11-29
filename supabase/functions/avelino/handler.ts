// Turno de Avelino (#107): the orchestration behind POST /functions/v1/avelino, with the database, the model and the
// photo storage injected so it runs in tests without network. Order: parse the input → claim with the client's
// session (counting only what goes to the model) → read the home with the service role → turn() → save the turn with
// the service role → answer the app. index.ts wires the real clients.
import {
  type Card,
  type ConsultationState,
  type ConversationModel,
  initialState,
  limitNotice,
  needsModel,
  type Phase,
  type Photo,
  type ProposedRequest,
  turn,
  type TurnInput,
  TurnInputError,
  type TurnView,
  type Usage,
} from "./conversation.ts";
import type { ProblemType } from "./problem_types.ts";
import { type ApiMessage, type PhotoLoader, PROMPT_VERSION } from "./prompt.ts";
import type { Home, Recommendation, RecommendationRequest } from "./recommendation.ts";

// ---------------------------------------------------------------- Database (claim_avelino_message & co.)

export interface ClaimParams {
  p_consultation_id: string | null;
  p_text: string | null;
  p_photos: string[] | null;
  p_prompt_version: string;
  p_counts: boolean;
}

/** What claim_avelino_message returns (#105). */
export interface Claim {
  consultation_id: string;
  created: boolean;
  seq: number;
  counted: boolean;
  text: string | null;
  photos: string[];
  used: number;
  limit: number;
  remaining: number;
  messages_remaining: number;
  photos_remaining: number;
  prompt_version: string;
  state: ConsultationState | null;
  history: ApiMessage[];
  context: { ine_code: string | null; concejo: string | null; today: string };
}

export interface Quota {
  used: number;
  limit: number;
  remaining: number;
  resets_at: string;
}

export interface SaveParams {
  p_consultation_id: string;
  p_seq: number;
  p_client_text: string | null;
  p_photo_paths: string[];
  p_reply: string;
  p_phase: Phase;
  p_recommendations: Card[] | null;
  p_request: ProposedRequest | null;
  p_api_messages: ApiMessage[];
  p_simulated: boolean;
  p_usage: Usage | null;
  p_state: ConsultationState;
  /** What the app shows again when it reloads the Consulta (TurnView). */
  p_safety: string | null;
  p_trade: string | null;
  p_problem_type: ProblemType | null;
  p_relaxed_min_rating: boolean;
}

/** Errors are thrown as PostgREST gives them: `{ code, message }` with the reason in `message`. */
export interface AvelinoDb {
  /** Client session. */
  claim(params: ClaimParams): Promise<Claim>;
  /** Client session. */
  quota(): Promise<Quota>;
  /** Client session: close_avelino_consultation(). */
  close(): Promise<void>;
  /** Service role: the caller's home (null without one). */
  home(): Promise<Home | null>;
  /** Service role: save_avelino_turn. */
  save(params: SaveParams): Promise<void>;
}

export interface HandlerDeps {
  db: AvelinoDb;
  /** Claude with ANTHROPIC_API_KEY, the simulated script without it. */
  model: ConversationModel;
  /** avelino-photos with the client's session → base64. */
  loadPhoto: PhotoLoader;
  /** recommendProfessionals on the service-role store. */
  recommend: (req: RecommendationRequest) => Promise<Recommendation>;
}

// ---------------------------------------------------------------- Response to the app

/**
 * 200: the turn, already saved. `remaining` = messages left today; `messages_remaining` / `photos_remaining` = left
 * in this Consulta.
 */
export interface AvelinoReply {
  consultation_id: string;
  seq: number;
  view: TurnView;
  simulated: boolean;
  remaining: number;
  messages_remaining: number;
  photos_remaining: number;
}

/** 429: the fixed notice (nothing saved). Counts are null when there is no open Consulta. */
export interface LimitReply {
  error: "avelino_daily_limit" | "avelino_consultation_full";
  view: TurnView;
  consultation_id: string | null;
  remaining: number;
  messages_remaining: number | null;
  photos_remaining: number | null;
  /** When the daily count starts again (timestamptz). */
  resets_at: string;
}

/** Any other answer: `{ error: reason }`. */
export interface ErrorReply {
  error: string;
}

export interface Reply {
  status: number;
  body: AvelinoReply | LimitReply | ErrorReply;
}

const ok = (body: AvelinoReply): Reply => ({ status: 200, body });
const fail = (status: number, error: string): Reply => ({ status, body: { error } });

// ---------------------------------------------------------------- Input

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const MAX_TEXT = 2000;
const MAX_PHOTOS = 3;

interface Parsed {
  consultationId: string | null;
  input: TurnInput;
}

const isString = (v: unknown): v is string => typeof v === "string";

/** The request body, or null when its shape is wrong. Photos travel as storage paths; the media type follows. */
export function parseRequest(body: unknown): Parsed | null {
  if (!body || typeof body !== "object") return null;
  const { consultation_id, input } = body as Record<string, unknown>;
  if (consultation_id != null && (!isString(consultation_id) || !UUID.test(consultation_id))) return null;
  if (!input || typeof input !== "object") return null;
  const i = input as Record<string, unknown>;
  const consultationId = (consultation_id as string | null | undefined)?.toLowerCase() ?? null;
  switch (i.type) {
    case "mensaje": {
      const photos = i.photos ?? [];
      if (!isString(i.text) || i.text.length > MAX_TEXT) return null;
      if (!Array.isArray(photos) || photos.length > MAX_PHOTOS || !photos.every(isString)) return null;
      if (!i.text.trim() && !photos.length) return null;
      return { consultationId, input: { type: "mensaje", text: i.text, photos: photos.map(photo) } };
    }
    case "elegir":
      if (!Array.isArray(i.refs) || !i.refs.length || i.refs.length > 3 || !i.refs.every(isString)) return null;
      return { consultationId, input: { type: "elegir", refs: i.refs } };
    case "fijar_cita":
      if (!isString(i.fecha) || (i.franja !== "manana" && i.franja !== "tarde")) return null;
      return { consultationId, input: { type: "fijar_cita", fecha: i.fecha, franja: i.franja } };
    case "rechazar":
      if (i.text != null && (!isString(i.text) || i.text.length > MAX_TEXT)) return null;
      return { consultationId, input: { type: "rechazar", ...(i.text ? { text: i.text } : {}) } };
    default:
      return null;
  }
}

const photo = (path: string): Photo => ({ path, media_type: path.endsWith(".png") ? "image/png" : "image/jpeg" });

// ---------------------------------------------------------------- Turn

/** Text the claim scrubs and stores: the message, or the comment of «ninguno me convence». */
function clientText(input: TurnInput): string | null {
  if (input.type === "mensaje" || input.type === "rechazar") return input.text?.trim() || null;
  return null;
}

/** The input with the scrubbed text and the photos the claim accepted. */
function claimed(input: TurnInput, claim: Claim): TurnInput {
  if (input.type === "mensaje") {
    // Photos alone: the claim got a filler text to count, which the model must not see.
    return { type: "mensaje", text: input.text.trim() ? claim.text ?? "" : "", photos: claim.photos.map(photo) };
  }
  if (input.type === "rechazar") return claim.text ? { type: "rechazar", text: claim.text } : { type: "rechazar" };
  return input;
}

/** Claim and save reasons the app handles; anything else is thrown (index.ts answers 503 service_unavailable). */
const STATUS: Record<string, number> = {
  invalid_message: 400,
  invalid_photo: 400,
  avelino_photo_reused: 400,
  avelino_photo_limit: 400,
  permission_denied: 403,
  home_required: 409,
  avelino_consultation_closed: 409,
  avelino_consultation_open: 409,
  avelino_consultation_required: 409,
  avelino_busy: 409,
};

export async function handleTurn(body: unknown, deps: HandlerDeps): Promise<Reply> {
  const parsed = parseRequest(body);
  if (!parsed) return fail(400, "invalid_input");
  try {
    return await run(parsed, deps);
  } catch (error) {
    if (error instanceof TurnInputError) return fail(400, error.message);
    const reason = (error as { message?: unknown })?.message;
    if (reason === "avelino_daily_limit" || reason === "avelino_consultation_full") {
      return await limited(reason, parsed.consultationId, deps.db);
    }
    if (reason === "avelino_prompt_changed") {
      // The Consulta was opened with another prompt: its history no longer fits. The app starts a new one.
      await deps.db.close();
      return fail(409, reason);
    }
    if (typeof reason === "string" && STATUS[reason]) return fail(STATUS[reason], reason);
    throw error;
  }
}

/**
 * 429 with the fixed notice: nothing saved, the phase as it was. The state comes from a claim that counts nothing;
 * without an open Consulta (the day's limit before the first message) it is the initial one.
 */
async function limited(reason: LimitReply["error"], consultationId: string | null, db: AvelinoDb): Promise<Reply> {
  const probe = await db.claim({
    p_consultation_id: consultationId, p_text: null, p_photos: null, p_prompt_version: PROMPT_VERSION, p_counts: false,
  }).catch(() => null);
  const quota = await db.quota();
  return {
    status: 429,
    body: {
      error: reason,
      view: limitNotice(probe?.state ?? initialState(), reason === "avelino_daily_limit" ? "daily" : "consultation").view,
      consultation_id: probe?.consultation_id ?? null,
      remaining: quota.remaining,
      messages_remaining: probe?.messages_remaining ?? null,
      photos_remaining: probe?.photos_remaining ?? null,
      resets_at: quota.resets_at,
    },
  };
}

async function run({ consultationId, input }: Parsed, deps: HandlerDeps): Promise<Reply> {
  const { db } = deps;

  const text = clientText(input);
  const photos = input.type === "mensaje" ? (input.photos ?? []).map((p) => p.path) : [];
  const claimWith = (counts: boolean) =>
    db.claim({
      p_consultation_id: consultationId,
      // The claim needs text to count; a message of photos alone is stored without it.
      p_text: text ?? (counts && input.type === "mensaje" ? "(foto)" : null),
      p_photos: photos.length ? photos : null,
      p_prompt_version: PROMPT_VERSION,
      p_counts: counts,
    });
  // Only the model's turns spend a message. A message always goes to the model; for a button the state decides, so
  // it is read first with a claim that counts nothing (and changes nothing).
  let claim = input.type === "mensaje" ? await claimWith(true) : await claimWith(false);
  if (!claim.counted && needsModel(claim.state ?? initialState(), input)) claim = await claimWith(true);
  const state = claim.state ?? initialState();
  const turnInput = claimed(input, claim);

  const home = await db.home();
  if (!home) return fail(409, "home_required");
  const result = await turn(state, { today: claim.context.today, concejo: claim.context.concejo, history: claim.history },
    turnInput, {
      model: deps.model,
      loadPhoto: deps.loadPhoto,
      search: (req) => deps.recommend({ home, ...req }),
    });

  await db.save({
    p_consultation_id: claim.consultation_id,
    p_seq: claim.seq,
    p_client_text: clientText(turnInput),
    p_photo_paths: claim.photos,
    p_reply: result.view.message,
    p_phase: result.view.phase,
    p_recommendations: result.view.recommended,
    p_request: result.view.request,
    p_api_messages: result.messages,
    p_simulated: result.simulated,
    p_usage: result.usage,
    p_state: result.state,
    p_safety: result.view.safety,
    p_trade: result.view.trade,
    p_problem_type: result.view.problem_type,
    p_relaxed_min_rating: result.view.relaxed_min_rating,
  });
  return ok({
    consultation_id: claim.consultation_id,
    seq: claim.seq,
    view: result.view,
    simulated: result.simulated,
    remaining: claim.remaining,
    messages_remaining: claim.messages_remaining,
    photos_remaining: claim.photos_remaining,
  });
}

