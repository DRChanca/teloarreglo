import { assert, assertEquals } from "jsr:@std/assert@1.0.13";
import type { ConversationModel } from "./conversation.ts";
import { type AvelinoDb, type Claim, type AvelinoReply, type ClaimParams, handleTurn, type LimitReply, type HandlerDeps, type SaveParams } from "./handler.ts";
import { PROMPT_VERSION } from "./prompt.ts";
import type { Recommendation, RecommendationRequest } from "./recommendation.ts";
import { createSimulatedModel } from "./simulated_model.ts";

const CONSULTATION = "11111111-2222-4333-8444-555555555555";
const UID = "99999999-8888-4777-8666-555555555555";

const recommended = (profile_id: string, name: string) => ({
  profile_id, name, rating: 4.8, review_count: 20, experience: 3, distance_band_m: 3000, in_zone: true,
  response_band: null,
});

/** In-memory Consulta behind the claim/save RPCs: keeps the turns, so a second request sees the first one. */
function fakeDb(opts: { claimError?: { code: string; message: string }; busyOnSave?: boolean } = {}) {
  const turns: SaveParams[] = [];
  const claims: ClaimParams[] = [];
  let closed = false;
  const db: AvelinoDb = {
    claim(p) {
      claims.push(p);
      if (opts.claimError && p.p_counts) return Promise.reject(opts.claimError);
      const last = turns.at(-1);
      const claim: Claim = {
        consultation_id: CONSULTATION, created: !last, seq: turns.length + 1, counted: p.p_counts,
        text: p.p_text?.trim() || null, photos: p.p_photos ?? [], used: 3, limit: 15, remaining: 12,
        messages_remaining: 17, photos_remaining: 3 - (p.p_photos ?? []).length, prompt_version: PROMPT_VERSION,
        state: last?.p_state ?? null, history: turns.flatMap((t) => t.p_api_messages),
        context: { ine_code: "33044", concejo: "Oviedo", today: "2026-11-29" },
      };
      return Promise.resolve(claim);
    },
    quota: () => Promise.resolve({ used: 15, limit: 15, remaining: 0, resets_at: "2026-11-29T23:00:00+00:00" }),
    close() {
      closed = true;
      return Promise.resolve();
    },
    home: () => Promise.resolve({ lat: 43.36, lng: -5.84, ine_code: "33044" }),
    save(p) {
      if (opts.busyOnSave) return Promise.reject({ code: "PT409", message: "avelino_busy" });
      turns.push(structuredClone(p));
      return Promise.resolve();
    },
  };
  return { db, turns, claims, isClosed: () => closed };
}

function deps(db: AvelinoDb, model: ConversationModel = createSimulatedModel()): HandlerDeps & { searches: RecommendationRequest[] } {
  const searches: RecommendationRequest[] = [];
  return {
    db, model, searches,
    loadPhoto: () => Promise.resolve("aGVsbG8="),
    recommend(req): Promise<Recommendation> {
      searches.push(req);
      return Promise.resolve({
        problem_type: req.problemType,
        recommended: req.trade === "plumbing" ? [recommended("a1", "Fontanería Nalón"), recommended("a3", "Marta")] : [],
        relaxed_min_rating: false,
      });
    },
  };
}

const message = (text: string) => ({ input: { type: "mensaje", text } });

Deno.test("un mensaje que cuenta lo que pasa: reclama contando, guarda el turno y devuelve los recomendados", async () => {
  const f = fakeDb();
  const d = deps(f.db);
  const reply = await handleTurn(message("Desde ayer gotea el grifo de la cocina por debajo del fregadero. No es urgente, esta semana. No tengo foto."), d);

  assertEquals(reply.status, 200);
  assertEquals(f.claims[0].p_counts, true);
  assertEquals(f.claims[0].p_prompt_version, PROMPT_VERSION);
  assertEquals(f.turns.length, 1);
  const body = reply.body as AvelinoReply;
  assertEquals(body.consultation_id, CONSULTATION);
  assertEquals(body.seq, 1);
  assertEquals(body.simulated, true);
  assertEquals(body.remaining, 12);
  assertEquals(body.view.phase, "recomendando");
  assertEquals(body.view.recommended!.map((c: { ref: string }) => c.ref), ["p1", "p2"]);
  assertEquals(d.searches[0].home, { lat: 43.36, lng: -5.84, ine_code: "33044" });
  // Saved as the app sees it, with the raw messages appended to the history.
  assertEquals(f.turns[0].p_phase, "recomendando");
  assertEquals(f.turns[0].p_reply, body.view.message);
  assertEquals(f.turns[0].p_client_text, "Desde ayer gotea el grifo de la cocina por debajo del fregadero. No es urgente, esta semana. No tengo foto.");
  assertEquals(f.turns[0].p_simulated, true);
  assert(f.turns[0].p_api_messages.length >= 2);
});

Deno.test("el turno se guarda con lo que la app muestra al volver a entrar: seguridad, tipo y valoración relajada", async () => {
  const f = fakeDb();
  const d = deps(f.db);
  d.recommend = (req) => Promise.resolve({
    problem_type: req.problemType, recommended: [recommended("a1", "Electricidad Nora")], relaxed_min_rating: true,
  });
  const reply = await handleTurn(message("Al enchufar la tostadora saltaron chispas del enchufe y huele a quemado"), d);

  const body = reply.body as AvelinoReply;
  assertEquals(body.view.phase, "recomendando");
  assert(f.turns[0].p_safety?.includes("interruptor general"));
  assertEquals(f.turns[0].p_safety, body.view.safety);
  assert(f.turns[0].p_problem_type?.startsWith("electrical."));
  assertEquals(f.turns[0].p_problem_type, body.view.problem_type);
  assertEquals(f.turns[0].p_relaxed_min_rating, true);
  assertEquals(f.turns[0].p_trade, body.view.trade);
});

Deno.test("sin resultados: el turno se guarda con el oficio para abrir la Búsqueda y sin recuadro de seguridad", async () => {
  const f = fakeDb();
  await handleTurn(message("Quiero que me limpien la chimenea, cuando sea, no hace falta foto"), deps(f.db));

  assertEquals(f.turns[0].p_phase, "sin_resultados");
  assertEquals(f.turns[0].p_trade, "cleaning");
  assertEquals(f.turns[0].p_safety, null);
  assertEquals(f.turns[0].p_relaxed_min_rating, false);
});

const FIRST = "Desde ayer gotea el grifo de la cocina por debajo del fregadero. No es urgente, esta semana. No tengo foto.";

Deno.test("elegir en las tarjetas: reclama sin contar, no llama al modelo y propone la solicitud", async () => {
  const f = fakeDb();
  const model = createSimulatedModel();
  await handleTurn(message(FIRST), deps(f.db, model));
  const calls = model.requests.length;

  const reply = await handleTurn({ consultation_id: CONSULTATION, input: { type: "elegir", refs: ["p2"] } },
    deps(f.db, model));

  assertEquals(reply.status, 200);
  assertEquals(f.claims.slice(1).map((c) => [c.p_counts, c.p_consultation_id, c.p_text]), [[false, CONSULTATION, null]]);
  assertEquals(model.requests.length, calls);
  const body = reply.body as AvelinoReply;
  assertEquals(body.seq, 2);
  assertEquals(body.view.phase, "fecha");
  assertEquals(body.view.request!.profile_ids, ["a3"]);
  assertEquals(f.turns[1].p_client_text, null);
});

Deno.test("el primer «ninguno me convence» va al modelo y cuenta; el segundo no", async () => {
  const f = fakeDb();
  await handleTurn(message(FIRST), deps(f.db));
  await handleTurn({ consultation_id: CONSULTATION, input: { type: "rechazar", text: "caros" } }, deps(f.db));
  assertEquals(f.claims.slice(1).map((c) => c.p_counts), [false, true]);
  assertEquals(f.turns[1].p_client_text, "caros");
});

Deno.test("límite diario: aviso fijo con la cuota y la hora de reinicio, sin modelo ni turno guardado", async () => {
  const f = fakeDb({ claimError: { code: "PT429", message: "avelino_daily_limit" } });
  const model = createSimulatedModel();
  const reply = await handleTurn({ consultation_id: CONSULTATION, input: { type: "mensaje", text: "¿Y el otro grifo?" } },
    deps(f.db, model));

  assertEquals(reply.status, 429);
  const body = reply.body as LimitReply;
  assertEquals(body.error, "avelino_daily_limit");
  assertEquals(body.remaining, 0);
  assertEquals(body.resets_at, "2026-11-29T23:00:00+00:00");
  assertEquals(body.consultation_id, CONSULTATION);
  assert(body.view.message.startsWith("Por hoy ya hemos hablado bastante"));
  assertEquals(body.view.phase, "saludo");
  assertEquals(model.requests.length, 0);
  assertEquals(f.turns.length, 0);
});

Deno.test("ocupado: otro turno se guardó antes y la app lo sabe con 409 avelino_busy", async () => {
  const f = fakeDb({ busyOnSave: true });
  const reply = await handleTurn(message(FIRST), deps(f.db));
  assertEquals(reply, { status: 409, body: { error: "avelino_busy" } });
});

Deno.test("versión de prompt cambiada: cierra la Consulta y pide empezar otra", async () => {
  const f = fakeDb({ claimError: { code: "22023", message: "avelino_prompt_changed" } });
  const reply = await handleTurn({ consultation_id: CONSULTATION, input: { type: "mensaje", text: "hola" } }, deps(f.db));
  assertEquals(reply, { status: 409, body: { error: "avelino_prompt_changed" } });
  assert(f.isClosed());
  assertEquals(f.turns.length, 0);
});

Deno.test("el modelo falla: se guarda y se devuelve la respuesta segura, no simulada", async () => {
  const f = fakeDb();
  const broken: ConversationModel = { simulated: false, create: () => Promise.reject(new Error("anthropic_529")) };
  const reply = await handleTurn(message("Tengo un problema en el baño"), deps(f.db, broken));

  assertEquals(reply.status, 200);
  const body = reply.body as AvelinoReply;
  assertEquals(body.simulated, false);
  assert(body.view.message.length > 0);
  assertEquals(f.turns.length, 1);
  assertEquals(f.turns[0].p_reply, body.view.message);
  assertEquals(f.turns[0].p_simulated, false);
});

Deno.test("entrada mal formada o botón no permitido en la fase: 400", async () => {
  const f = fakeDb();
  assertEquals((await handleTurn({ input: { type: "mensaje", text: "  " } }, deps(f.db))).body, { error: "invalid_input" });
  assertEquals((await handleTurn({ consultation_id: "x", input: { type: "elegir", refs: ["p1"] } }, deps(f.db))).status, 400);
  const reply = await handleTurn({ input: { type: "fijar_cita", fecha: "2026-12-02", franja: "tarde" } }, deps(f.db));
  assertEquals(reply, { status: 400, body: { error: "action_not_allowed" } });
});

Deno.test("solo fotos: reclama con un texto de relleno, el modelo no lo ve y el turno se guarda sin texto", async () => {
  const f = fakeDb();
  const model = createSimulatedModel();
  const path = `${UID}/${CONSULTATION}/0f8fad5b-d9cb-469f-a165-70867728950e.png`;
  const reply = await handleTurn({ consultation_id: CONSULTATION, input: { type: "mensaje", text: "", photos: [path] } },
    deps(f.db, model));
  assertEquals(reply.status, 200);
  assertEquals(f.claims[0].p_photos, [path]);
  assertEquals(f.turns[0].p_client_text, null);
  assertEquals(f.turns[0].p_photo_paths, [path]);
  const sent = JSON.stringify(model.requests[0].messages);
  assert(!sent.includes("(foto)"));
  assert(sent.includes('"media_type":"image/png"'));
});

Deno.test("Consulta llena: el aviso pide empezar otra Consulta, no esperar a mañana", async () => {
  const f = fakeDb({ claimError: { code: "22023", message: "avelino_consultation_full" } });
  const reply = await handleTurn({ consultation_id: CONSULTATION, input: { type: "mensaje", text: "otra cosa" } },
    deps(f.db));
  assertEquals(reply.status, 429);
  const body = reply.body as LimitReply;
  assertEquals(body.error, "avelino_consultation_full");
  assert(!body.view.message.includes("Mañana"));
  assert(body.view.message.includes("otra Consulta"));
});

Deno.test("«ninguno me convence» fuera de la fase de recomendar: 400 sin gastar mensaje", async () => {
  const f = fakeDb();
  await handleTurn(message("Tengo un problema en el baño"), deps(f.db));
  const reply = await handleTurn({ consultation_id: CONSULTATION, input: { type: "rechazar" } }, deps(f.db));
  assertEquals(reply, { status: 400, body: { error: "action_not_allowed" } });
  assertEquals(f.claims.slice(1).map((c) => c.p_counts), [false]);
});
