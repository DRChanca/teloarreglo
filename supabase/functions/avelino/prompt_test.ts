import { assert, assertEquals } from "jsr:@std/assert@1.0.13";
import { PROBLEM_TYPES } from "./problem_types.ts";
import { buildRequest, PROMPT_VERSION, promptFingerprint, SEARCH_TOOL, TURN_SCHEMA } from "./prompt.ts";

Deno.test("la versión del prompt cambia con el prompt, la herramienta o el esquema", () => {
  // If this fails, bump PROMPT_VERSION and update the pair: open Consultas with the old version are closed.
  assertEquals([PROMPT_VERSION, promptFingerprint()], ["avelino-2026-11-29.1", "c11f9e6e"]);
});

Deno.test("la herramienta busca por oficio, tipo de problema y valoración mínima, sin texto libre", () => {
  const props = SEARCH_TOOL.input_schema.properties;
  assertEquals(Object.keys(props), ["oficio", "tipo_problema", "valoracion_minima"]);
  assertEquals(props.tipo_problema.anyOf[0].enum, [...PROBLEM_TYPES]);
  assertEquals(props.valoracion_minima, { anyOf: [{ type: "integer", enum: [3, 4] }, { type: "null" }] });
  assert(SEARCH_TOOL.strict);
});

Deno.test("las recomendaciones del JSON son solo referencias y la fecha es una cadena simple", () => {
  assertEquals(TURN_SCHEMA.properties.recomendaciones.items, { type: "string" });
  assertEquals(JSON.stringify(TURN_SCHEMA).includes('"format"'), false);
});

Deno.test("la petición: Haiku, 3000 tokens, esfuerzo bajo, caché, herramienta estricta y fotos en base64", async () => {
  const body = await buildRequest([
    {
      role: "user",
      content: [{ type: "image", source: { type: "storage", media_type: "image/png", path: "u/c/1.png" } }, {
        type: "text",
        text: "hola",
      }],
    },
  ], (path) => Promise.resolve(`data-of-${path}`));
  assertEquals(body.model, "claude-haiku-5-5");
  assertEquals(body.max_tokens, 3000);
  assertEquals(body.cache_control, { type: "ephemeral" });
  assertEquals(body.output_config.effort, "low");
  assertEquals(body.output_config.format.type, "json_schema");
  assertEquals(body.tool_choice, { type: "auto", disable_parallel_tool_use: true });
  assertEquals("temperature" in body, false);
  assertEquals(body.messages[0].content[0], {
    type: "image",
    source: { type: "base64", media_type: "image/png", data: "data-of-u/c/1.png" },
  });
});
