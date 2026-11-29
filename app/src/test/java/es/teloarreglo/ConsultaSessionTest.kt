package es.teloarreglo

import es.teloarreglo.avelino.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ConsultaSessionTest {
    private class FakeAvelino : Avelino {
        var open: AvelinoConsultation? = null
        var quota = AvelinoQuota(0, 20, 20, "2026-11-29T23:00:00Z")
        val calls = mutableListOf<String>()
        val replies = ArrayDeque<suspend (String?, AvelinoInput) -> AvelinoReply>()
        var uploadFails = 0
        var closeFails = false
        val photoIds = mutableListOf<String>()
        override suspend fun send(consultationId: String?, input: AvelinoInput): AvelinoReply {
            calls += "send $consultationId $input"
            return replies.removeFirst()(consultationId, input)
        }
        override suspend fun consultation(): AvelinoConsultation? { calls += "consultation"; return open }
        override suspend fun quota(): AvelinoQuota = quota
        override suspend fun close() {
            calls += "close"
            if (closeFails) { closeFails = false; throw AvelinoException(AvelinoFailure.NETWORK) }
            open = null
        }
        override suspend fun photoUrl(path: String) = "https://signed/$path"
        override suspend fun uploadPhoto(consultationId: String, photoId: String, jpeg: ByteArray): String {
            photoIds += photoId
            if (uploadFails > 0) { uploadFails--; throw AvelinoException(AvelinoFailure.NETWORK) }
            val path = "u1/$consultationId/${jpeg.first()}.jpg"
            calls += "upload $path"
            return path
        }
    }

    private fun reply(id: String = "k1", seq: Int = 1, message: String = "¿Desde cuándo?", phase: AvelinoPhase = AvelinoPhase.ACLARANDO,
                      remaining: Int = 19, messages: Int = 19, photos: Int = 3, safety: String? = null, trade: String? = null,
                      simulated: Boolean = true, recommended: List<AvelinoRecommended>? = null, request: AvelinoRequest? = null) =
        AvelinoReply(id, seq, simulated, remaining, messages, photos,
            AvelinoView(message, safety, phase, trade = trade, recommended = recommended, request = request))

    private fun TestScope.session(avelino: FakeAvelino) =
        ConsultaSession(avelino, this, newId = { "new-1" }).also { it.load(); advanceUntilIdle() }

    @Test fun enteringLoadsTheOpenConsultaWithItsTurnsAndWhatIsLeft() = runTest {
        val avelino = FakeAvelino().apply {
            open = AvelinoConsultation("k1", null, 17, 1, listOf(
                AvelinoTurn(1, "Hace chispas", listOf("u1/k1/a.jpg"), "¿Desde cuándo?", AvelinoPhase.ACLARANDO, simulated = true),
                AvelinoTurn(2, "Desde ayer", emptyList(), "Te propongo estos", AvelinoPhase.RECOMENDANDO)))
            quota = AvelinoQuota(3, 20, 17, "2026-11-29T23:00:00Z")
        }
        val state = session(avelino).state.value
        assertFalse(state.loading)
        assertEquals("k1", state.consultationId)
        assertEquals(listOf("Hace chispas", "Desde ayer"), state.turns.map { it.clientText })
        assertTrue(state.turns.first().simulated)
        assertEquals(17, state.remainingToday)
        assertEquals(2, state.photosUsed)
        assertTrue(state.canAttach)
    }

    @Test fun withoutAnOpenConsultaOnlyTheGreetingIsShownAndEverythingIsLeft() = runTest {
        val state = session(FakeAvelino()).state.value
        assertNull(state.consultationId)
        assertTrue(state.turns.isEmpty())
        assertEquals(0, state.photosUsed)
        assertFalse(state.canSend)
    }

    @Test fun aMessageWithPhotosUploadsThemFirstThenWaitsForAvelinoWithTheComposerDisabled() = runTest {
        val avelino = FakeAvelino()
        val answer = CompletableDeferred<AvelinoReply>()
        avelino.replies += { _, _ -> answer.await() }
        val session = session(avelino)
        session.edit("Hace chispas")
        session.attach { byteArrayOf(7) }
        session.attach { byteArrayOf(8) }
        advanceUntilIdle()
        assertEquals(2, session.state.value.photosUsed)
        session.send()
        advanceUntilIdle()
        with(session.state.value) {
            assertTrue(waiting)
            assertFalse(canSend)
            assertFalse(canAttach)
            assertEquals("Hace chispas", sending!!.text)
            assertEquals("", draft)
        }
        assertEquals(listOf("consultation", "upload u1/new-1/7.jpg", "upload u1/new-1/8.jpg",
            "send new-1 Message(text=Hace chispas, photos=[u1/new-1/7.jpg, u1/new-1/8.jpg])"), avelino.calls)
        answer.complete(reply(id = "new-1", photos = 1, safety = "No uses ese enchufe"))
        advanceUntilIdle()
        with(session.state.value) {
            assertFalse(waiting)
            assertNull(sending)
            assertTrue(photos.isEmpty())
            assertEquals("new-1", consultationId)
            assertEquals(19, remainingToday)
            assertEquals(2, photosUsed)
            val turn = turns.single()
            assertEquals("Hace chispas", turn.clientText)
            assertEquals(listOf("u1/new-1/7.jpg", "u1/new-1/8.jpg"), turn.photoPaths)
            assertEquals("No uses ese enchufe", turn.safety)
            assertTrue(turn.simulated)
        }
    }

    @Test fun noMoreThanTheConsultaPhotosCanBeAttached() = runTest {
        val avelino = FakeAvelino().apply { open = AvelinoConsultation("k1", null, 10, 1, emptyList()) }
        val session = session(avelino)
        session.attach { byteArrayOf(1) }
        advanceUntilIdle()
        assertFalse(session.state.value.canAttach)
        session.attach { byteArrayOf(2) }
        advanceUntilIdle()
        assertEquals(1, session.state.value.photos.size)
        assertEquals(3, session.state.value.photosUsed)
        session.remove(session.state.value.photos.single().id)
        assertTrue(session.state.value.canAttach)
        assertTrue(session.state.value.photos.isEmpty())
    }

    @Test fun anUnreadablePhotoIsExplainedAndNotAttached() = runTest {
        val session = session(FakeAvelino())
        session.attach { throw IllegalStateException("not an image") }
        advanceUntilIdle()
        assertEquals(ConsultaNotice.PhotoUnsupported, session.state.value.notice)
        assertTrue(session.state.value.photos.isEmpty())
    }

    @Test fun withoutConnectionTheMessageStaysAndTheRetryReusesTheUploadedPhotos() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ -> throw AvelinoException(AvelinoFailure.NETWORK) }
        avelino.replies += { id, _ -> reply(id = id!!, photos = 2) }
        val session = session(avelino)
        session.edit("Gotea el grifo")
        session.attach { byteArrayOf(5) }
        advanceUntilIdle()
        session.send()
        advanceUntilIdle()
        with(session.state.value) {
            assertEquals(ConsultaNotice.SendFailed(offline = true), notice)
            assertEquals("Gotea el grifo", draft)
            assertEquals(1, photos.size)
            assertTrue(canSend)
            assertTrue(turns.isEmpty())
        }
        session.send()
        advanceUntilIdle()
        assertEquals(1, avelino.calls.count { it.startsWith("upload") })
        assertEquals(2, avelino.calls.count { it.startsWith("send new-1 ") })
        assertEquals("new-1", session.state.value.consultationId)
        assertNull(session.state.value.notice)
    }

    @Test fun aTextOnlyFirstMessageLetsTheServerOpenTheConsulta() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ -> reply(id = "k9") }
        val session = session(avelino)
        session.edit("  Hola  ")
        session.send()
        advanceUntilIdle()
        assertEquals("send null Message(text=Hola, photos=[])", avelino.calls.last())
        assertEquals("k9", session.state.value.consultationId)
    }

    @Test fun theDailyLimitSaysWhenToWriteAgainKeepsTheMessageAndLeavesTheButtonsWorking() = runTest {
        val avelino = FakeAvelino().apply { open = AvelinoConsultation("k1", null, 12, 3, emptyList()) }
        avelino.replies += { _, _ -> throw AvelinoException(AvelinoFailure.DAILY_LIMIT,
            limit = AvelinoLimit("k1", 0, 12, 3, Instant.parse("2026-11-29T23:00:00Z"))) }
        avelino.replies += { _, _ -> reply(seq = 2, message = "¿Qué día?", phase = AvelinoPhase.FECHA, remaining = 0) }
        val session = session(avelino)
        session.edit("Otra cosa")
        session.send()
        advanceUntilIdle()
        with(session.state.value) {
            assertTrue(dailyLimitReached)
            assertEquals(Instant.parse("2026-11-29T23:00:00Z"), resetsAt)
            assertEquals("Otra cosa", draft)
            assertFalse(canSend)
            assertFalse(canAttach)
            assertTrue(offersSearch)
            assertNull(notice)
        }
        session.act(AvelinoInput.Choose(listOf("p1")))
        advanceUntilIdle()
        assertEquals(AvelinoPhase.FECHA, session.state.value.turns.last().phase)
    }

    @Test fun aQuotaAlreadyUsedUpIsKnownOnEntering() = runTest {
        val avelino = FakeAvelino().apply { quota = AvelinoQuota(20, 20, 0, "2026-11-29T23:00:00Z") }
        val state = session(avelino).state.value
        assertTrue(state.dailyLimitReached)
        assertEquals(Instant.parse("2026-11-29T23:00:00Z"), state.resetsAt)
    }

    @Test fun aFullConsultaOnlyLetsTheClientStartANewOne() = runTest {
        val avelino = FakeAvelino().apply { open = AvelinoConsultation("k1", null, 0, 3,
            listOf(AvelinoTurn(1, "Hola", emptyList(), "Dime", AvelinoPhase.ACLARANDO))) }
        val session = session(avelino)
        assertTrue(session.state.value.full)
        session.edit("Una más")
        assertFalse(session.state.value.canSend)
        session.startNew()
        advanceUntilIdle()
        with(session.state.value) {
            assertTrue("close" in avelino.calls)
            assertFalse(full)
            assertNull(consultationId)
            assertTrue(turns.isEmpty())
            assertEquals(0, photosUsed)
            assertTrue(canSend)
        }
    }

    @Test fun whenTheServerSaysTheConsultaIsFullTheScreenSaysSoToo() = runTest {
        val avelino = FakeAvelino().apply { open = AvelinoConsultation("k1", null, 1, 3, emptyList()) }
        avelino.replies += { _, _ -> throw AvelinoException(AvelinoFailure.CONSULTATION_FULL,
            limit = AvelinoLimit("k1", 7, 0, 3, null)) }
        val session = session(avelino)
        session.edit("Hola")
        session.send()
        advanceUntilIdle()
        assertTrue(session.state.value.full)
        assertEquals(7, session.state.value.remainingToday)
    }

    @Test fun whileAnotherTurnIsInProgressTheConsultaIsReloadedAndTheMessageKept() = runTest {
        val avelino = FakeAvelino().apply { open = AvelinoConsultation("k1", null, 19, 3, emptyList()) }
        avelino.replies += { _, _ ->
            avelino.open = AvelinoConsultation("k1", null, 18, 3, listOf(AvelinoTurn(1, "Desde otro móvil", emptyList(), "Vale", AvelinoPhase.ACLARANDO)))
            throw AvelinoException(AvelinoFailure.BUSY)
        }
        val session = session(avelino)
        session.edit("Solo con el horno")
        session.send()
        advanceUntilIdle()
        with(session.state.value) {
            assertEquals(ConsultaNotice.Busy, notice)
            assertEquals("Solo con el horno", draft)
            assertEquals(listOf("Desde otro móvil"), turns.map { it.clientText })
        }
    }

    @Test fun aReferredConsultaOffersTheSearchWithItsTrade() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ -> reply(phase = AvelinoPhase.DERIVADA, trade = "carpentry",
            message = "En la Búsqueda puedes ver a todos") }
        val session = session(avelino)
        session.edit("Cambiar la decoración")
        session.send()
        advanceUntilIdle()
        assertTrue(session.state.value.offersSearch)
        assertEquals("carpentry", session.state.value.searchTrade)
    }

    @Test fun theRecommendedAndTheProposedRequestOfATurnAreKeptForTheCards() = runTest {
        val pro = AvelinoRecommended("p1", "pro-1", "Fontanería Nalón", 4.8, 31, 3, 3000, true, null)
        val avelino = FakeAvelino().apply { open = AvelinoConsultation("k1", null, 18, 3, listOf(
            AvelinoTurn(1, "Gotea", emptyList(), "Te propongo", AvelinoPhase.RECOMENDANDO, recommendations = listOf(pro)),
            AvelinoTurn(2, null, emptyList(), "¿Qué día?", AvelinoPhase.FECHA,
                request = AvelinoRequest("Gotea el grifo", "plumbing.leak", profileIds = listOf("pro-1"))))) }
        val state = session(avelino).state.value
        assertEquals(listOf(pro), state.turns.first().recommended)
        assertEquals(listOf("pro-1"), state.turns.last().request!!.profileIds)
        assertEquals("plumbing", state.searchTrade)
    }

    @Test fun reenteringAConsultaShowsEachTurnsSafetyAdviceTradeAndExperienceLineAsLive() = runTest {
        val avelino = FakeAvelino().apply { open = AvelinoConsultation("k1", null, 18, 3, listOf(
            AvelinoTurn(1, "Saltan chispas", emptyList(), "Te propongo", AvelinoPhase.RECOMENDANDO,
                safety = "Baja el interruptor general", problemType = "electrical.sparks", relaxedMinRating = true),
            AvelinoTurn(2, "Limpiar la chimenea", emptyList(), "No hay nadie", AvelinoPhase.SIN_RESULTADOS,
                trade = "cleaning"))) }
        val state = session(avelino).state.value
        val (sparks, cleaning) = state.turns
        assertEquals("Baja el interruptor general", sparks.safety)
        assertEquals("electrical.sparks", sparks.problemType)
        assertTrue(sparks.relaxedMinRating)
        assertEquals("cleaning", cleaning.trade)
        assertTrue(state.offersSearch)
        assertEquals("cleaning", state.searchTrade)
    }

    @Test fun aPhotoKeepsItsNameOnEveryAttemptSoItIsNeverStoredTwice() = runTest {
        val avelino = FakeAvelino().apply { uploadFails = 1 }
        avelino.replies += { id, _ -> reply(id = id!!) }
        val session = session(avelino)
        session.attach { byteArrayOf(4) }
        advanceUntilIdle()
        session.send()
        advanceUntilIdle()
        assertEquals(ConsultaNotice.SendFailed(offline = true), session.state.value.notice)
        session.retry()
        advanceUntilIdle()
        assertEquals(2, avelino.photoIds.size)
        assertEquals(1, avelino.photoIds.toSet().size)
        assertEquals(1, session.state.value.turns.size)
    }

    @Test fun retryingAfterAFailedNewConsultaClosesAgainInsteadOfSendingTheMessage() = runTest {
        val avelino = FakeAvelino().apply { closeFails = true
            open = AvelinoConsultation("k1", null, 10, 3, listOf(AvelinoTurn(1, "Hola", emptyList(), "Dime", AvelinoPhase.ACLARANDO))) }
        val session = session(avelino)
        session.edit("Borrador")
        session.attach { byteArrayOf(3) }
        advanceUntilIdle()
        session.startNew()
        advanceUntilIdle()
        assertEquals(ConsultaNotice.SendFailed(offline = true), session.state.value.notice)
        session.retry()
        advanceUntilIdle()
        assertEquals(2, avelino.calls.count { it == "close" })
        assertTrue(avelino.calls.none { it.startsWith("send") })
        with(session.state.value) {
            assertTrue(turns.isEmpty())
            assertEquals("Borrador", draft)
            assertEquals(1, photos.size)
        }
    }

    @Test fun aRejectedPhotoIsUploadedAgainUnderANewName() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ -> throw AvelinoException(AvelinoFailure.PHOTO_REJECTED) }
        avelino.replies += { id, _ -> reply(id = id!!) }
        val session = session(avelino)
        session.attach { byteArrayOf(6) }
        advanceUntilIdle()
        session.send()
        advanceUntilIdle()
        assertEquals(ConsultaNotice.Rejected, session.state.value.notice)
        session.send()
        advanceUntilIdle()
        assertEquals(2, avelino.photoIds.toSet().size)
    }

    @Test fun anotherOpenConsultaIsLoadedAndSaidSo() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ ->
            avelino.open = AvelinoConsultation("k7", null, 19, 3, emptyList())
            throw AvelinoException(AvelinoFailure.OTHER_OPEN)
        }
        val session = session(avelino)
        session.attach { byteArrayOf(2) }
        advanceUntilIdle()
        session.send()
        advanceUntilIdle()
        assertEquals(ConsultaNotice.OtherOpen, session.state.value.notice)
        assertEquals("k7", session.state.value.consultationId)
        assertNull(session.state.value.photos.single().path)
    }

    private val cards = listOf(AvelinoRecommended("p1", "prof-ana", "Ana"), AvelinoRecommended("p2", "prof-luis", "Luis"),
        AvelinoRecommended("p3", "prof-eva", "Eva"))

    @Test fun theLatestRecommendedAreMarkedAndChosenInTheirOrderWithTheClientsBubble() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ -> reply(phase = AvelinoPhase.RECOMENDANDO, recommended = cards) }
        avelino.replies += { _, _ -> reply(seq = 2, phase = AvelinoPhase.FECHA,
            request = AvelinoRequest("Gotea", "plumbing.leak", profileIds = listOf("prof-ana", "prof-eva"))) }
        val session = session(avelino)
        session.edit("Gotea el grifo"); session.send(); advanceUntilIdle()
        assertEquals(cards, session.state.value.choosing)
        session.toggle("p3"); session.toggle("p1"); session.toggle("p2"); session.toggle("p2"); session.toggle("nope")
        assertEquals(setOf("p1", "p3"), session.state.value.marked)
        session.chooseMarked("Elijo a Ana y Eva")
        advanceUntilIdle()
        assertTrue(avelino.calls.last().endsWith("Choose(refs=[p1, p3])"))
        val state = session.state.value
        assertEquals("Elijo a Ana y Eva", state.turns.last().clientText)
        // The cards leave the thread once chosen.
        assertNull(state.choosing)
        assertEquals(emptySet<String>(), state.marked)
        assertEquals(listOf("Ana", "Eva"), state.chosen.map { it.name })
        assertEquals(listOf("prof-ana", "prof-eva"), state.dating?.profileIds)
    }

    @Test fun choosingNoneSendsNothing() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ -> reply(phase = AvelinoPhase.RECOMENDANDO, recommended = cards) }
        val session = session(avelino)
        session.edit("Gotea"); session.send(); advanceUntilIdle()
        val calls = avelino.calls.size
        session.chooseMarked("Elijo a")
        advanceUntilIdle()
        assertEquals(calls, avelino.calls.size)
    }

    @Test fun fixingTheDateOpensTheReviewOfThePreparedRequest() = runTest {
        val prepared = AvelinoRequest("Gotea", "plumbing.leak", "2026-12-01", AvelinoSlot.MANANA, "09:00", "14:00", listOf("prof-ana"))
        val avelino = FakeAvelino().apply {
            open = AvelinoConsultation("k1", null, 17, 2, listOf(
                AvelinoTurn(1, "Gotea", listOf("u1/k1/a.jpg"), "Te propongo", AvelinoPhase.RECOMENDANDO, recommendations = cards),
                AvelinoTurn(2, "Elijo a Ana", emptyList(), "¿Cuándo?", AvelinoPhase.FECHA,
                    request = AvelinoRequest("Gotea", "plumbing.leak", profileIds = listOf("prof-ana")))))
        }
        avelino.replies += { _, _ -> reply(seq = 3, phase = AvelinoPhase.PREPARADA, request = prepared) }
        val session = session(avelino)
        assertNull(session.state.value.prepared)
        session.act(AvelinoInput.SetDate("2026-12-01", AvelinoSlot.MANANA), clientText = "1 dic. · Mañana (9–14)")
        advanceUntilIdle()
        val state = session.state.value
        assertEquals(prepared, state.prepared)
        assertTrue(state.reviewing)
        assertNull(state.dating)
        assertEquals(listOf("u1/k1/a.jpg"), state.consultaPhotos)
        assertEquals(listOf("Ana"), state.chosen.map { it.name })
        session.closeReview()
        assertFalse(session.state.value.reviewing)
    }

    @Test fun thePhotosSentToAvelinoStayOnTheDeviceForTheRequests() = runTest {
        val avelino = FakeAvelino()
        avelino.replies += { _, _ -> reply() }
        val session = session(avelino)
        session.attach { byteArrayOf(7) }
        advanceUntilIdle()
        session.send(); advanceUntilIdle()
        assertArrayEquals(byteArrayOf(7), session.cachedPhoto("u1/new-1/7.jpg"))
        assertNull(session.cachedPhoto("u1/other.jpg"))
    }
}
