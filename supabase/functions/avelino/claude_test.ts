import { assertEquals, assertRejects } from "jsr:@std/assert@1.0.13";
import { anthropicModel } from "./claude.ts";
import { buildRequest, MAX_TOKENS, MODEL } from "./prompt.ts";

const history = [{ role: "user" as const, content: [{ type: "text" as const, text: "Gotea el grifo" }] }];

Deno.test("el modelo real envía el cuerpo de buildRequest sin tocarlo, con la clave y la versión de la API", async () => {
  const sent: { url: string; init: RequestInit }[] = [];
  const answer = { content: [{ type: "text", text: "{}" }], stop_reason: "end_turn", usage: { input_tokens: 9 } };
  const fakeFetch = (url: string | URL | Request, init?: RequestInit) => {
    sent.push({ url: String(url), init: init! });
    return Promise.resolve(new Response(JSON.stringify(answer), { status: 200 }));
  };
  const model = anthropicModel("sk-test", fakeFetch);
  const body = await buildRequest(history, () => Promise.resolve(""));

  assertEquals(await model.create(body), answer);
  assertEquals(model.simulated, false);
  assertEquals(sent[0].url, "https://api.anthropic.com/v1/messages");
  assertEquals(sent[0].init.method, "POST");
  const headers = new Headers(sent[0].init.headers);
  assertEquals(headers.get("x-api-key"), "sk-test");
  assertEquals(headers.get("anthropic-version"), "2023-06-01");
  const json = JSON.parse(sent[0].init.body as string);
  assertEquals(json, JSON.parse(JSON.stringify(body)));
  assertEquals([json.model, json.max_tokens, "temperature" in json], [MODEL, MAX_TOKENS, false]);
});

Deno.test("el modelo real lanza ante un error HTTP o de red (el turno da la respuesta segura)", async () => {
  const body = await buildRequest(history, () => Promise.resolve(""));
  const overloaded = anthropicModel("k", () => Promise.resolve(new Response("{}", { status: 529 })));
  await assertRejects(() => overloaded.create(body), Error, "anthropic_529");
  const offline = anthropicModel("k", () => Promise.reject(new TypeError("network")));
  await assertRejects(() => offline.create(body), TypeError);
});
