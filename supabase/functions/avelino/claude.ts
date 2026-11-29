// Claude para Avelino (#96, #107): the real ConversationModel. It sends the body built by buildRequest as is and
// throws on any HTTP or network error; turn() then answers the safe response of the phase.
import type { ClaudeResponse, ConversationModel } from "./conversation.ts";

type Fetch = (url: string, init: RequestInit) => Promise<Response>;

export const ANTHROPIC_URL = "https://api.anthropic.com/v1/messages";
/** Below the Edge Function limit, leaving room for the second call of a turn with a search. */
const TIMEOUT_MS = 25_000;

export function anthropicModel(key: string, fetchFn: Fetch = fetch): ConversationModel {
  return {
    simulated: false,
    async create(body) {
      const response = await fetchFn(ANTHROPIC_URL, {
        method: "POST",
        headers: { "x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json" },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
      if (!response.ok) throw new Error(`anthropic_${response.status}`);
      return await response.json() as ClaudeResponse;
    },
  };
}
