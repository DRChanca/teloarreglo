// POST /functions/v1/assistant-draft  (Authorization: Bearer <session of the professional>)
// { "conversation_id": "<uuid>", "kind": "message" | "proposal" }
// → 200 { kind, simulated, remaining, text? , proposal?: { scope, amount_cents, start_at, duration_minutes } }
// Asistente of Pro Asistente (#92). Plan and the 30-a-day limit are checked by the database with the caller's own
// session (claim_assistant_draft); the context comes from assistant_context. Claude Haiku is called with the secret
// ANTHROPIC_API_KEY; without it, or on any Claude error, the draft is simulated. Nothing is ever sent to the chat.
// Errors: 401 unauthorized, 400 invalid_input, 403 assistant_plan_required | permission_denied,
// 429 assistant_daily_limit, 503 service_unavailable.
import { createClient } from "@supabase/supabase-js";
import { type ClaudeClient, DraftError, type DraftKind, type DraftReason, type DraftStore, prepareDraft,
  type StoredContext } from "./draft.ts";

function publicKey(): string {
  const keys = Deno.env.get("SUPABASE_PUBLISHABLE_KEYS");
  if (keys) {
    const parsed = JSON.parse(keys) as Record<string, string>;
    const key = parsed.default ?? Object.values(parsed)[0];
    if (key) return key;
  }
  return Deno.env.get("SUPABASE_ANON_KEY")!;
}

function reply(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status, headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}

function anthropic(key: string | undefined): ClaudeClient | null {
  if (!key) return null;
  return {
    async create(body) {
      const response = await fetch("https://api.anthropic.com/v1/messages", {
        method: "POST",
        headers: { "x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json" },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(25_000),
      });
      if (!response.ok) throw new Error(`anthropic_${response.status}`);
      return await response.json();
    },
  };
}

const REASONS: Record<string, [number, DraftReason]> = {
  assistant_plan_required: [403, "assistant_plan_required"],
  permission_denied: [403, "permission_denied"],
  assistant_daily_limit: [429, "assistant_daily_limit"],
  invalid_choice: [400, "invalid_input"],
};

function mapped(error: { message?: string } | null): never {
  const known = REASONS[error?.message ?? ""];
  if (known) throw new DraftError(known[1]);
  throw error;
}

function base64(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(binary);
}

/** 5 MB of base64 (Claude's per-image limit) is 3.75 MB of bytes. */
const MAX_IMAGE_BYTES = 3_750_000;

function imageType(b: Uint8Array): string | null {
  if (b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return "image/jpeg";
  if (b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return "image/png";
  if (b[0] === 0x47 && b[1] === 0x49 && b[2] === 0x46) return "image/gif";
  if (b[0] === 0x52 && b[1] === 0x49 && b[2] === 0x46 && b[3] === 0x46 && b[8] === 0x57 && b[9] === 0x45) {
    return "image/webp";
  }
  return null;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

Deno.serve(async (request) => {
  if (request.method !== "POST") return reply(405, { error: "method_not_allowed" });
  const authorization = request.headers.get("Authorization") ?? "";
  if (!authorization.startsWith("Bearer ")) return reply(401, { error: "unauthorized" });
  let input: Record<string, unknown>;
  try {
    input = await request.json();
  } catch {
    return reply(400, { error: "invalid_input" });
  }
  const conversationId = input.conversation_id, kind = input.kind;
  if (typeof conversationId !== "string" || !UUID.test(conversationId) || (kind !== "message" && kind !== "proposal")) {
    return reply(400, { error: "invalid_input" });
  }

  // The caller's session, never the server key: RLS and the RPC checks apply as the professional.
  const db = createClient(Deno.env.get("SUPABASE_URL")!, publicKey(), {
    global: { headers: { Authorization: authorization } },
    auth: { persistSession: false, autoRefreshToken: false },
  });
  const store: DraftStore = {
    async claim(conversation, draftKind) {
      const { data, error } = await db.rpc("claim_assistant_draft", { p_conversation_id: conversation, p_kind: draftKind });
      if (error) mapped(error);
      return data;
    },
    async context(conversation) {
      const { data, error } = await db.rpc("assistant_context", { p_conversation_id: conversation });
      if (error) mapped(error);
      return data as StoredContext;
    },
    async photo(path) {
      const { data, error } = await db.storage.from("chat-attachments").download(path);
      if (error || !data) return null;
      const bytes = new Uint8Array(await data.arrayBuffer());
      // Claude rejects the whole request for one bad image: send only what it accepts (type read from the bytes,
      // never from Storage metadata, and at most 5 MB once in base64); skip the rest.
      const mediaType = imageType(bytes);
      if (!mediaType || bytes.length > MAX_IMAGE_BYTES) return null;
      return { media_type: mediaType, data: base64(bytes) };
    },
  };

  try {
    const draft = await prepareDraft({ store, claude: anthropic(Deno.env.get("ANTHROPIC_API_KEY")),
      conversationId, kind: kind as DraftKind });
    return reply(200, draft);
  } catch (error) {
    if (error instanceof DraftError) {
      const status = Object.values(REASONS).find(([, reason]) => reason === error.reason)?.[0] ?? 400;
      return reply(status, { error: error.reason });
    }
    const e = error as { code?: string; message?: string };
    console.error("assistant_failed", e?.code ?? "", e?.message ?? String(error));
    return reply(503, { error: "service_unavailable" });
  }
});
