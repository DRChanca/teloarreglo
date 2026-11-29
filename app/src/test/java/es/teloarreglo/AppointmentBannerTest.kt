package es.teloarreglo

import es.teloarreglo.appointments.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** #87: the state of a folded appointment and the banner that beats when something changed since it was seen. */
class AppointmentBannerTest {
    private val now = Instant.parse("2030-01-15T10:00:00Z")

    private fun proposal(version: Int, status: ProposalStatus, start: Instant = now.plusSeconds(86_400)) = AppointmentProposal(
        "p$version", "a1", "pro", version, "k$version", "Sifón", start, start.plusSeconds(3600), 60, 8500, null,
        materialsIncluded = true, travelIncluded = false, status = status, createdAt = now)

    private fun payment(mode: PaymentMode) = AppointmentPayment("a1", "p1", "r", mode, 8500, 8500, 0, 0, 8500)

    private fun incident(status: IncidentStatus = IncidentStatus.OPEN) = Incident("i1", "a1", "client", "r", IncidentKind.QUALITY,
        "Gotea", Performance.DISPUTED, status, AppointmentStage.DONE, blocksDelivery = true, createdAt = now)

    private fun appointment(
        stage: AppointmentStage = AppointmentStage.PENDING, id: String = "a1", version: Int = 1,
        proposals: List<AppointmentProposal> = emptyList(), payment: AppointmentPayment? = null,
        incidents: List<Incident> = emptyList(), place: AppointmentPlace? = null,
    ) = Appointment(id, "c", "client", "pro", "key", "Fuga", now, now.plusSeconds(7200), version, stage, now,
        rawProposals = proposals, payment = payment, rawIncidents = incidents, place = place)

    @Test fun theStatesOfTheIssueFollowTheStageOfTheAppointment() {
        assertEquals(AppointmentPhase.REQUESTED, appointment().phase)
        assertEquals(AppointmentPhase.SCHEDULED, appointment(AppointmentStage.CONFIRMED).phase)
        assertEquals(AppointmentPhase.IN_PROGRESS, appointment(AppointmentStage.STARTED).phase)
        assertEquals(AppointmentPhase.DONE, appointment(AppointmentStage.DONE).phase)
        assertEquals(AppointmentPhase.PAID, appointment(AppointmentStage.COMPLETED, payment = payment(PaymentMode.INTEGRATED)).phase)
    }

    @Test fun statesOutsideTheSequenceKeepTheirOwnName() {
        assertEquals("free", AppointmentPhase.CLOSED, appointment(AppointmentStage.COMPLETED).phase)
        assertEquals("paid outside the app: not certified", AppointmentPhase.CLOSED,
            appointment(AppointmentStage.COMPLETED, payment = payment(PaymentMode.DIRECT)).phase)
        assertEquals(AppointmentPhase.CANCELLED, appointment(AppointmentStage.CANCELLED).phase)
        assertEquals(AppointmentPhase.INCIDENT, appointment(AppointmentStage.DONE, incidents = listOf(incident())).phase)
        assertEquals("a resolved incident no longer shows", AppointmentPhase.DONE,
            appointment(AppointmentStage.DONE, incidents = listOf(incident(IncidentStatus.RESOLVED))).phase)
        assertEquals(AppointmentPhase.entries.size, AppointmentPhase.entries.map(::phaseLabel).toSet().size)
    }

    @Test fun theFoldShowsTheDateInForceElseTheRequestedOne() {
        assertEquals(now, appointment().shownStart)
        val agreed = now.plusSeconds(3 * 86_400L)
        assertEquals(agreed, appointment(AppointmentStage.CONFIRMED,
            proposals = listOf(proposal(1, ProposalStatus.REJECTED), proposal(2, ProposalStatus.ACCEPTED, agreed))).shownStart)
        assertEquals("only rejected proposals: the request", now, appointment(proposals = listOf(proposal(1, ProposalStatus.REJECTED))).shownStart)
    }

    @Test fun theFingerprintChangesWithAnyAttributeAndNotWithTheOrderOrThePhone() {
        val base = appointment(proposals = listOf(proposal(1, ProposalStatus.PENDING)))
        val same = bannerFingerprint(listOf(base))
        assertEquals("", bannerFingerprint(emptyList()))
        assertEquals(same, bannerFingerprint(listOf(base.copy())))
        assertNotEquals(same, bannerFingerprint(listOf(base.copy(stage = AppointmentStage.CONFIRMED))))
        assertNotEquals(same, bannerFingerprint(listOf(base.copy(version = 2))))
        assertNotEquals("a decision on a proposal", same,
            bannerFingerprint(listOf(appointment(proposals = listOf(proposal(1, ProposalStatus.REJECTED))))))
        assertNotEquals("money moved", same, bannerFingerprint(listOf(base.copy(payment = payment(PaymentMode.INTEGRATED)))))
        assertNotEquals("an incident", same, bannerFingerprint(listOf(base.copy(rawIncidents = listOf(incident())))))
        val second = appointment(id = "a2")
        assertNotEquals("a new appointment", same, bannerFingerprint(listOf(second, base)))
        assertEquals(bannerFingerprint(listOf(base, second)), bannerFingerprint(listOf(second, base)))
        val place = AppointmentPlace("a1", true, "Calle Uría 1", 43.0, -5.0, 43.0, -5.0, 300, contactPhone = "+34612345678")
        assertEquals("the phone is read live and does not count",
            bannerFingerprint(listOf(base.copy(place = place))),
            bannerFingerprint(listOf(base.copy(place = place.copy(contactPhone = "+34699112233")))))
        assertEquals(64, same.length)
    }

    private class MemorySeen : SeenBanners {
        val kept = mutableMapOf<String, String>()
        override fun get(key: String) = kept[key]
        override fun put(key: String, fingerprint: String) { kept[key] = fingerprint }
    }

    @Test fun aNewAppointmentBeatsOnceAndNotAgainUntilItChanges() {
        val pulse = BannerPulse(MemorySeen())
        val first = listOf(appointment())
        assertFalse("nothing to tell", pulse.entered("client", "c", emptyList()))
        assertTrue("generated since last seen", pulse.entered("client", "c", first))
        assertFalse("seen", pulse.entered("client", "c", first))
        val confirmed = listOf(appointment(AppointmentStage.CONFIRMED, version = 2))
        assertTrue("changed while away", pulse.entered("client", "c", confirmed))
        assertFalse(pulse.entered("client", "c", confirmed))
    }

    @Test fun whatIsSeenWhileInTheConversationNeverBeatsLater() {
        val pulse = BannerPulse(MemorySeen())
        assertTrue(pulse.entered("pro", "c", listOf(appointment())))
        val accepted = listOf(appointment(AppointmentStage.CONFIRMED, version = 2))
        pulse.seen("pro", "c", accepted)
        assertFalse("own action, already on screen", pulse.entered("pro", "c", accepted))
    }

    @Test fun eachAccountAndConversationKeepsItsOwnLastSeen() {
        val seen = MemorySeen()
        val pulse = BannerPulse(seen)
        val list = listOf(appointment())
        assertTrue(pulse.entered("client", "c", list))
        assertTrue("the professional has not seen it", pulse.entered("pro", "c", list))
        assertTrue("another conversation", pulse.entered("client", "c2", list))
        assertEquals(setOf("client|c", "pro|c", "client|c2"), seen.kept.keys)
    }

    @Test fun withAnimationsOffTheBannerDoesNotMove() {
        assertFalse(pulseMoves(0f))
        assertTrue(pulseMoves(1f))
        assertTrue(pulseMoves(0.5f))
    }
}
