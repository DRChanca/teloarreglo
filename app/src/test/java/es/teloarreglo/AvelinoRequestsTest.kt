package es.teloarreglo

import es.teloarreglo.appointments.AppointmentException
import es.teloarreglo.appointments.AppointmentFailure
import es.teloarreglo.appointments.AppointmentRequest
import es.teloarreglo.avelino.*
import es.teloarreglo.chat.Conversation
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.Instant

class AvelinoRequestsTest {
    private class FakeChannels : RequestChannels {
        val calls = mutableListOf<String>()
        val requests = mutableMapOf<String, AppointmentRequest>()
        /** Profile ids whose next request fails, with what. */
        val failRequest = mutableMapOf<String, Exception>()
        val failPhoto = mutableMapOf<String, Exception>()
        val existing = mutableMapOf<String, List<String>>()
        private fun conv(profileId: String) = Conversation("c-$profileId", profileId, "client", "pro-$profileId", "Name $profileId")
        override suspend fun open(profileId: String): Conversation { calls += "open $profileId"; return conv(profileId) }
        override suspend fun request(conversationId: String, requestId: String, request: AppointmentRequest) {
            val profile = conversationId.removePrefix("c-")
            failRequest.remove(profile)?.let { calls += "request-failed $conversationId"; throw it }
            calls += "request $conversationId $requestId"
            requests[requestId] = request
        }
        override suspend fun sendPhoto(conversationId: String, requestId: String, mime: String, bytes: ByteArray) {
            val profile = conversationId.removePrefix("c-")
            failPhoto.remove(profile)?.let { calls += "photo-failed $conversationId"; throw it }
            calls += "photo $conversationId $requestId $mime ${bytes.decodeToString()}"
        }
        override suspend fun photo(path: String): ByteArray = "bytes:$path".encodeToByteArray()
        override suspend fun conversations(): List<Conversation> = existing.keys.map(::conv)
        override suspend fun requestIds(conversationId: String): List<String> = existing[conversationId.removePrefix("c-")].orEmpty()
    }

    private val draft = RequestDraft(problem = "Me gotea el grifo", problemType = "plumbing.leak",
        start = Instant.parse("2026-12-01T08:00:00Z"), end = Instant.parse("2026-12-01T13:00:00Z"),
        address = "Calle Mayor 1", latitude = 43.3, longitude = -5.7, photoPaths = listOf("u/k/a.jpg", "u/k/b.png"))
    private val ana = Recipient("p-ana", "Ana")
    private val luis = Recipient("p-luis", "Luis")

    @Test fun eachChosenGetsTheConversationThenTheRequestWithItsTypeThenThePhotos() = runTest {
        val channels = FakeChannels()
        val requests = AvelinoRequests(channels, this)
        requests.send("k", draft, listOf(ana, luis))
        advanceUntilIdle()
        val anaKey = requestKey("k", "p-ana")
        assertEquals(listOf("open p-ana", "request c-p-ana $anaKey",
            "photo c-p-ana ${photoKey(anaKey, "u/k/a.jpg")} image/jpeg bytes:u/k/a.jpg",
            "photo c-p-ana ${photoKey(anaKey, "u/k/b.png")} image/png bytes:u/k/b.png"),
            channels.calls.filter { "p-ana" in it })
        assertEquals("plumbing.leak", channels.requests.getValue(anaKey).problemType)
        assertEquals("Me gotea el grifo", channels.requests.getValue(anaKey).problem)
        assertEquals(4, channels.calls.count { "p-luis" in it })
        val state = requests.state.value
        assertEquals(listOf(RequestStatus.Sent("c-p-ana", 2), RequestStatus.Sent("c-p-luis", 2)), state.items.map { it.status })
        assertEquals(setOf("p-ana", "p-luis"), state.sent)
    }

    @Test fun theKeysAreTheSameForTheSameConsultaAndProfessionalAndDifferOtherwise() {
        assertEquals(requestKey("k", "p-ana"), requestKey("k", "p-ana"))
        assertNotEquals(requestKey("k", "p-ana"), requestKey("k", "p-luis"))
        assertNotEquals(requestKey("k", "p-ana"), requestKey("k2", "p-ana"))
        assertNotEquals(photoKey(requestKey("k", "p-ana"), "a"), photoKey(requestKey("k", "p-ana"), "b"))
        // UUID version 5, so the server takes them as request ids.
        assertEquals(5, java.util.UUID.fromString(requestKey("k", "p-ana")).version())
    }

    @Test fun aRejectedRequestSendsNoPhotosAndDoesNotStopTheOthers() = runTest {
        val channels = FakeChannels()
        channels.failRequest["p-ana"] = AppointmentException(AppointmentFailure.OUTSIDE_AREA, RuntimeException())
        val requests = AvelinoRequests(channels, this)
        requests.send("k", draft, listOf(ana, luis))
        advanceUntilIdle()
        assertTrue(channels.calls.none { it.startsWith("photo c-p-ana") })
        assertEquals(RequestStatus.Failed(requestSent = false, failure = AppointmentFailure.OUTSIDE_AREA, offline = false),
            requests.state.value.items[0].status)
        assertEquals(RequestStatus.Sent("c-p-luis", 2), requests.state.value.items[1].status)
        assertEquals(setOf("p-luis"), requests.state.value.sent)
    }

    @Test fun retryingAfterALostConnectionRepeatsOnlyWhatWasMissingWithTheSameKeys() = runTest {
        val channels = FakeChannels()
        channels.failPhoto["p-ana"] = IOException("offline")
        val requests = AvelinoRequests(channels, this)
        requests.send("k", draft, listOf(ana))
        advanceUntilIdle()
        assertEquals(RequestStatus.Failed(requestSent = true, failure = null, offline = true), requests.state.value.items[0].status)
        channels.calls.clear()
        requests.retry("p-ana")
        advanceUntilIdle()
        val key = requestKey("k", "p-ana")
        // The request already went through: only the two photos, under their own keys.
        assertEquals(listOf("photo c-p-ana ${photoKey(key, "u/k/a.jpg")} image/jpeg bytes:u/k/a.jpg",
            "photo c-p-ana ${photoKey(key, "u/k/b.png")} image/png bytes:u/k/b.png"), channels.calls)
        assertEquals(RequestStatus.Sent("c-p-ana", 2), requests.state.value.items[0].status)
    }

    @Test fun retryingAnUncertainRequestReusesItsKey() = runTest {
        val channels = FakeChannels()
        channels.failRequest["p-ana"] = IOException("offline")
        val requests = AvelinoRequests(channels, this)
        requests.send("k", draft, listOf(ana))
        advanceUntilIdle()
        requests.retry("p-ana")
        advanceUntilIdle()
        assertEquals(listOf(requestKey("k", "p-ana")), channels.requests.keys.toList())
        assertEquals(RequestStatus.Sent("c-p-ana", 2), requests.state.value.items[0].status)
    }

    @Test fun onlyTheMarkedPhotosAreSent() = runTest {
        val channels = FakeChannels()
        val requests = AvelinoRequests(channels, this)
        requests.send("k", draft.copy(photoPaths = emptyList()), listOf(ana))
        advanceUntilIdle()
        assertEquals(listOf("open p-ana", "request c-p-ana ${requestKey("k", "p-ana")}"), channels.calls)
        assertEquals(RequestStatus.Sent("c-p-ana", 0), requests.state.value.items[0].status)
    }

    @Test fun requestsSentEarlierInTheConsultaAreFoundByTheirKey() = runTest {
        val channels = FakeChannels()
        channels.existing["p-ana"] = listOf("other", requestKey("k", "p-ana"))
        channels.existing["p-luis"] = listOf(requestKey("another-consulta", "p-luis"))
        val requests = AvelinoRequests(channels, this)
        requests.recall("k", listOf("p-ana", "p-luis", "p-eva"))
        advanceUntilIdle()
        assertEquals(setOf("p-ana"), requests.state.value.sent)
        // A new Consulta forgets the previous one.
        requests.recall("k2", listOf("p-ana"))
        advanceUntilIdle()
        assertEquals(emptySet<String>(), requests.state.value.sent)
    }
}
