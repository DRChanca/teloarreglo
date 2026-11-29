package es.teloarreglo

import es.teloarreglo.appointments.Appointment
import es.teloarreglo.appointments.SupabaseVisitConfirmations
import es.teloarreglo.appointments.VisitAnswer
import es.teloarreglo.appointments.VisitConfirmationException
import es.teloarreglo.appointments.VisitConfirmationFailure
import es.teloarreglo.appointments.VisitConfirmationView
import es.teloarreglo.appointments.visitConfirmationView
import es.teloarreglo.notices.NoticeTopic
import es.teloarreglo.notices.topicOf
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class VisitConfirmationTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun appointment(confirmation: String?, stage: String = "confirmed") = json.decodeFromString<Appointment>("""
        {"id":"a1","conversation_id":"c1","client_id":"client","professional_id":"pro","request_id":"r1","problem":"Grifo",
         "requested_start":"2030-01-15T08:00:00+00:00","requested_end":"2030-01-15T09:00:00+00:00","version":1,
         "stage":"$stage","created_at":"2030-01-01T08:00:00+00:00"${confirmation?.let { ",\"visit_confirmations\":$it" } ?: ""}}""")

    private val asked = """{"appointment_id":"a1","starts_at":"2030-01-15T08:00:00+00:00","asked_at":"2030-01-15T06:00:00+00:00",
        "answer":null,"answered_at":null}"""
    private val late = asked.replace("\"answer\":null,\"answered_at\":null", "\"answer\":\"late\",\"answered_at\":\"2030-01-15T06:10:00+00:00\"")

    @Test fun theClientIsAskedWithThreeChoicesWhileTheQuestionIsOpen() {
        assertEquals(VisitConfirmationView.Ask(null), visitConfirmationView(appointment(asked), isClient = true))
        assertEquals(VisitConfirmationView.Ask(VisitAnswer.LATE), visitConfirmationView(appointment(late), isClient = true))
    }

    @Test fun theProfessionalSeesTheAnswerInTheAppointment() {
        assertEquals(VisitConfirmationView.Answer(VisitAnswer.LATE), visitConfirmationView(appointment(late), isClient = false))
        assertEquals(VisitConfirmationView.Waiting, visitConfirmationView(appointment(asked), isClient = false))
    }

    @Test fun withoutAQuestionOrOnceTheAppointmentMovesOnNothingIsShown() {
        assertEquals(VisitConfirmationView.None, visitConfirmationView(appointment(null), isClient = true))
        assertEquals(VisitConfirmationView.None, visitConfirmationView(appointment(null), isClient = false))
        assertEquals(VisitConfirmationView.None, visitConfirmationView(appointment(asked, stage = "started"), isClient = true))
    }

    @Test fun changingTheTimeOpensTheExistingChangeFlow() {
        assertTrue(VisitAnswer.RESCHEDULE.opensChange)
        assertFalse(VisitAnswer.YES.opensChange)
        assertFalse(VisitAnswer.LATE.opensChange)
    }

    @Test fun theAnswerSendsOnlyTheAppointmentAndTheChoice() = runTest {
        var sent = ""
        val client = createSupabaseClient("https://visit.example.org", "public-key") {
            defaultLogLevel = LogLevel.NONE
            install(Postgrest)
            httpEngine = MockEngine { request ->
                assertEquals("/rest/v1/rpc/answer_visit_confirmation", request.url.encodedPath)
                sent = (request.body as TextContent).text
                respond(late, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        try {
            assertEquals(VisitAnswer.LATE, SupabaseVisitConfirmations(client).answer("a1", VisitAnswer.LATE).answer)
            assertEquals("""{"p_appointment_id":"a1","p_answer":"late"}""", sent)
        } finally { client.close() }
    }

    @Test fun aClosedQuestionIsNotConfusedWithAnAccessError() = runTest {
        for ((status, body, failure) in listOf(
            Triple(HttpStatusCode.Conflict, """{"code":"PT409","message":"visit_confirmation_unavailable"}""", VisitConfirmationFailure.UNAVAILABLE),
            Triple(HttpStatusCode.Forbidden, """{"code":"42501","message":"permission_denied"}""", VisitConfirmationFailure.ACCESS),
            Triple(HttpStatusCode.InternalServerError, """{"code":"XX000","message":"boom"}""", VisitConfirmationFailure.UNCONFIRMED),
        )) {
            val client = createSupabaseClient("https://visit.example.org", "public-key") {
                defaultLogLevel = LogLevel.NONE
                install(Postgrest)
                httpEngine = MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }
            }
            try {
                val error = runCatching { SupabaseVisitConfirmations(client).answer("a1", VisitAnswer.YES) }.exceptionOrNull()
                assertEquals(failure, (error as VisitConfirmationException).failure)
            } finally { client.close() }
        }
    }

    @Test fun theNewNoticesHaveTheirOwnTopics() {
        assertEquals(NoticeTopic.VISIT_CONFIRMATION, topicOf("visit_confirmation", null))
        assertEquals(NoticeTopic.CLIENT_CONFIRMED, topicOf("client_confirmed", null))
    }
}
