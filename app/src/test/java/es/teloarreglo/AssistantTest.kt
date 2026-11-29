package es.teloarreglo

import es.teloarreglo.assistant.AssistantDraft
import es.teloarreglo.assistant.AssistantException
import es.teloarreglo.assistant.AssistantFailure
import es.teloarreglo.assistant.DraftKind
import es.teloarreglo.assistant.HttpAssistant
import es.teloarreglo.assistant.ProposalFields
import es.teloarreglo.assistant.composerWithDraft
import es.teloarreglo.assistant.proposalFormFill
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AssistantTest {
    private fun assistant(status: HttpStatusCode, body: String, check: (String, String, String?) -> Unit = { _, _, _ -> }) =
        HttpAssistant("https://assistant.example.org/", "public-key", HttpClient(MockEngine { request ->
            check(request.url.encodedPath, (request.body as? TextContent)?.text ?: "", request.headers[HttpHeaders.Authorization])
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }), token = { "session-token" })

    @Test fun aMessageDraftIsAskedWithTheSessionAndComesBackAsText() = runTest {
        var sent = ""
        val draft = assistant(HttpStatusCode.OK, """{"kind":"message","simulated":false,"remaining":29,"text":"Hola, paso el martes"}""") { path, body, auth ->
            assertEquals("/functions/v1/assistant-draft", path)
            assertEquals("Bearer session-token", auth)
            sent = body
        }.draft("c1", DraftKind.MESSAGE)
        assertEquals("""{"conversation_id":"c1","kind":"message"}""", sent)
        assertEquals("Hola, paso el martes", draft.text)
        assertEquals(29, draft.remaining)
        assertFalse(draft.simulated)
    }

    @Test fun aSimulatedDraftIsMarkedAsSuch() = runTest {
        val draft = assistant(HttpStatusCode.OK, """{"kind":"proposal","simulated":true,"remaining":3,
            "proposal":{"scope":"Grifo","amount_cents":4500,"start_at":"2026-12-01T08:00:00.000Z","duration_minutes":60}}""")
            .draft("c1", DraftKind.PROPOSAL)
        assertTrue(draft.simulated)
        assertEquals(4500, draft.proposal!!.amountCents)
    }

    @Test fun planLimitAndNetworkAreToldApart() = runTest {
        val cases = mapOf(
            HttpStatusCode.Forbidden to AssistantFailure.PLAN,
            HttpStatusCode.TooManyRequests to AssistantFailure.LIMIT,
            HttpStatusCode.ServiceUnavailable to AssistantFailure.SERVICE,
        )
        for ((status, failure) in cases) {
            val error = runCatching { assistant(status, """{"error":"x"}""").draft("c1", DraftKind.MESSAGE) }.exceptionOrNull()
            assertEquals(failure, (error as AssistantException).failure)
        }
        val signedOut = HttpAssistant("https://a.example.org", "k", HttpClient(MockEngine { error("never called") }), token = { null })
        assertEquals(AssistantFailure.ACCESS,
            (runCatching { signedOut.draft("c1", DraftKind.MESSAGE) }.exceptionOrNull() as AssistantException).failure)
    }

    @Test fun theDraftFillsTheEditableBoxAndIsNeverSent() {
        val draft = AssistantDraft(DraftKind.MESSAGE, simulated = false, remaining = 10, text = "Hola, paso el martes")
        assertEquals("Hola, paso el martes", composerWithDraft("", draft))
        assertEquals("Hola, paso el martes", composerWithDraft("borrador viejo", draft))
        assertEquals("lo que había", composerWithDraft("lo que había", draft.copy(text = null)))
        assertEquals(4000, composerWithDraft("", draft.copy(text = "x".repeat(5000))).length)
    }

    @Test fun aProposalDraftFillsScopePriceAndTimeOfTheForm() {
        val draft = AssistantDraft(DraftKind.PROPOSAL, simulated = false, remaining = 10,
            proposal = ProposalFields("Cambio de grifo", 4550, "2026-12-01T08:00:00Z", 90))
        val fill = proposalFormFill(draft, ZoneId.of("Europe/Madrid"))!!
        assertEquals("Cambio de grifo", fill.scope)
        assertEquals("45,50", fill.amount)
        assertEquals("2026-12-01", fill.date)
        assertEquals("09:00", fill.start)
        assertEquals("90", fill.minutes)
        val noPrice = proposalFormFill(draft.copy(proposal = ProposalFields("Grifo", null, null, 60)), ZoneId.of("Europe/Madrid"))!!
        assertNull(noPrice.amount)
        assertNull(noPrice.date)
        assertNull(proposalFormFill(draft.copy(proposal = null), ZoneId.of("UTC")))
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), draft.proposal!!.startInstant)
    }
}
