// POST /functions/v1/avelino  (Authorization: Bearer <session of the client>)
// { "consultation_id"?: "<uuid>", "input": TurnInput }
//   input = { "type": "mensaje", "text": "...", "photos"?: ["{uid}/{consultation_id}/{uuid}.jpg"] }
//         | { "type": "elegir", "refs": ["p1", ...] }
//         | { "type": "fijar_cita", "fecha": "YYYY-MM-DD", "franja": "manana" | "tarde" }
//         | { "type": "rechazar", "text"?: "..." }
// → 200 AvelinoReply { consultation_id, seq, view, simulated, remaining, messages_remaining, photos_remaining }
// → 429 { error: avelino_daily_limit | avelino_consultation_full, view (fixed notice), consultation_id, remaining,
//         messages_remaining, photos_remaining, resets_at }
// Errors { error }: 401 unauthorized; 400 invalid_input | action_not_allowed | invalid_refs | invalid_date |
// invalid_message | invalid_photo | avelino_photo_reused | avelino_photo_limit; 403 permission_denied;
// 409 home_required | avelino_consultation_closed | avelino_consultation_open | avelino_consultation_required |
// avelino_busy | avelino_prompt_changed (the Consulta is closed: start another); 405; 503 service_unavailable.
// Avelino (#107). The client's session claims the message, reads its photos, the quota and closes the Consulta; the
// service role only reads the home for the search, searches and saves the turn (same scheme as the Asistente).
// Claude Haiku with the secret ANTHROPIC_API_KEY; without it the simulated script answers (marked `simulated`).
import { createClient } from "@supabase/supabase-js";
import { anthropicModel } from "./claude.ts";
import { type AvelinoDb, handleTurn } from "./handler.ts";
import { recommendProfessionals } from "./recommendation.ts";
import { readHome, serviceStore } from "./recommendation_store.ts";
import { createSimulatedModel } from "./simulated_model.ts";

function publicKey(): string {
  const keys = Deno.env.get("SUPABASE_PUBLISHABLE_KEYS");
  if (keys) {
    const parsed = JSON.parse(keys) as Record<string, string>;
    const key = parsed.default ?? Object.values(parsed)[0];
    if (key) return key;
  }
  return Deno.env.get("SUPABASE_ANON_KEY")!;
}

function serverKey(): string {
  const secrets = Deno.env.get("SUPABASE_SECRET_KEYS");
  if (secrets) {
    const keys = JSON.parse(secrets) as Record<string, string>;
    const key = keys.default ?? Object.values(keys)[0];
    if (key) return key;
  }
  return Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
}

function reply(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status, headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}

function base64(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(binary);
}

const NO_SESSION = { persistSession: false, autoRefreshToken: false };

Deno.serve(async (request) => {
  if (request.method !== "POST") return reply(405, { error: "method_not_allowed" });
  const authorization = request.headers.get("Authorization") ?? "";
  if (!authorization.startsWith("Bearer ")) return reply(401, { error: "unauthorized" });
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return reply(400, { error: "invalid_input" });
  }

  const url = Deno.env.get("SUPABASE_URL")!;
  // The caller's session: RLS and the RPC checks apply as the client.
  const client = createClient(url, publicKey(), { global: { headers: { Authorization: authorization } }, auth: NO_SESSION });
  // Server key only for the home, the search and saving the turn.
  const service = createClient(url, serverKey(), { auth: NO_SESSION });

  const { data: user, error: authError } = await client.auth.getUser(authorization.slice("Bearer ".length));
  if (authError || !user?.user) return reply(401, { error: "unauthorized" });
  const uid = user.user.id;

  const rpc = async <T>(db: typeof client, name: string, args?: Record<string, unknown>): Promise<T> => {
    const { data, error } = await db.rpc(name, args);
    if (error) throw error;
    return data as T;
  };
  const db: AvelinoDb = {
    claim: (params) => rpc(client, "claim_avelino_message", { ...params }),
    quota: () => rpc(client, "avelino_quota"),
    close: async () => void await rpc(client, "close_avelino_consultation"),
    home: () => readHome(service, uid),
    save: async (params) => void await rpc(service, "save_avelino_turn", { ...params }),
  };
  const key = Deno.env.get("ANTHROPIC_API_KEY");
  const store = serviceStore(service);

  try {
    const result = await handleTurn(body, {
      db,
      model: key ? anthropicModel(key) : createSimulatedModel(),
      async loadPhoto(path) {
        const { data, error } = await client.storage.from("avelino-photos").download(path);
        if (error || !data) throw error ?? new Error("photo_missing");
        return base64(new Uint8Array(await data.arrayBuffer()));
      },
      recommend: (req) => recommendProfessionals(store, req),
    });
    return reply(result.status, result.body);
  } catch (error) {
    const e = error as { code?: string; message?: string };
    console.error("avelino_failed", e?.code ?? "", e?.message ?? String(error));
    return reply(503, { error: "service_unavailable" });
  }
});
