package es.teloarreglo

import es.teloarreglo.avelino.AvelinoException
import es.teloarreglo.avelino.AvelinoFailure
import es.teloarreglo.avelino.AvelinoInput
import es.teloarreglo.avelino.AvelinoPhase
import es.teloarreglo.avelino.AvelinoSlot
import es.teloarreglo.avelino.HttpAvelino
import es.teloarreglo.avelino.parseConsultation
import es.teloarreglo.avelino.parseQuota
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

class AvelinoTest {
    private fun avelino(status: HttpStatusCode, body: String, token: String? = "session-token",
                        check: (String, String, String?) -> Unit = { _, _, _ -> }) =
        HttpAvelino("https://avelino.example.org/", "public-key", HttpClient(MockEngine { request ->
            check(request.url.encodedPath, (request.body as? TextContent)?.text ?: "", request.headers[HttpHeaders.Authorization])
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }), token = { token })

    private val recommending = """{"consultation_id":"k1","seq":2,"simulated":true,"remaining":18,"messages_remaining":18,
        "photos_remaining":2,"view":{"message":"Te propongo estos","safety":"No uses ese enchufe","phase":"recomendando",
        "problem_type":"electrical.sparks","relaxed_min_rating":true,"request":null,"trade":"electrical",
        "recommended":[{"ref":"p1","profile_id":"pro-1","name":"Electricidad Nalón","rating":4.8,"review_count":31,
        "experience":3,"distance_band_m":3000,"in_zone":false,"response_band":"under_1h"},
        {"ref":"p2","profile_id":"pro-2","name":"Luz Siero","rating":null,"review_count":0,"experience":0,
        "distance_band_m":500,"in_zone":true,"response_band":null}]}}"""

    @Test fun aMessageWithPhotosIsSentWithTheClientSessionAndTheReplyIsReadWithItsRecommended() = runTest {
        var sent = ""
        val reply = avelino(HttpStatusCode.OK, recommending) { path, body, auth ->
            assertEquals("/functions/v1/avelino", path)
            assertEquals("Bearer session-token", auth)
            sent = body
        }.send("k1", AvelinoInput.Message("Hace chispas", listOf("u1/k1/f1.jpg")))
        assertEquals("""{"consultation_id":"k1","input":{"type":"mensaje","text":"Hace chispas","photos":["u1/k1/f1.jpg"]}}""", sent)
        assertEquals("k1", reply.consultationId)
        assertTrue(reply.simulated)
        assertEquals(18, reply.remaining)
        assertEquals(2, reply.photosRemaining)
        assertEquals(AvelinoPhase.RECOMENDANDO, reply.view.phase)
        assertEquals("No uses ese enchufe", reply.view.safety)
        assertEquals("electrical", reply.view.trade)
        assertTrue(reply.view.relaxedMinRating)
        val (first, second) = reply.view.recommended!!
        assertEquals("p1", first.ref)
        assertEquals("pro-1", first.profileId)
        assertEquals(4.8, first.rating!!, 0.0)
        assertEquals(31, first.reviewCount)
        assertEquals(3, first.experience)
        assertEquals(3000, first.distanceBandM)
        assertFalse(first.inZone)
        assertEquals("under_1h", first.responseBand)
        assertNull(second.rating)
        assertNull(second.responseBand)
    }

    @Test fun theButtonActionsAreSentWithTheirOwnShape() = runTest {
        val bodies = mutableListOf<String>()
        val client = avelino(HttpStatusCode.OK, recommending) { _, body, _ -> bodies += body }
        client.send(null, AvelinoInput.Choose(listOf("p1", "p2")))
        client.send("k1", AvelinoInput.SetDate("2026-12-02", AvelinoSlot.TARDE))
        client.send("k1", AvelinoInput.Reject())
        client.send("k1", AvelinoInput.Reject("Muy lejos"))
        assertEquals(listOf(
            """{"input":{"type":"elegir","refs":["p1","p2"]}}""",
            """{"consultation_id":"k1","input":{"type":"fijar_cita","fecha":"2026-12-02","franja":"tarde"}}""",
            """{"consultation_id":"k1","input":{"type":"rechazar"}}""",
            """{"consultation_id":"k1","input":{"type":"rechazar","text":"Muy lejos"}}""",
        ), bodies)
    }

    private suspend fun failureOf(status: HttpStatusCode, body: String) =
        runCatching { avelino(status, body).send("k1", AvelinoInput.Message("Hola")) }.exceptionOrNull() as AvelinoException

    @Test fun theDailyLimitSaysWhenTheClientCanWriteAgainAndWhatIsLeftInTheConsulta() = runTest {
        val error = failureOf(HttpStatusCode.TooManyRequests, """{"error":"avelino_daily_limit","consultation_id":"k1",
            "remaining":0,"messages_remaining":12,"photos_remaining":1,"resets_at":"2026-11-29T23:00:00Z",
            "view":{"message":"Has usado los 20 mensajes de hoy","phase":"aclarando"}}""")
        assertEquals(AvelinoFailure.DAILY_LIMIT, error.failure)
        val limit = error.limit!!
        assertEquals(0, limit.remaining)
        assertEquals(12, limit.messagesRemaining)
        assertEquals(1, limit.photosRemaining)
        assertEquals(Instant.parse("2026-11-29T23:00:00Z"), limit.resetsAt)
    }

    @Test fun aFullConsultaIsToldApartFromTheDailyLimit() = runTest {
        val error = failureOf(HttpStatusCode.TooManyRequests, """{"error":"avelino_consultation_full","consultation_id":"k1",
            "remaining":5,"messages_remaining":0,"photos_remaining":0,"resets_at":"2026-11-29T23:00:00Z","view":null}""")
        assertEquals(AvelinoFailure.CONSULTATION_FULL, error.failure)
        assertEquals(0, error.limit!!.messagesRemaining)
    }

    @Test fun eachServerReasonBecomesWhatTheScreenCanDoAboutIt() = runTest {
        val cases = listOf(
            HttpStatusCode.Conflict to "avelino_busy" to AvelinoFailure.BUSY,
            HttpStatusCode.Conflict to "home_required" to AvelinoFailure.HOME_REQUIRED,
            HttpStatusCode.Conflict to "avelino_prompt_changed" to AvelinoFailure.CLOSED,
            HttpStatusCode.Conflict to "avelino_consultation_closed" to AvelinoFailure.CLOSED,
            HttpStatusCode.Conflict to "avelino_consultation_open" to AvelinoFailure.OTHER_OPEN,
            HttpStatusCode.BadRequest to "avelino_photo_reused" to AvelinoFailure.PHOTO_REJECTED,
            HttpStatusCode.BadRequest to "invalid_photo" to AvelinoFailure.PHOTO_REJECTED,
            HttpStatusCode.Conflict to "avelino_consultation_required" to AvelinoFailure.CLOSED,
            HttpStatusCode.BadRequest to "avelino_photo_limit" to AvelinoFailure.PHOTO_LIMIT,
            HttpStatusCode.BadRequest to "action_not_allowed" to AvelinoFailure.REJECTED,
            HttpStatusCode.BadRequest to "invalid_message" to AvelinoFailure.REJECTED,
            HttpStatusCode.Unauthorized to "unauthorized" to AvelinoFailure.ACCESS,
            HttpStatusCode.Forbidden to "permission_denied" to AvelinoFailure.ACCESS,
            HttpStatusCode.ServiceUnavailable to "service_unavailable" to AvelinoFailure.SERVICE,
            HttpStatusCode.BadGateway to "whatever" to AvelinoFailure.SERVICE,
        )
        for ((call, failure) in cases) {
            val (status, reason) = call
            assertEquals(reason, failure, failureOf(status, """{"error":"$reason"}""").failure)
        }
        val signedOut = avelino(HttpStatusCode.OK, recommending, token = null)
        assertEquals(AvelinoFailure.ACCESS,
            (runCatching { signedOut.send(null, AvelinoInput.Message("Hola")) }.exceptionOrNull() as AvelinoException).failure)
    }

    @Test fun aLostConnectionIsNotAServerError() = runTest {
        val offline = HttpAvelino("https://a.example.org", "k", HttpClient(MockEngine { throw java.net.UnknownHostException("x") }),
            token = { "t" })
        assertEquals(AvelinoFailure.NETWORK,
            (runCatching { offline.send(null, AvelinoInput.Message("Hola")) }.exceptionOrNull() as AvelinoException).failure)
    }

    @Test fun theOpenConsultaIsReadWithItsTurnsInOrder() {
        assertNull(parseConsultation("null"))
        assertNull(parseConsultation(""))
        val consulta = parseConsultation("""{"id":"k1","created_at":"2026-11-29T10:00:00Z","messages_remaining":17,
            "photos_remaining":1,"turns":[
            {"seq":1,"client_text":"Hace chispas","photo_paths":["u1/k1/a.jpg","u1/k1/b.jpg"],"reply":"¿Desde cuándo?",
             "phase":"aclarando","recommendations":null,"request":null,"simulated":true,"created_at":"2026-11-29T10:00:05Z"},
            {"seq":2,"client_text":null,"photo_paths":null,"reply":"Te propongo estos","phase":"recomendando",
             "recommendations":[{"ref":"p1","profile_id":"pro-1","name":"Electricidad Nalón","rating":4.8,"review_count":31,
             "experience":3,"distance_band_m":3000,"in_zone":true,"response_band":null}],"request":null,"simulated":false,
             "created_at":"2026-11-29T10:01:00Z"},
            {"seq":3,"client_text":"Elijo","photo_paths":[],"reply":"¿Qué día?","phase":"fecha","recommendations":null,
             "request":{"problem":"Un enchufe hace chispas","problem_type":"electrical.sparks","date":null,"slot":null,
             "start_time":null,"end_time":null,"profile_ids":["pro-1"]},"simulated":false,"created_at":"2026-11-29T10:02:00Z"}]}""")!!
        assertEquals("k1", consulta.id)
        assertEquals(17, consulta.messagesRemaining)
        assertEquals(1, consulta.photosRemaining)
        assertEquals(listOf(1, 2, 3), consulta.turns.map { it.seq })
        val (first, second, third) = consulta.turns
        assertEquals(listOf("u1/k1/a.jpg", "u1/k1/b.jpg"), first.photoPaths)
        assertTrue(first.simulated)
        assertEquals(AvelinoPhase.ACLARANDO, first.phase)
        assertNull(second.clientText)
        assertEquals(emptyList<String>(), second.photoPaths)
        assertEquals("Electricidad Nalón", second.recommendations!!.single().name)
        assertEquals(listOf("pro-1"), third.request!!.profileIds)
        assertEquals("electrical.sparks", third.request!!.problemType)
    }

    @Test fun aStoredTurnBringsBackItsSafetyAdviceTradeProblemTypeAndRelaxedRating() {
        val consulta = parseConsultation("""{"id":"k1","messages_remaining":18,"photos_remaining":3,"turns":[
            {"seq":1,"client_text":"Saltan chispas","photo_paths":[],"reply":"Te propongo estos","phase":"recomendando",
             "recommendations":null,"request":null,"simulated":false,"safety":"Baja el interruptor general",
             "trade":null,"problem_type":"electrical.sparks","relaxed_min_rating":true},
            {"seq":2,"client_text":"Limpiar la chimenea","photo_paths":[],"reply":"No hay nadie","phase":"sin_resultados",
             "recommendations":null,"request":null,"simulated":false,"safety":null,"trade":"cleaning",
             "problem_type":null,"relaxed_min_rating":false},
            {"seq":3,"client_text":"Hola","photo_paths":[],"reply":"Dime","phase":"aclarando"}]}""")!!
        val (sparks, cleaning, older) = consulta.turns
        assertEquals("Baja el interruptor general", sparks.safety)
        assertEquals("electrical.sparks", sparks.problemType)
        assertTrue(sparks.relaxedMinRating)
        assertEquals("cleaning", cleaning.trade)
        assertNull(cleaning.safety)
        assertFalse(cleaning.relaxedMinRating)
        assertNull(older.safety)
        assertNull(older.trade)
        assertNull(older.problemType)
        assertFalse(older.relaxedMinRating)
    }

    @Test fun theQuotaSaysWhatIsLeftTodayAndWhenItResets() {
        val quota = parseQuota("""{"used":20,"limit":20,"remaining":0,"resets_at":"2026-11-29T23:00:00Z"}""")
        assertEquals(0, quota.remaining)
        assertEquals(20, quota.limit)
        assertEquals(Instant.parse("2026-11-29T23:00:00Z"), quota.resetsAtInstant)
    }

    @Test fun aPhotoGoesToTheConsultaFolderOfTheClientAsJpeg() = runTest {
        val uploads = mutableListOf<Triple<String, Int, String>>()
        val store = object : es.teloarreglo.avelino.AvelinoStore {
            override suspend fun userId() = "U-1"
            override suspend fun rpc(name: String) = error("not used")
            override suspend fun upload(path: String, bytes: ByteArray, contentType: String) { uploads += Triple(path, bytes.size, contentType) }
            override suspend fun signedUrl(path: String) = error("not used")
        }
        val client = HttpAvelino("https://a.example.org", "k", HttpClient(MockEngine { error("never") }), token = { "t" },
            store = store)
        assertEquals("u-1/k-1/f-9.jpg", client.uploadPhoto("K-1", "F-9", ByteArray(3)))
        assertEquals(listOf(Triple("u-1/k-1/f-9.jpg", 3, "image/jpeg")), uploads)
    }

    @Test fun everyTextOfAvelinoIsInTheFourLanguages() {
        fun names(folder: String) = Regex("""<(?:string|plurals) name="(avelino_[a-z_]+)"""")
            .findAll(java.io.File("src/main/res/$folder/avelino.xml").readText()).map { it.groupValues[1] }.toSet()
        val spanish = names("values")
        assertTrue(spanish.size > 30)
        for (folder in listOf("values-de", "values-en", "values-fr")) assertEquals(folder, spanish, names(folder))
    }
}
