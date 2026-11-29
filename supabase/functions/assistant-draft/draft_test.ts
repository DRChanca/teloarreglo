import { assert, assertEquals, assertFalse, assertRejects } from "jsr:@std/assert@1.0.13";
import { type ClaudeClient, type DraftStore, DraftError, MODEL, prepareDraft, type StoredContext } from "./draft.ts";

const context = (): StoredContext => ({
  context: {
    messages: [
      { author: "client", text: "Hola, soy Lucía Fernández Prieto, vivo en Calle Uría 12, 3ºB, Oviedo. Llamad al 611 222 333",
        at: "2026-11-29T09:00:00Z", photo: null },
      { author: "client", text: "", at: "2026-11-29T09:01:00Z", photo: "conv/client/1.jpg" },
      { author: "professional", text: "¿Desde cuándo gotea?", at: "2026-11-29T09:05:00Z", photo: null },
    ],
    profile: { name: "Fontanería Asistente", trades: ["plumbing"], services: ["Fugas y grifos"],
      prices: [{ service: "Cambio de grifo", price_cents: 4500 }] },
    appointment: { problem: "Grifo que gotea en Calle Uría 12", requested_start: "2026-12-01T09:00:00Z",
      requested_end: "2026-12-01T10:00:00Z", stage: "pending" },
    agenda: { default_duration_minutes: 60,
      free: [{ start: "2026-12-01T08:00:00+00:00", end: "2026-12-01T13:00:00+00:00" }] },
  },
  redact: ["Calle Uría 12, 3ºB, Oviedo", "Calle Uría 12", "+34611222333", "611222333", "Lucía Fernández Prieto"],
});

function store(overrides: Partial<DraftStore> = {}) {
  const claims: [string, string][] = [];
  const base: DraftStore = {
    async claim(conversation, kind) { claims.push([conversation, kind]); return { used: 1, limit: 30, remaining: 29 }; },
    async context() { return context(); },
    async photo() { return { media_type: "image/jpeg", data: "AAAA" }; },
  };
  return { claims, store: { ...base, ...overrides } };
}

function claude(reply: unknown) {
  const sent: Record<string, unknown>[] = [];
  const client: ClaudeClient = { async create(body) { sent.push(body); return reply; } };
  return { sent, client };
}

const textReply = { content: [{ type: "text", text: "Hola, puedo pasar el martes a las 9:00 para cambiar el grifo." }] };
const proposalReply = { content: [{ type: "tool_use", name: "proposal_draft",
  input: { scope: "Cambio de grifo de cocina", amount_cents: 4500, start_at: "2026-12-01T08:00:00Z", duration_minutes: 60 } }] };

Deno.test("the request to Claude never carries the client's address, contact phone or full name", async () => {
  const { store: db } = store();
  for (const [kind, reply] of [["message", textReply], ["proposal", proposalReply]] as const) {
    const { sent, client } = claude(reply);
    await prepareDraft({ store: db, claude: client, conversationId: "c1", kind });
    const body = JSON.stringify(sent[0]);
    for (const secret of ["Uría", "611222333", "611 222 333", "+34611222333", "Lucía", "Fernández", "Prieto"]) {
      assertFalse(body.includes(secret), `${kind}: ${secret} must not reach Claude`);
    }
    assert(body.includes("¿Desde cuándo gotea?"), "the rest of the conversation is sent");
    assert(body.includes("Cambio de grifo"), "the profile prices are sent");
    assert(body.includes("2026-12-01T08:00:00"), "the free agenda is sent");
  }
});

Deno.test("photos of the conversation travel as images, and the model is Claude Haiku", async () => {
  const { store: db } = store();
  const { sent, client } = claude(textReply);
  await prepareDraft({ store: db, claude: client, conversationId: "c1", kind: "message" });
  assertEquals(sent[0].model, MODEL);
  assertEquals(MODEL, "claude-haiku-5-5");
  assert(JSON.stringify(sent[0]).includes('"type":"image"'));
});

Deno.test("a message draft comes back as text, never sent, with the drafts left today", async () => {
  const { store: db, claims } = store();
  const { client } = claude(textReply);
  const draft = await prepareDraft({ store: db, claude: client, conversationId: "c1", kind: "message" });
  assertEquals(draft, { kind: "message", simulated: false, remaining: 29,
    text: "Hola, puedo pasar el martes a las 9:00 para cambiar el grifo." });
  assertEquals(claims, [["c1", "message"]]);
});

Deno.test("a proposal draft comes back as scope, price and time", async () => {
  const { store: db } = store();
  const { client } = claude(proposalReply);
  const draft = await prepareDraft({ store: db, claude: client, conversationId: "c1", kind: "proposal" });
  assertEquals(draft, { kind: "proposal", simulated: false, remaining: 29,
    proposal: { scope: "Cambio de grifo de cocina", amount_cents: 4500, start_at: "2026-12-01T08:00:00Z", duration_minutes: 60 } });
});

Deno.test("without an API key the draft is simulated and marked as such", async () => {
  const { store: db } = store();
  const message = await prepareDraft({ store: db, claude: null, conversationId: "c1", kind: "message" });
  assertEquals(message.simulated, true);
  assert(message.text && message.text.length > 0);
  assertFalse(message.text!.includes("Lucía"));
  const proposal = await prepareDraft({ store: db, claude: null, conversationId: "c1", kind: "proposal" });
  assertEquals(proposal.simulated, true);
  assertEquals(proposal.proposal, { scope: "Grifo que gotea en [dirección]", amount_cents: 4500,
    start_at: "2026-12-01T08:00:00.000Z", duration_minutes: 60 });
});

Deno.test("an error or an unusable answer from Claude gives a simulated draft", async () => {
  const { store: db } = store();
  const failing: ClaudeClient = { async create() { throw new Error("overloaded"); } };
  assertEquals((await prepareDraft({ store: db, claude: failing, conversationId: "c1", kind: "message" })).simulated, true);
  const { client: empty } = claude({ content: [] });
  assertEquals((await prepareDraft({ store: db, claude: empty, conversationId: "c1", kind: "message" })).simulated, true);
  const { client: bad } = claude({ content: [{ type: "tool_use", name: "proposal_draft", input: { scope: "", amount_cents: -1 } }] });
  assertEquals((await prepareDraft({ store: db, claude: bad, conversationId: "c1", kind: "proposal" })).simulated, true);
});

Deno.test("plan and daily limit are respected: a refused claim never reaches Claude", async () => {
  for (const reason of ["assistant_plan_required", "assistant_daily_limit", "permission_denied"] as const) {
    const { store: db } = store({ async claim() { throw new DraftError(reason); } });
    const { sent, client } = claude(textReply);
    const error = await assertRejects(() => prepareDraft({ store: db, claude: client, conversationId: "c1", kind: "message" }), DraftError);
    assertEquals(error.reason, reason);
    assertEquals(sent.length, 0);
  }
});

Deno.test("the draft is claimed before the context is read", async () => {
  const order: string[] = [];
  const { store: db } = store({
    async claim() { order.push("claim"); return { used: 1, limit: 30, remaining: 29 }; },
    async context() { order.push("context"); return context(); },
  });
  await prepareDraft({ store: db, claude: null, conversationId: "c1", kind: "message" });
  assertEquals(order, ["claim", "context"]);
});
