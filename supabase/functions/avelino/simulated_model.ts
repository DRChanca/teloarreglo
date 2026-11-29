// Respuesta simulada de Avelino (#100, #107): a deterministic script behind the same interface as Claude. It is
// production's answer without an Anthropic key, and the model of the tests. It reads only what Claude would read:
// the messages (with the server note at the head of each client message) and the tool results.
import type { ConversationModel } from "./conversation.ts";
import type { ProblemType } from "./problem_types.ts";
import { type ApiMessage, type ClaudeRequest, type ContentBlock, SEARCH_TOOL_NAME } from "./prompt.ts";
import { addDays, longDate } from "./dates.ts";
import { dangerIn, SAFETY_ADVICE } from "./safety.ts";

export type InjectedFailure = "json" | "refusal" | "max_tokens" | "error" | "pregunta_de_mas" | "ref_inventada";

export interface SimulatedModel extends ConversationModel {
  /** The next answer fails this way; «ref_inventada» waits for the next tool result. */
  nextFailure: InjectedFailure | null;
  /** Requests received, for tests. */
  readonly requests: ClaudeRequest[];
}

const TRADE_NAMES: Record<string, string> = {
  plumbing: "fontanería",
  electrical: "electricidad",
  carpentry: "carpintería",
  painting: "pintura",
  masonry: "albañilería",
  general: "reparaciones generales",
  cleaning: "limpieza",
};

const TRADE_WORDS: [RegExp, string, [RegExp, ProblemType][]][] = [
  [/(humedad|grieta|azulej|tejado|gotera)/i, "masonry", [[/grieta/i, "masonry.cracks"], [/azulej/i, "masonry.tiles"]]],
  [/(grifo|fuga|gotea|goteo|tuber|cisterna|desag|atasc|termo|fregadero|lavabo|inodoro|váter|agua)/i, "plumbing", [
    [/(cisterna|inodoro|váter)/i, "plumbing.toilet"],
    [/(desag|atasc)/i, "plumbing.drain"],
    [/termo/i, "plumbing.water_heater"],
    [/(grifo|fuga|gotea|goteo|tuber)/i, "plumbing.leak"],
  ]],
  [/(enchuf|luz|luces|diferencial|cuadro|chisp|cable|bombilla|quemado)/i, "electrical", [
    [/(enchuf|chisp|diferencial|quemado)/i, "electrical.fault"],
    [/(luz|luces|bombilla)/i, "electrical.lighting"],
    [/cuadro/i, "electrical.panel"],
  ]],
  [/(puerta|ventana de madera|armario|tarima|cajón)/i, "carpentry", [
    [/puerta/i, "carpentry.doors"],
    [/armario/i, "carpentry.furniture"],
    [/tarima/i, "carpentry.wood_floor"],
  ]],
  [/(pintar|pintura|pared desconchada)/i, "painting", [[/./, "painting.rooms"]]],
  [/(montar|colgar|estanter)/i, "general", [[/./, "general.assembly"]]],
  [/(limpi|chimenea)/i, "cleaning", []],
];
const OUT_OF_TRADE = /(lavadora|nevera|frigor|lavavajillas|horno|vitro|ordenador|coche|cucaracha|ratas|plaga)/i;
const OFF_TOPIC = /(tiempo va a hacer|fútbol|futbol|quién eres|chiste|receta)/i;
const WHEN =
  /(desde|hace |ayer|hoy|esta mañana|semana|días|dias|mes|siempre|prisa|urgente|cuanto antes|no corre|cuando (sea|puedas))/i;
const NO_PHOTO = /(no tengo foto|no puedo (hacer|sacar)|no hace falta foto|sin foto)/i;
const HEADER = /^\[(Nota del servidor|Contexto)\][^\n]*\n?/gm;

const isToolResult = (m: ApiMessage) => m.role === "user" && m.content[0]?.type === "tool_result";
const textOf = (m: ApiMessage) =>
  m.content.filter((b): b is { type: "text"; text: string } => b.type === "text").map((b) => b.text).join(" ");
const imagesIn = (m: ApiMessage) => m.content.filter((b) => b.type === "image").length;

export function createSimulatedModel(): SimulatedModel {
  let toolIds = 0;
  const model: SimulatedModel = {
    simulated: true,
    nextFailure: null,
    requests: [],
    create(body) {
      model.requests.push(body);
      return Promise.resolve(answer(body));
    },
  };

  function answer(body: ClaudeRequest) {
    const failure = model.nextFailure;
    const msgs = body.messages;
    const last = msgs[msgs.length - 1];
    const toolResult = isToolResult(last);
    if (failure !== "ref_inventada" || toolResult) model.nextFailure = null;
    const usage = { input_tokens: Math.round(JSON.stringify(msgs).length / 3.2), output_tokens: 150 };
    const reply = (o: Record<string, unknown>) => {
      const text = failure === "json" ? JSON.stringify(o).slice(0, 40) : JSON.stringify(o);
      return { content: [{ type: "text", text }] as ContentBlock[], stop_reason: "end_turn", usage };
    };
    if (failure === "error") throw new Error("simulated HTTP 529");
    if (failure === "refusal") return { content: [], stop_reason: "refusal", usage };
    if (failure === "max_tokens") {
      return { content: [{ type: "text", text: '{"accion":"preg' }], stop_reason: "max_tokens", usage };
    }

    const clientMsgs = msgs.filter((m) => m.role === "user" && !isToolResult(m));
    const noteText = textOf(clientMsgs.findLast((m) => textOf(m).startsWith("[Nota del servidor]")) ?? last);
    const phase = noteText.match(/Fase: (\w+)/)?.[1] ?? "aclarando";
    const questions = Number(noteText.match(/Preguntas usadas: (\d+)/)?.[1] ?? 0);
    const today = noteText.match(/\((\d{4}-\d{2}-\d{2})\)/)?.[1] ?? "2026-01-01";
    const clientTexts = clientMsgs.map((m) => textOf(m).replace(HEADER, "").trim());
    const all = clientTexts.join(" ");
    const lastClient = clientTexts[clientTexts.length - 1] ?? "";
    const photos = clientMsgs.reduce((n, m) => n + imagesIn(m), 0);
    const assistant = msgs.filter((m) => m.role === "assistant").map(textOf).join(" ");
    const danger = dangerIn(all);
    const found = TRADE_WORDS.find(([re]) => re.test(all));
    const trade = found?.[1] ?? null;
    const problemType = found?.[2].find(([re]) => re.test(all))?.[1] ?? null;
    const urgent = /((?<!no es )urgente|cuanto antes|ya mismo|no para)/i.test(all) || !!danger;
    const withTrade = clientTexts.map((t) => t.replace(/\([^)]*\)/g, "").replace(/\[[^\]]*\]/g, "").trim())
      .find((t) => found && found[0].test(t)) ?? "";
    const sentence = withTrade.split(/(?<=[.!?])\s/)[0].replace(/[.!?]$/, "").slice(0, 300);
    const diagnosis = {
      oficio: trade,
      tipo_problema: problemType,
      resumen: trade && sentence ? `${sentence.charAt(0).toUpperCase()}${sentence.slice(1)}.` : "",
      urgencia: urgent
        ? "urgente"
        : /no corre|sin prisa|cuando (sea|puedas)/i.test(all)
        ? "sin_prisa"
        : /semana/i.test(all)
        ? "esta_semana"
        : "no_se",
    };
    const dangerNow = dangerIn(lastClient);
    const base = {
      seguridad: dangerNow ? SAFETY_ADVICE[dangerNow] : null,
      diagnostico: diagnosis,
      recomendaciones: [] as string[],
      elegidos: [] as string[],
      cita: { fecha: null as string | null, franja: null as string | null },
    };
    const ask = (mensaje: string) => reply({ ...base, accion: "preguntar", mensaje });
    const say = (mensaje: string) => reply({ ...base, accion: "responder", mensaje });
    const search = (minRating: 4 | null) => ({
      content: [{
        type: "tool_use",
        id: `toolu_sim_${++toolIds}`,
        name: SEARCH_TOOL_NAME,
        input: { oficio: trade, tipo_problema: problemType, valoracion_minima: minRating },
      }] as ContentBlock[],
      stop_reason: "tool_use",
      usage,
    });

    if (failure === "pregunta_de_mas") return ask("¿Y de qué color son los azulejos?");

    if (toolResult) {
      const result = JSON.parse(String((last.content[0] as { content: string }).content));
      if (result.error) return say("Ahora mismo no puedo buscar más. Prueba la Búsqueda de la app.");
      const refs: string[] = result.resultados.map((p: { ref: string }) => p.ref);
      if (!refs.length) {
        return reply({
          ...base,
          accion: "sin_resultados",
          mensaje: `No encuentro profesionales de ${
            TRADE_NAMES[trade ?? ""] ?? "ese oficio"
          } cerca de tu casa en la app. Prueba la Búsqueda con otro oficio o vuelve en unos días.`,
        });
      }
      if (failure === "ref_inventada") refs[0] = "p99";
      const few = refs.length < 3 ? ` Solo he encontrado ${refs.length}.` : "";
      return reply({
        ...base,
        accion: "recomendar",
        recomendaciones: refs,
        mensaje: `${
          urgent ? "Por lo que cuentas, mejor no esperar." : "Mira, para esto te recomiendo a estos."
        }${few} Marca los que quieras y te preparo la solicitud.`,
      });
    }

    if (phase === "fecha") {
      const day = /pasado mañana/i.test(lastClient)
        ? addDays(today, 2)
        : /(^|[^a])\s*mañana(?! por)|^mañana/i.test(lastClient.replace(/por la mañana/gi, ""))
        ? addDays(today, 1)
        : nextDay(lastClient, today);
      const slot = /tarde/i.test(lastClient) ? "tarde" : /(por la mañana|temprano)/i.test(lastClient) ? "manana" : null;
      if (day && slot) {
        return reply({
          ...base,
          accion: "preparar",
          cita: { fecha: day, franja: slot },
          mensaje: `Hecho: te dejo la solicitud para el ${longDate(day)} por la ${
            slot === "manana" ? "mañana" : "tarde"
          }. Revísala y envíala tú cuando quieras.`,
        });
      }
      return reply({
        ...base,
        accion: "pedir_fecha",
        cita: { fecha: day, franja: slot },
        mensaje: day
          ? `¿El ${longDate(day)} mejor por la mañana o por la tarde?`
          : "¿Qué día te viene bien? Dime por ejemplo «el jueves por la tarde».",
      });
    }

    if (phase === "recomendando") {
      if (/no quiere a ninguno/.test(lastClient)) return search(/reseñ|valorac|mejor/i.test(lastClient) ? 4 : null);
      const refs = noteText.match(/Recomendados: ([^.]*)/)?.[1].match(/\bp\d+\b/g) ?? [];
      const order: [RegExp, number][] = [[/primer/i, 0], [/segund/i, 1], [/tercer/i, 2]];
      const chosen = order.filter(([re]) => re.test(lastClient)).map(([, i]) => refs[i]).filter(Boolean);
      if (/(todos|los tres)/i.test(lastClient)) chosen.push(...refs);
      if (chosen.length) {
        return reply({
          ...base,
          accion: "elegir",
          elegidos: [...new Set(chosen)],
          mensaje: "Perfecto. ¿Qué día te vendría bien, y mejor por la mañana (9 a 14) o por la tarde (15 a 20)?",
        });
      }
      return say(
        "Si quieres, marca en las tarjetas los que te interesen; si ninguno te encaja, dime qué buscas distinto.",
      );
    }

    if (phase === "preparada") {
      return say(
        "Tienes las solicitudes listas para revisar y enviar. Si tienes otro problema, empieza una nueva consulta.",
      );
    }

    // aclarando (and derivada / sin_resultados / fuera_de_oficio)
    if (OFF_TOPIC.test(lastClient)) {
      return reply({
        ...base,
        accion: "responder",
        seguridad: null,
        mensaje:
          "De eso no te sé decir, yo entiendo de arreglos de casa. Volviendo a lo tuyo, cuéntame lo que te pasa y lo miramos.",
      });
    }
    if (danger === "gas") {
      return reply({
        ...base,
        accion: "fuera_de_oficio",
        mensaje:
          "Lo del gas lo tiene que ver un instalador autorizado o tu distribuidora, y en la app no tenemos ese oficio. Primero ponte a salvo; si luego necesitas otra cosa, aquí estoy.",
      });
    }
    if (OUT_OF_TRADE.test(all)) {
      return reply({
        ...base,
        accion: "fuera_de_oficio",
        mensaje:
          "Eso es cosa del servicio técnico de la marca; en la app no tenemos ese oficio. Si tienes otro arreglo en casa, cuéntamelo.",
      });
    }
    const capped = questions >= 3 || /No hagas más preguntas/.test(noteText);
    if (trade && (capped || danger)) return search(urgent ? null : 4);
    const giveUp =
      "No acabo de saber qué oficio necesitas. Prueba la Búsqueda de la app, o cuéntamelo con otras palabras.";
    if (capped) return say(giveUp);
    const askedWhat = (assistant.match(/qué es lo que (falla|pasa)|de agua, de luz/gi) ?? []).length;
    const askedWhen = /desde cuándo/i.test(assistant);
    const askedPhoto = /foto\?/i.test(assistant);
    if (!trade) {
      if (askedWhat === 0) {
        return ask(
          photos && !all.replace(/\([^)]*\)/g, "").trim()
            ? "Veo la foto, pero no quiero adivinar: ¿qué es lo que falla y en qué parte de la casa?"
            : "Cuéntame un poco más: ¿qué es lo que falla y en qué parte de la casa?",
        );
      }
      if (askedWhat === 1) {
        return ask("Para mandarte a quien toca: ¿es algo de agua, de luz, de una puerta o mueble, de paredes…?");
      }
      if (!askedPhoto && !photos) return ask("¿Me mandas una foto? Así veo yo qué es.");
      return say(giveUp);
    }
    if (!WHEN.test(all) && !askedWhen) return ask("¿Desde cuándo te pasa? ¿Te corre prisa o puede esperar unos días?");
    if (!photos && !NO_PHOTO.test(all) && !askedPhoto) {
      return ask("¿Me mandas una foto? Así afino mejor a quién llamar.");
    }
    return search(urgent ? null : 4);
  }

  return model;
}

function nextDay(text: string, today: string): string | null {
  const names = ["domingo", "lunes", "martes", "mi[eé]rcoles", "jueves", "viernes", "s[aá]bado"];
  const i = names.findIndex((d) => new RegExp(d, "i").test(text));
  if (i >= 0) {
    const weekday = new Date(`${today}T12:00:00Z`).getUTCDay();
    return addDays(today, ((i - weekday + 7) % 7) || 7);
  }
  return null;
}
