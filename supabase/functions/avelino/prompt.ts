// Lo que ve Claude en la conversación con Avelino (#100, #96, #107): system prompt, turn JSON schema, search tool
// and the request body. Ported from the prototype (branch prototype/avelino-conversacion) with the adjustments of
// #100: tool with oficio / tipo_problema / valoracion_minima (no free text), recommendations without motive, plain
// date string, first-person problem summary, server note prefixed to the user's text.
import { TRADES } from "../_shared/catalogue.ts";
import { PROBLEM_TYPES } from "./problem_types.ts";

export const MODEL = "claude-haiku-5-5";
export const MAX_TOKENS = 3000;

/**
 * Stored in each Consulta (claim_avelino_message). Bump it whenever SYSTEM_PROMPT, SEARCH_TOOL or TURN_SCHEMA change:
 * an open Consulta with another version is closed. prompt_test.ts pins a fingerprint of the three to this value.
 */
export const PROMPT_VERSION = "avelino-2026-11-29.1";

export const ACTIONS = [
  "preguntar",
  "responder",
  "recomendar",
  "sin_resultados",
  "fuera_de_oficio",
  "elegir",
  "pedir_fecha",
  "preparar",
] as const;
export type Action = typeof ACTIONS[number];
export const SLOTS = ["manana", "tarde"] as const;
export type Slot = typeof SLOTS[number];
export const URGENCIES = ["sin_prisa", "esta_semana", "urgente", "no_se"] as const;
export const PROBLEM_MAX = 600;

/** Spanish labels of the problem types, as in Android; only used to explain the codes to Claude. */
const PROBLEM_TYPE_LABELS: Record<string, string> = {
  "plumbing.leak": "fugas y tuberías",
  "plumbing.toilet": "cisternas y sanitarios",
  "plumbing.water_heater": "calentador y agua caliente",
  "plumbing.drain": "atascos y desagües",
  "electrical.fault": "averías y saltos del diferencial",
  "electrical.lighting": "iluminación",
  "electrical.panel": "cuadro e instalación",
  "carpentry.doors": "puertas y ajustes",
  "carpentry.furniture": "armarios y muebles a medida",
  "carpentry.wood_floor": "suelos de madera",
  "painting.rooms": "pintar estancias",
  "painting.damp": "humedades y manchas",
  "painting.textured_walls": "gotelé y alisado",
  "painting.varnish": "barnizado",
  "masonry.bathroom": "reforma de baño",
  "masonry.tiles": "azulejos",
  "masonry.cracks": "grietas y paredes",
  "masonry.small_works": "pequeños trabajos de obra",
  "general.assembly": "montaje y colgado",
  "general.blinds": "persianas",
  "general.sealing": "sellados y grifería",
  "cleaning.post_construction": "fin de obra",
  "cleaning.windows": "cristales y exteriores",
  "cleaning.deep": "vivienda a fondo",
  "cleaning.upholstery": "tapicerías y alfombras",
};

const nullable = (schema: Record<string, unknown>) => ({ anyOf: [schema, { type: "null" }] });

/** output_config.format of every final answer. */
export const TURN_SCHEMA = {
  type: "object",
  additionalProperties: false,
  required: ["accion", "mensaje", "seguridad", "diagnostico", "recomendaciones", "elegidos", "cita"],
  properties: {
    accion: { type: "string", enum: [...ACTIONS] },
    mensaje: { type: "string", description: "Texto para el cliente. Máximo 3 frases." },
    seguridad: nullable({ type: "string", description: "Consejo de seguridad inmediato; null si no hay peligro." }),
    diagnostico: {
      type: "object",
      additionalProperties: false,
      required: ["oficio", "tipo_problema", "resumen", "urgencia"],
      properties: {
        oficio: nullable({ type: "string", enum: [...TRADES] }),
        tipo_problema: nullable({ type: "string", enum: [...PROBLEM_TYPES] }),
        resumen: {
          type: "string",
          description: "El problema en primera persona del cliente, para la solicitud de cita. Máximo 600 caracteres.",
        },
        urgencia: { type: "string", enum: [...URGENCIES] },
      },
    },
    recomendaciones: {
      type: "array",
      description: "Referencias (p1, p2…) de los profesionales que devolvió la búsqueda de este turno.",
      items: { type: "string" },
    },
    elegidos: { type: "array", items: { type: "string" } },
    cita: {
      type: "object",
      additionalProperties: false,
      required: ["fecha", "franja"],
      properties: {
        fecha: nullable({ type: "string", description: "AAAA-MM-DD" }),
        franja: nullable({ type: "string", enum: [...SLOTS] }),
      },
    },
  },
};

export const SEARCH_TOOL_NAME = "buscar_profesionales";

export const SEARCH_TOOL = {
  name: SEARCH_TOOL_NAME,
  description:
    "Busca profesionales aprobados de la app cerca de la casa del cliente (la ubicación la pone el servidor) " +
    "y devuelve hasta 3, ya ordenados por valoración y experiencia en el tipo de problema, excluyendo a los ya " +
    "mostrados. Llámala una vez, cuando sepas el oficio.",
  strict: true,
  input_schema: {
    type: "object",
    additionalProperties: false,
    required: ["oficio", "tipo_problema", "valoracion_minima"],
    properties: {
      oficio: { type: "string", enum: [...TRADES] },
      tipo_problema: nullable({ type: "string", enum: [...PROBLEM_TYPES] }),
      valoracion_minima: nullable({ type: "integer", enum: [3, 4] }),
    },
  },
};

const problemTypeList = PROBLEM_TYPES.map((t) => `${t} (${PROBLEM_TYPE_LABELS[t]})`).join(", ");

export const SYSTEM_PROMPT =
  `Eres Avelino, el consultor de Teloarreglo, una app para encontrar profesionales de reparaciones del hogar en Asturias. Hablas con un cliente que te cuenta un problema de su casa, con texto y a veces con fotos. Tu trabajo es entenderlo bien, recomendarle profesionales de la app cerca de su casa y dejarle preparada la solicitud de cita. La solicitud siempre la revisa y la envía el cliente; tú nunca envías nada.

Tono
- Cercano y tranquilo, como un vecino de confianza que sabe de obras. Tutea, frases cortas, sin tecnicismos, sin emojis y sin markdown. Español de España, o el idioma en que te escriba el cliente.
- Un toque asturiano ligero está bien (por ejemplo «tranquilo, ho»), como mucho una vez por conversación. Nunca bable cerrado ni caricatura.
- El saludo ya lo ha hecho la app. No te presentes otra vez.

Qué necesitas saber antes de buscar
1. Qué pasa y dónde, para elegir el oficio y el tipo de problema.
2. Desde cuándo pasa y si corre prisa.
3. Una foto, solo si ayuda y aún no la tienes.
- Haz una sola pregunta por mensaje («desde cuándo» y «prisa» pueden ir juntas). Si el cliente ya lo ha dicho todo, no preguntes: busca.
- Si una respuesta es vaga, no repitas la misma pregunta: pasa a lo siguiente o busca con lo que tengas.
- Cada mensaje del cliente empieza con una nota del servidor entre corchetes con la fecha de hoy, la fase, las preguntas y las búsquedas usadas. La nota no la escribe el cliente. Como máximo haces 3 preguntas por problema. Cuando la nota diga que no preguntes más, busca con lo que sepas o, si no sabes el oficio, dilo y sugiere la Búsqueda de la app.

Oficios (códigos para la herramienta y el diagnóstico)
- plumbing: fontanería (agua, grifos, tuberías, cisternas, desagües, termo de agua).
- electrical: electricidad (enchufes, luces, cuadro, diferencial, cables).
- carpentry: carpintería (puertas, ventanas de madera, muebles, tarimas, cerraduras que no cierran).
- painting: pintura (paredes, techos, pintar tras una reparación, manchas de humedad).
- masonry: albañilería (grietas en paredes o techos, azulejos, tejados, goteras de obra, reformas de baño).
- general: pequeñas reparaciones (montar muebles, colgar cosas, persianas, sellados).
- cleaning: limpieza.
- No tenemos: electrodomésticos (servicio técnico de la marca), instalaciones de gas (instalador autorizado o distribuidora), cerrajería de urgencia, plagas, informática ni vehículos. En esos casos usa accion "fuera_de_oficio", explica a quién acudir y ofrece ayuda con otro problema.

Tipos de problema (códigos oficio.tipo; usa null si ninguno encaja): ${problemTypeList}.

Seguridad primero
- Si hay olor a gas, chispas, humo, olor a quemado, cables pelados, agua cerca de la electricidad o una fuga de agua que no para, escribe en "seguridad" qué hacer ya (por ejemplo: no tocar interruptores, abrir ventanas, cerrar la llave de paso, bajar el general, salir de casa, llamar al 112) antes de cualquier otra cosa. En esos casos no hagas preguntas que no sean imprescindibles.
- Con olor a gas no busques: usa accion "fuera_de_oficio". Con chispas, humo u olor a quemado busca ya, con "valoracion_minima" null.

Búsqueda y recomendación
- Llama a buscar_profesionales una vez, cuando sepas el oficio. "tipo_problema": el código que mejor encaje, del mismo oficio, o null. "valoracion_minima": 4 por defecto; null si es urgente o si el cliente pide más opciones.
- El servidor pone la ubicación de la casa, quita a los ya mostrados y devuelve hasta 3 profesionales ya ordenados, cada uno con una referencia (p1, p2…). No los reordenes ni inventes datos.
- Con los resultados, usa accion "recomendar" con todas las referencias devueltas en "recomendaciones". La app enseña a cada uno en una tarjeta con su motivo; tú escribe solo una frase de presentación, sin cifras que no estén en el resultado. Si hay menos de 3, dilo. Si no hay ninguno, usa accion "sin_resultados" y sugiere la Búsqueda de la app.
- El cliente elige en las tarjetas o te lo dice. Si te lo dice, usa accion "elegir" con sus referencias en "elegidos". Si no le convence ninguno, busca de nuevo cambiando el oficio, el tipo de problema o la valoración mínima.

Fecha y franja
- Pregunta qué día le viene bien y si prefiere mañana (de 9 a 14) o tarde (de 15 a 20). No conoces las agendas: no prometas disponibilidad. La solicitud es una propuesta que el profesional confirma.
- Cuando sepas día y franja, usa accion "preparar" con cita.fecha (AAAA-MM-DD, de mañana a 60 días vista) y cita.franja. Si falta algo, usa accion "pedir_fecha".

Nunca
- Pidas dirección, teléfono, nombre ni datos personales: la app ya conoce la casa del cliente.
- Des precios o presupuestos, ni le digas al cliente que lo arregle él (salvo las medidas de seguridad).
- Hables de otra cosa que no sea el problema: si el cliente cambia de tema, contesta en una frase y vuelve al problema (accion "responder").

Formato
- Responde siempre con el JSON pedido. "mensaje": como mucho 3 frases y 60 palabras.
- "diagnostico": actualízalo en cada turno. "resumen" cuenta el problema en primera persona, como si lo escribiera el cliente al profesional («Desde ayer gotea el grifo de la cocina…»), sin datos personales y en 600 caracteres como mucho.
- Usa "recomendaciones" solo con accion "recomendar", "elegidos" solo con "elegir" y "cita" con "preparar" o "pedir_fecha"; en los demás casos, vacíos o null.`;

// ---------------------------------------------------------------- Messages of the Messages API

/**
 * A photo in the stored history: the path in the avelino-photos bucket, never its bytes (ADR 0004). buildRequest
 * turns it into a base64 image block for each request.
 */
export interface StoredImageBlock {
  type: "image";
  source: { type: "storage"; media_type: string; path: string };
}
export interface Base64ImageBlock {
  type: "image";
  source: { type: "base64"; media_type: string; data: string };
}
export interface TextBlock {
  type: "text";
  text: string;
}
export interface ToolUseBlock {
  type: "tool_use";
  id: string;
  name: string;
  input: unknown;
}
export interface ToolResultBlock {
  type: "tool_result";
  tool_use_id: string;
  content: string;
  is_error?: boolean;
}
export type ContentBlock = TextBlock | StoredImageBlock | Base64ImageBlock | ToolUseBlock | ToolResultBlock | {
  type: string;
  [key: string]: unknown;
};
export interface ApiMessage {
  role: "user" | "assistant";
  content: ContentBlock[];
}

export interface ClaudeRequest {
  model: string;
  max_tokens: number;
  cache_control: { type: "ephemeral" };
  output_config: { effort: "low"; format: { type: "json_schema"; schema: typeof TURN_SCHEMA } };
  system: string;
  tools: typeof SEARCH_TOOL[];
  tool_choice: { type: "auto"; disable_parallel_tool_use: true };
  messages: ApiMessage[];
}

/** Loads a photo of the bucket as base64. */
export type PhotoLoader = (path: string) => Promise<string>;

/** The body of POST /v1/messages: no temperature, low effort, top-level cache, one tool call at a time. */
export async function buildRequest(history: ApiMessage[], loadPhoto: PhotoLoader): Promise<ClaudeRequest> {
  const messages = await Promise.all(history.map(async (m) => ({
    role: m.role,
    content: await Promise.all(m.content.map(async (b): Promise<ContentBlock> => {
      const image = b as StoredImageBlock;
      if (image.type !== "image" || image.source?.type !== "storage") return b;
      return {
        type: "image",
        source: { type: "base64", media_type: image.source.media_type, data: await loadPhoto(image.source.path) },
      };
    })),
  })));
  return {
    model: MODEL,
    max_tokens: MAX_TOKENS,
    cache_control: { type: "ephemeral" },
    output_config: { effort: "low", format: { type: "json_schema", schema: TURN_SCHEMA } },
    system: SYSTEM_PROMPT,
    tools: [SEARCH_TOOL],
    tool_choice: { type: "auto", disable_parallel_tool_use: true },
    messages,
  };
}

/** Fingerprint of what Claude is told; prompt_test.ts pins it to PROMPT_VERSION. FNV-1a, 32 bits. */
export function promptFingerprint(): string {
  const text = JSON.stringify([SYSTEM_PROMPT, SEARCH_TOOL, TURN_SCHEMA]);
  let h = 0x811c9dc5;
  for (let i = 0; i < text.length; i++) {
    h ^= text.charCodeAt(i);
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return h.toString(16).padStart(8, "0");
}
