package es.teloarreglo

import es.teloarreglo.appointments.*
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/** Protección on integrated payment and the warranty claim (#91, ADR 0003), as the app reads and sends them. */
class ProtectionTest {
    private fun proposal(status: String, amount: Int, protection: Int) = """{"id":"p1","appointment_id":"appt",
        "author_id":"pro","version":1,"request_id":"k","scope":"Cambiar sifón","start_at":"2030-01-15T10:00:00+00:00",
        "end_at":"2030-01-15T11:00:00+00:00","duration_minutes":60,"amount_cents":$amount,"visit_fee_cents":null,
        "materials_included":true,"travel_included":true,"status":"$status","created_at":"2026-11-23T10:00:00+00:00",
        "protection_cents":$protection}"""
    private fun payment(mode: String, protectionPaid: Int, protectionRefunded: Int = 0) = """{"appointment_id":"appt",
        "proposal_id":"p1","request_id":"k","mode":"$mode","agreed_cents":8500,"paid_cents":${if (mode == "integrated") 8500 else 0},
        "pending_cents":0,"refunded_cents":0,"delivered_cents":${if (mode == "integrated") 8500 else 0},
        "protection_paid_cents":$protectionPaid,"protection_refunded_cents":$protectionRefunded}"""
    private val claimJson = """{"id":"w1","appointment_id":"appt","client_id":"client","professional_id":"pro","request_id":"key",
        "description":"Vuelve a gotear","status":"open","amount_cents":null,"reason":null,"resolved_by":null,"resolved_at":null,
        "created_at":"2026-11-28T10:00:00+00:00","warranty_claim_evidence":[]}"""

    private fun appointment(stage: String = "completed", proposals: String = "", payment: String = "null",
                            completedAt: String? = "2026-11-20T10:00:00+00:00", claims: String = "") =
        Json { ignoreUnknownKeys = true }.decodeFromString<Appointment>("""{"id":"appt","conversation_id":"conv",
        "client_id":"client","professional_id":"pro","request_id":"key","problem":"Fuga",
        "requested_start":"2030-01-15T10:00:00+00:00","requested_end":"2030-01-15T12:00:00+00:00","version":3,
        "stage":"$stage","created_at":"2026-11-23T10:00:00+00:00",
        "completed_at":${completedAt?.let { "\"$it\"" } ?: "null"},
        "appointment_proposals":[$proposals],"appointment_payments":$payment,"warranty_claims":[$claims]}""")

    @Test fun theClientSeesWorkPlusProtectionAndTheProfessionalOnlyItsAmount() {
        val pending = appointment("pending", proposal("pending", 8500, 425)).currentProposal!!
        assertEquals(ProtectionBreakdown.ForClient(workCents = 8500, protectionCents = 425, totalCents = 8925),
            pending.integratedBreakdown(professional = false))
        assertEquals(ProtectionBreakdown.ForProfessional(workCents = 8500), pending.integratedBreakdown(professional = true))
    }

    @Test fun aPaidAppointmentShowsTheProtectionStillHeld() {
        val paid = appointment("confirmed", proposal("accepted", 8500, 425), payment("integrated", 600, 300)).payment!!
        assertEquals(ProtectionBreakdown.ForClient(workCents = 8500, protectionCents = 300, totalCents = 8800),
            paid.breakdown(professional = false))
        assertEquals(ProtectionBreakdown.ForProfessional(workCents = 8500), paid.breakdown(professional = true))
        assertNull("direct payment carries no Protección",
            appointment("confirmed", proposal("accepted", 8500, 425), payment("direct", 0)).payment!!.breakdown(false))
    }

    @Test fun onlyTheClientOfAClosedIntegratedAppointmentCanClaimWithin30Days() {
        val now = Instant.parse("2026-11-29T10:00:00Z")
        val closed = appointment(proposals = proposal("accepted", 8500, 425), payment = payment("integrated", 425))
        assertEquals(WarrantyEligibility.Available(Instant.parse("2026-12-20T10:00:00Z")), closed.warrantyEligibility("client", now))
        assertEquals(WarrantyEligibility.NotAllowed, closed.warrantyEligibility("pro", now))
        assertEquals(WarrantyEligibility.NotAllowed,
            appointment(proposals = proposal("accepted", 8500, 425), payment = payment("direct", 0)).warrantyEligibility("client", now))
        assertEquals(WarrantyEligibility.NotAllowed, appointment("done", proposal("accepted", 8500, 425),
            payment("integrated", 425), completedAt = null).warrantyEligibility("client", now))
        assertEquals(WarrantyEligibility.Expired, closed.warrantyEligibility("client", Instant.parse("2026-12-20T10:00:01Z")))
        val claimed = appointment(proposals = proposal("accepted", 8500, 425), payment = payment("integrated", 425), claims = claimJson)
        assertEquals(WarrantyEligibility.Open(claimed.warrantyClaims.single()), claimed.warrantyEligibility("client", now))
    }

    private suspend fun <T> withClient(handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData,
                                       block: suspend (WarrantyClaims, Appointments) -> T): T {
        val client = createSupabaseClient("https://warranty.example.org", "public-key") {
            install(Postgrest)
            httpEngine = MockEngine(handler)
        }
        return try { block(SupabaseWarrantyClaims(client), SupabaseAppointments(client)) } finally { client.close() }
    }
    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    private fun error(code: String, message: String) = """{"code":"$code","message":"$message","details":null,"hint":null}"""

    @Test fun openingAClaimSendsDescriptionMessagesAndTheAcknowledgedNotice() = runTest {
        var body: JsonObject? = null
        val claim = withClient({ request ->
            assertEquals("/rest/v1/rpc/open_warranty_claim", request.url.encodedPath)
            body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            json(claimJson)
        }) { claims, _ -> claims.open("appt", "key", "Vuelve a gotear", listOf("m1", "m2")) }
        assertEquals("appt", body!!["p_appointment_id"]!!.jsonPrimitive.content)
        assertEquals("key", body!!["p_request_id"]!!.jsonPrimitive.content)
        assertEquals("Vuelve a gotear", body!!["p_description"]!!.jsonPrimitive.content)
        assertEquals(listOf("m1", "m2"), body!!["p_message_ids"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue(body!!["p_visibility_acknowledged"]!!.jsonPrimitive.boolean)
        assertEquals(WarrantyClaimStatus.OPEN, claim.status)
    }

    @Test fun theClientCanOfferTheChatPhotosAsEvidenceNewestFirst() {
        fun message(id: String, at: String, kind: String? = null) = es.teloarreglo.chat.ChatMessage(id, "conv", "client",
            "k$id", if (kind == null) "Texto" else "", at, attachmentKind = kind, attachmentPath = kind?.let { "conv/$id" })
        val chat = listOf(message("m1", "2026-11-20T10:00:00Z", "photo"), message("m2", "2026-11-21T10:00:00Z"),
            message("m3", "2026-11-22T10:00:00Z", "video"), message("m4", "2026-11-23T10:00:00Z", "photo"))
        assertEquals(listOf("m4", "m1"), warrantyEvidenceChoices(chat).map { it.id })
    }

    @Test fun claimRefusalsAreTold() = runTest {
        val cases = listOf(
            Triple(HttpStatusCode.Forbidden, error("42501", "permission_denied"), WarrantyFailure.ACCESS),
            Triple(HttpStatusCode.Conflict, error("PT409", "not_integrated"), WarrantyFailure.NOT_INTEGRATED),
            Triple(HttpStatusCode.Conflict, error("PT409", "warranty_expired"), WarrantyFailure.EXPIRED),
            Triple(HttpStatusCode.Conflict, error("PT409", "claim_open"), WarrantyFailure.ALREADY_OPEN),
            Triple(HttpStatusCode.Conflict, error("PT409", "incompatible_state"), WarrantyFailure.STALE),
            Triple(HttpStatusCode.BadRequest, error("22023", "invalid_claim"), WarrantyFailure.INVALID),
            Triple(HttpStatusCode.BadRequest, error("22023", "retry_conflict"), WarrantyFailure.RETRY_CONFLICT),
        )
        for ((status, body, expected) in cases) {
            val failure = try {
                withClient({ json(body, status) }) { claims, _ -> claims.open("appt", "key", "x", emptyList()) }; null
            } catch (e: WarrantyException) { e.failure }
            assertEquals(body, expected, failure)
        }
    }

    @Test fun theAppointmentListBringsItsWarrantyClaims() = runTest {
        var select = ""
        val listed = withClient({ request ->
            if (request.url.encodedPath == "/rest/v1/rpc/appointment_places") json("[]") else {
                select = request.url.parameters["select"].orEmpty()
                json("""[{"id":"appt","conversation_id":"conv","client_id":"client","professional_id":"pro","request_id":"key",
                    "problem":"Fuga","requested_start":"2030-01-15T10:00:00+00:00","requested_end":"2030-01-15T12:00:00+00:00",
                    "version":3,"stage":"completed","created_at":"2026-11-23T10:00:00+00:00",
                    "warranty_claims":[$claimJson]}]""")
            }
        }) { _, appointments -> appointments.list("conv") }
        assertTrue(select, "warranty_claims(*,warranty_claim_evidence(*))" in select)
        assertEquals("Vuelve a gotear", listed.single().warrantyClaims.single().description)
    }
}
