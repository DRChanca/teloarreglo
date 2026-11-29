package es.teloarreglo.appointments

/** Whose move a notice announces (#47): the card highlights this account's turn above everything else. */
enum class NoticeTurn {
    /** This account has to act: propose, decide, correct or confirm. */
    YOURS,
    /** The other participant (or the incident review) has to act. */
    WAITING,
    /** Nothing is pending: confirmed, started, cancelled or closed. */
    NONE,
}

val AppointmentNotice.turn: NoticeTurn get() = when (this) {
    AppointmentNotice.SEND_PROPOSAL, AppointmentNotice.DECIDE_PROPOSAL, AppointmentNotice.SEND_NEW_PROPOSAL,
    AppointmentNotice.DECIDE_CHANGE, AppointmentNotice.CORRECT_ADDRESS, AppointmentNotice.CONFIRM_DONE -> NoticeTurn.YOURS
    AppointmentNotice.AWAITING_PROPOSAL, AppointmentNotice.AWAITING_CLIENT, AppointmentNotice.AWAITING_NEW_PROPOSAL,
    AppointmentNotice.AWAITING_CHANGE, AppointmentNotice.AWAITING_CONFIRMATION, AppointmentNotice.INCIDENT_OPEN -> NoticeTurn.WAITING
    AppointmentNotice.CONFIRMED, AppointmentNotice.STARTED, AppointmentNotice.CANCELLED, AppointmentNotice.COMPLETED,
    AppointmentNotice.COMPLETED_NO_ANSWER, AppointmentNotice.COMPLETED_BY_ADMINISTRATION -> NoticeTurn.NONE
}

/** The proposal the card shows unfolded: the one awaiting the client or, once confirmed, the accepted one. */
val Appointment.proposalInForce: AppointmentProposal? get() = currentProposal ?: confirmedProposal

/** Every other proposal, newest first: kept as history behind «Ver historial (n)». */
val Appointment.earlierProposals: List<AppointmentProposal>
    get() = proposals.asReversed().filter { it.id != proposalInForce?.id }

/**
 * The state of a folded appointment (#87): the sequence «programada · realizando · realizada · pagada» the
 * issue asks for, plus the states outside it, each with its own name.
 */
enum class AppointmentPhase {
    /** Requested, with or without a proposal, not confirmed yet: nothing reserved. */
    REQUESTED,
    /** Confirmed: the interval is reserved («programada»). */
    SCHEDULED,
    /** The professional pressed «Comenzar trabajo» («realizando»). */
    IN_PROGRESS,
    /** Marked «Realizado», awaiting the client («realizada»). */
    DONE,
    /** Closed with integrated payment: the money was delivered to the professional («pagada»). */
    PAID,
    /** Closed without integrated money (free, or paid directly: the app does not certify it). */
    CLOSED,
    CANCELLED,
    /** An incident stops the delivery until it is reviewed. */
    INCIDENT,
}

val Appointment.phase: AppointmentPhase get() = when {
    stage == AppointmentStage.CANCELLED -> AppointmentPhase.CANCELLED
    blockingIncident != null -> AppointmentPhase.INCIDENT
    stage == AppointmentStage.PENDING -> AppointmentPhase.REQUESTED
    stage == AppointmentStage.CONFIRMED -> AppointmentPhase.SCHEDULED
    stage == AppointmentStage.STARTED -> AppointmentPhase.IN_PROGRESS
    stage == AppointmentStage.DONE -> AppointmentPhase.DONE
    payment?.mode == PaymentMode.INTEGRATED -> AppointmentPhase.PAID
    else -> AppointmentPhase.CLOSED
}

/** The date a folded appointment shows: the proposal in force (pending or agreed), else the requested start. */
val Appointment.shownStart: java.time.Instant get() = proposalInForce?.startAt ?: requestedStart

/**
 * What the banner of a conversation stands for, to tell whether anything changed since this account last saw it
 * (#87): a new appointment or any change of state, conditions, money, incidents, claims or visit confirmation.
 * Only what the server says; the contact phone, read live, does not count. The same appointments always give
 * the same text, whatever the order or the process; an empty conversation gives "".
 */
fun bannerFingerprint(appointments: List<Appointment>): String {
    if (appointments.isEmpty()) return ""
    val text = appointments.sortedBy { it.id }.joinToString("\n") { a ->
        listOf(
            a.id, a.version, a.stage, a.problem, a.requestedStart, a.requestedEnd, a.startedAt, a.cancelledAt, a.doneAt,
            a.completedAt, a.completion, a.place?.address,
            a.proposals.joinToString(",") { "${it.id}:${it.status}" },
            a.payment?.let { "${it.mode}:${it.agreedCents}:${it.paidCents}:${it.pendingCents}:${it.refundedCents}:${it.deliveredCents}" },
            a.changes.joinToString(",") { "${it.id}:${it.status}" },
            a.incidents.joinToString(",") { "${it.id}:${it.status}:${it.settlement}" },
            a.warrantyClaims.joinToString(",") { "${it.id}:${it.status}" },
            a.visitConfirmation?.let { "${it.startsAt}:${it.answer}" },
        ).joinToString("|")
    }
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/** Where the last fingerprint seen of each conversation is kept, per account, on this phone only. */
interface SeenBanners {
    fun get(key: String): String?
    fun put(key: String, fingerprint: String)
}

/**
 * Whether the banner of a conversation beats when this account enters it (#87). [entered] answers the first load
 * after entering (or coming back to the app on it): true when the appointments differ from the last ones this
 * account saw there, which includes a first appointment never seen. [seen] answers every later load while the
 * conversation is open: what is on screen counts as seen, so the account's own actions never beat later.
 */
class BannerPulse(private val store: SeenBanners) {
    private fun key(accountId: String, conversationId: String) = "$accountId|$conversationId"

    fun entered(accountId: String, conversationId: String, appointments: List<Appointment>): Boolean {
        val key = key(accountId, conversationId)
        val now = bannerFingerprint(appointments)
        val changed = now.isNotEmpty() && now != store.get(key)
        store.put(key, now)
        return changed
    }

    fun seen(accountId: String, conversationId: String, appointments: List<Appointment>) =
        store.put(key(accountId, conversationId), bannerFingerprint(appointments))
}

/** [SeenBanners] in the app's private preferences: fingerprints only, never appointment data. */
class PreferencesSeenBanners(private val preferences: android.content.SharedPreferences) : SeenBanners {
    override fun get(key: String): String? = preferences.getString(key, null)
    override fun put(key: String, fingerprint: String) {
        if (preferences.getString(key, null) != fingerprint) preferences.edit().putString(key, fingerprint).apply()
    }
}
