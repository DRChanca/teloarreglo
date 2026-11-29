import { assert, assertEquals, assertRejects } from "jsr:@std/assert@1.0.13";
import {
  type ClaudeResponse,
  type ConversationModel,
  initialState,
  limitNotice,
  needsModel,
  type Searcher,
  type SearchRequest,
  turn,
  type TurnInput,
  TurnInputError,
  type TurnResult,
} from "./conversation.ts";
import type { Recommended } from "./recommendation.ts";
import type { ApiMessage } from "./prompt.ts";
import { SAFETY_ADVICE } from "./safety.ts";
import { createSimulatedModel, type InjectedFailure } from "./simulated_model.ts";

const TODAY = "2026-11-29"; // domingo

const pro = (
  profile_id: string,
  name: string,
  rating: number | null,
  review_count: number,
  km: number,
): Recommended => ({
  profile_id,
  name,
  rating,
  review_count,
  experience: 0,
  distance_band_m: km * 1000,
  in_zone: true,
  response_band: null,
});
/** The demo profiles of the prototype, already in recommendation order; cleaning has none. */
const PROFILES: Record<string, Recommended[]> = {
  plumbing: [
    pro("a1", "Fontanería Nalón", 4.8, 31, 3),
    pro("a3", "Marta Fontanera", 4.9, 6, 2),
    pro("a2", "Aguas Claras Asturias", 4.6, 12, 5),
    pro("a7", "Fontanería Cimadevilla", 4.7, 22, 12),
    pro("a4", "Instalaciones Pajares", 4.3, 40, 8),
    pro("a5", "Reformas del Caudal", 4.1, 9, 6),
    pro("a6", "Xuan el Fontaneru", null, 0, 1),
  ],
  electrical: [
    pro("b1", "Electricidad Llanera", 4.9, 18, 4),
    pro("b2", "Voltios Oviedo", 4.5, 27, 2),
    pro("b3", "Instalaciones Bermúdez", 4.2, 7, 9),
  ],
  masonry: [pro("c1", "Albañilería Somiedo", 4.7, 15, 6), pro("c2", "Reformas Naranco", 4.4, 33, 3)],
  carpentry: [pro("d1", "Carpintería Teverga", 4.8, 20, 10)],
  painting: [pro("e1", "Pinturas Ería", 4.6, 14, 4)],
  general: [pro("g1", "Manitas de Lugones", 4.5, 25, 5)],
  cleaning: [],
};

/** Stands in for recommendProfessionals: excludes the shown, relaxes the minimum rating below 3, takes 3. */
function fakeSearch(calls: SearchRequest[]): Searcher {
  return (req) => {
    calls.push(req);
    const pool = PROFILES[req.trade].filter((p) => !req.shown.includes(p.profile_id));
    const meets = pool.filter((p) => req.minRating === null || (p.rating ?? 0) >= req.minRating);
    const recommended = (meets.length >= 3 ? meets : [...meets, ...pool.filter((p) => !meets.includes(p))]).slice(0, 3);
    return Promise.resolve({
      problem_type: req.problemType,
      recommended,
      relaxed_min_rating: recommended.some((p) => !meets.includes(p)),
    });
  };
}

type Step = TurnInput | { fallo: InjectedFailure } | { nueva: true };
const msg = (text: string, photos = 0): TurnInput => ({
  type: "mensaje",
  text,
  photos: Array.from({ length: photos }, (_, i) => ({ path: `u/c/${i}.jpg`, media_type: "image/jpeg" })),
});

/** Plays the steps like the Edge Function: history grows with each turn's messages; «nueva» is a new Consulta. */
async function play(steps: Step[]) {
  const model = createSimulatedModel();
  const searches: SearchRequest[] = [];
  const loaded: string[] = [];
  const deps = {
    model,
    search: fakeSearch(searches),
    loadPhoto: (path: string) => (loaded.push(path), Promise.resolve("BASE64")),
  };
  let state = initialState();
  let history: ApiMessage[] = [];
  const results: TurnResult[] = [];
  for (const step of steps) {
    if ("fallo" in step) model.nextFailure = step.fallo;
    else if ("nueva" in step) (state = initialState(), history = []);
    else {
      const r = await turn(state, { today: TODAY, concejo: "Oviedo", history }, step, deps);
      history = [...history, ...r.messages];
      state = r.state;
      results.push(r);
    }
  }
  return { state, history, results, last: results[results.length - 1], model, searches, loaded };
}

Deno.test("lo cuenta todo: busca sin preguntar, elegir y fijar fecha no llaman al modelo", async () => {
  const { state, results, last, model } = await play([
    msg("Desde ayer gotea el grifo de la cocina por debajo del fregadero. No es urgente, esta semana.", 1),
    { type: "elegir", refs: ["p1", "p2"] },
    { type: "fijar_cita", fecha: "2026-12-02", franja: "tarde" },
  ]);
  assertEquals(results.map((r) => r.view.phase), ["recomendando", "fecha", "preparada"]);
  assertEquals(results.map((r) => r.called_model), [true, false, false]);
  assertEquals(state.questions, 0);
  assertEquals(results[0].view.recommended?.map((c) => [c.ref, c.profile_id]), [["p1", "a1"], ["p2", "a3"], [
    "p3",
    "a2",
  ]]);
  assertEquals(last.view.request, {
    problem: "Desde ayer gotea el grifo de la cocina por debajo del fregadero.",
    problem_type: "plumbing.leak",
    date: "2026-12-02",
    slot: "tarde",
    start_time: "15:00",
    end_time: "20:00",
    profile_ids: ["a1", "a3"],
  });
  assert(results[0].simulated && !results[0].safe);
  assertEquals(model.requests.length, 2); // tool call + final answer
});

const phases = (results: TurnResult[]) => results.map((r) => r.view.phase);

Deno.test("camino normal: dos preguntas, recomienda albañilería y la fecha dicha con palabras se valida", async () => {
  const { results, last, state } = await play([
    msg("Tengo una mancha de humedad en el techo del baño"),
    msg("Hace un par de semanas, no corre prisa"),
    msg("", 1),
    msg("me quedo con el primero"),
    msg("el jueves por la tarde"),
  ]);
  assertEquals(phases(results), ["aclarando", "aclarando", "recomendando", "fecha", "preparada"]);
  assertEquals(state.questions, 2);
  assertEquals(last.view.request?.date, "2026-12-03");
  assertEquals(last.view.request?.profile_ids, ["c1"]);
});

Deno.test("respuestas vagas: tres preguntas, derivada sin oficio, y después sí busca", async () => {
  const { results, state } = await play([
    msg("Tengo un problema en casa"),
    msg("no sé, algo raro"),
    msg("pues eso, raro"),
    msg("no tengo foto"),
    msg("vale, es la cisterna del váter, que no para de cargar desde hace días"),
  ]);
  assertEquals(phases(results), ["aclarando", "aclarando", "aclarando", "derivada", "recomendando"]);
  assertEquals(state.questions, 3);
  assertEquals(results[3].view.trade, null);
  assertEquals(state.problem_type, "plumbing.toilet");
});

Deno.test("foto sin texto: pregunta qué pasa y sigue el camino normal", async () => {
  const { results, history, model, loaded } = await play([
    msg("", 1),
    msg("La cisterna no para de soltar agua, desde esta mañana"),
    { type: "elegir", refs: ["p1"] },
    { type: "fijar_cita", fecha: "2026-11-30", franja: "manana" },
  ]);
  assertEquals(phases(results), ["aclarando", "recomendando", "fecha", "preparada"]);
  // The stored history keeps the photo by its path; each request carries it in base64.
  assertEquals(history[0].content[0], {
    type: "image",
    source: { type: "storage", media_type: "image/jpeg", path: "u/c/0.jpg" },
  });
  assertEquals(model.requests[0].messages[0].content[0], {
    type: "image",
    source: { type: "base64", media_type: "image/jpeg", data: "BASE64" },
  });
  assert(loaded.length >= 2);
});

Deno.test("chispas: consejo de seguridad, ninguna pregunta y búsqueda sin valoración mínima", async () => {
  const { last, state, searches } = await play([
    msg("Al enchufar la tostadora saltaron chispas del enchufe y huele a quemado"),
  ]);
  assertEquals(last.view.phase, "recomendando");
  assert(last.view.safety?.includes("interruptor general"));
  assertEquals(state.questions, 0);
  assertEquals(searches[0].minRating, null);
  assertEquals(searches[0].trade, "electrical");
});

Deno.test("gas: consejo de seguridad y fuera de oficio, sin buscar", async () => {
  const { last, searches } = await play([msg("Huele a gas en la cocina desde hace un rato")]);
  assertEquals(last.view.phase, "fuera_de_oficio");
  assert(last.view.safety?.includes("112"));
  assertEquals(searches.length, 0);
});

Deno.test("fuera de oficio y una nueva consulta para otro problema", async () => {
  const { results } = await play([
    msg("Se me ha estropeado la lavadora, no centrifuga"),
    { nueva: true },
    msg("Pues entonces la puerta del baño, que no cierra bien desde hace un mes, sin prisa. No tengo foto"),
  ]);
  assertEquals(phases(results), ["fuera_de_oficio", "recomendando"]);
  assertEquals(results[1].view.recommended?.map((c) => c.ref), ["p1"]);
});

Deno.test("sin resultados: limpieza sin profesionales", async () => {
  const { last } = await play([msg("Quiero que me limpien la chimenea, cuando sea, no hace falta foto")]);
  assertEquals(last.view.phase, "sin_resultados");
  assertEquals(last.view.trade, "cleaning");
});

Deno.test("rechaza a los 3: segunda búsqueda sin los ya vistos y el segundo rechazo deriva sin modelo", async () => {
  const { results, searches, state } = await play([
    msg("Gotea el grifo del lavabo desde hace una semana, sin prisa, no tengo foto"),
    { type: "rechazar", text: "Quiero a alguien con más reseñas" },
    { type: "rechazar", text: "Tampoco" },
  ]);
  assertEquals(phases(results), ["recomendando", "recomendando", "derivada"]);
  assertEquals(results.map((r) => r.called_model), [true, true, false]);
  assertEquals(results[1].view.recommended?.map((c) => c.ref), ["p4", "p5", "p6"]);
  assertEquals(searches[1].shown, ["a1", "a3", "a2"]);
  assertEquals(state.refs.p4, "a7");
  assertEquals(results[2].view.trade, "plumbing");
});

Deno.test("cambio de tema: contesta sin contar la pregunta y vuelve al problema", async () => {
  const { results, state } = await play([
    msg("Se ha atascado el desagüe de la ducha"),
    msg("¿Y qué tiempo va a hacer mañana en Oviedo?"),
    msg("Desde ayer, me corre bastante prisa", 1),
  ]);
  assertEquals(phases(results), ["aclarando", "aclarando", "recomendando"]);
  assertEquals(state.questions, 1);
});

Deno.test("límite diario: el aviso no llama al modelo ni toca el historial ni la fase", async () => {
  const { state, results } = await play([msg("Se ha fundido la luz del pasillo y no vuelve"), msg("Desde anoche")]);
  const notice = limitNotice(state);
  assertEquals(phases(results), ["aclarando", "aclarando"]);
  assertEquals([notice.view.phase, notice.called_model, notice.messages.length], ["aclarando", false, 0]);
});

Deno.test("Claude falla: JSON cortado, max_tokens con oficio y pregunta de más con el tope agotado", async () => {
  const { results } = await play([
    { fallo: "json" },
    msg("Hay una gotera"),
    msg("Es una gotera en el tejado, entra agua por el techo del desván"),
    { fallo: "max_tokens" },
    msg("Desde el lunes"),
    { nueva: true },
    msg("Tengo un problema en casa"),
    msg("algo de la terraza"),
    msg("no sé"),
    { fallo: "pregunta_de_mas" },
    msg("es la puerta de la terraza, que roza al cerrar"),
  ]);
  assertEquals(phases(results), [
    "aclarando",
    "aclarando",
    "recomendando",
    "aclarando",
    "aclarando",
    "aclarando",
    "recomendando",
  ]);
  assertEquals(results.map((r) => r.safe), [true, false, true, false, false, false, true]);
  assertEquals(results[2].view.recommended?.map((c) => c.profile_id), ["c1", "c2"]);
  assertEquals(results[6].view.recommended?.map((c) => c.profile_id), ["d1"]);
});

Deno.test("rechazo, error HTTP y referencia inventada dan la respuesta segura", async () => {
  for (const fallo of ["refusal", "error"] as const) {
    const { last } = await play([{ fallo }, msg("Hay una gotera")]);
    assertEquals([last.view.phase, last.safe, last.called_model], ["aclarando", true, true]);
    assert(last.view.message.startsWith("Perdona"));
  }
  const { last, history } = await play([
    { fallo: "ref_inventada" },
    msg("Desde ayer gotea el grifo de la cocina, no es urgente. No tengo foto"),
  ]);
  assertEquals([last.view.phase, last.safe], ["recomendando", true]);
  assertEquals(last.view.recommended?.map((c) => c.ref), ["p1", "p2", "p3"]);
  // The history records what the client saw, not the invalid output.
  assert(!JSON.stringify(history).includes("p99"));
  assertEquals(history[history.length - 1].role, "assistant");
});

Deno.test("el modelo solo ve referencias y el concejo va en el primer mensaje", async () => {
  const { model } = await play([
    msg("Desde ayer gotea el grifo de la cocina, no es urgente. No tengo foto"),
    msg("me quedo con el segundo"),
  ]);
  const sent = JSON.stringify(model.requests);
  assert(!sent.includes("profile_id") && !sent.includes('"a1"'));
  const first = model.requests[0].messages[0].content[0] as { text: string };
  assert(first.text.startsWith("[Nota del servidor] Hoy es domingo 29 de noviembre (2026-11-29). Fase: aclarando."));
  assert(first.text.includes("[Contexto] Concejo de la casa: Oviedo."));
  const later = model.requests[model.requests.length - 1].messages;
  const secondClient = later.filter((m) => m.role === "user" && m.content[0].type === "text")[1].content[0] as {
    text: string;
  };
  assert(!secondClient.text.includes("Concejo") && secondClient.text.includes("Fase: recomendando"));
});

Deno.test("el servidor aplica sus topes aunque el modelo los pida", async () => {
  // Third search attempt: rejected by the server, the client is not blocked.
  const { results, searches } = await play([
    msg("Gotea el grifo del lavabo desde hace una semana, sin prisa, no tengo foto"),
    { type: "rechazar", text: "Quiero a alguien con más reseñas" },
    msg("Quiero a otro, no quiere a ninguno"),
  ]);
  assertEquals(searches.length, 2);
  assertEquals(results[2].view.phase, "recomendando");
  // A date out of range from the buttons is refused.
  await assertRejects(
    () =>
      play([
        msg("Desde ayer gotea el grifo de la cocina, no es urgente. No tengo foto"),
        { type: "elegir", refs: ["p1"] },
        { type: "fijar_cita", fecha: "2027-02-01", franja: "tarde" },
      ]),
    TurnInputError,
    "invalid_date",
  );
  await assertRejects(
    () =>
      play([
        msg("Desde ayer gotea el grifo de la cocina, no es urgente. No tengo foto"),
        { type: "elegir", refs: ["p9"] },
      ]),
    TurnInputError,
    "invalid_refs",
  );
  await assertRejects(
    () => play([msg("Hay una gotera"), { type: "fijar_cita", fecha: "2026-12-01", franja: "tarde" }]),
    TurnInputError,
  );
});

Deno.test("qué entradas pasan por el modelo", () => {
  const s = initialState();
  assertEquals(needsModel(s, msg("hola")), true);
  assertEquals(needsModel(s, { type: "elegir", refs: ["p1"] }), false);
  assertEquals(needsModel(s, { type: "fijar_cita", fecha: "2026-12-01", franja: "tarde" }), false);
  assertEquals(needsModel({ ...s, phase: "recomendando", searches: 1 }, { type: "rechazar" }), true);
  assertEquals(needsModel({ ...s, phase: "recomendando", searches: 2 }, { type: "rechazar" }), false);
  assertEquals(needsModel(s, { type: "rechazar" }), false); // out of its phase: refused, never counted
});

/** A model that answers from a fixed list, for what the script never does. */
function scripted(answers: unknown[]): ConversationModel {
  return { simulated: false, create: () => Promise.resolve(answers.shift() as ClaudeResponse) };
}
const final = (o: Record<string, unknown>): ClaudeResponse => ({
  stop_reason: "end_turn",
  content: [{
    type: "text",
    text: JSON.stringify({
      accion: "responder",
      mensaje: "Vale.",
      seguridad: null,
      recomendaciones: [],
      elegidos: [],
      cita: { fecha: null, franja: null },
      diagnostico: { oficio: "plumbing", tipo_problema: null, resumen: "", urgencia: "urgente" },
      ...o,
    }),
  }],
});

Deno.test("con olor a gas el servidor no busca aunque el modelo lo pida, y la red pone el consejo fijo", async () => {
  const searches: SearchRequest[] = [];
  const model = scripted([
    {
      stop_reason: "tool_use",
      content: [{
        type: "tool_use",
        id: "t1",
        name: "buscar_profesionales",
        input: { oficio: "plumbing", tipo_problema: null, valoracion_minima: 4 },
      }],
    },
    final({ accion: "fuera_de_oficio", mensaje: "Eso lo ve tu distribuidora." }),
  ]);
  const r = await turn(
    initialState(),
    { today: TODAY, concejo: "Oviedo", history: [] },
    msg("Huele a butano en la cocina"),
    {
      model,
      search: fakeSearch(searches),
      loadPhoto: () => Promise.resolve(""),
    },
  );
  assertEquals(searches.length, 0);
  assertEquals([r.view.phase, r.view.safety, r.simulated, r.safe], [
    "fuera_de_oficio",
    SAFETY_ADVICE.gas,
    false,
    false,
  ]);
  assertEquals(r.messages.map((m) => m.role), ["user", "assistant", "user", "assistant"]);
});

Deno.test("una pregunta disfrazada de respuesta con el tope agotado da la respuesta segura", async () => {
  const state = { ...initialState(), phase: "aclarando" as const, questions: 3 };
  const r = await turn(state, { today: TODAY, concejo: null, history: [] }, msg("no sé"), {
    model: scripted([
      final({
        mensaje: "¿Y eso desde cuándo?",
        diagnostico: { oficio: null, tipo_problema: null, resumen: "", urgencia: "no_se" },
      }),
    ]),
    search: fakeSearch([]),
    loadPhoto: () => Promise.resolve(""),
  });
  assertEquals([r.view.phase, r.safe], ["derivada", true]);
});
