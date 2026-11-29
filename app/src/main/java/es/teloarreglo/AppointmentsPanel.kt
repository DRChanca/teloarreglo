package es.teloarreglo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import es.teloarreglo.appointments.*
import es.teloarreglo.catalogue.Coverage
import es.teloarreglo.catalogue.WorkZones
import es.teloarreglo.chat.Conversation
import es.teloarreglo.chat.counterpartName
import es.teloarreglo.search.Located
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale
import java.util.UUID

/** Location helpers from the activity; the pin is taken once, on demand, and only sent with a request. */
class PinSource(
    val ensurePermission: suspend () -> Boolean,
    val locate: suspend () -> Located,
    /** True when Google Maps can be shown (#17): the point can then be chosen on the map. */
    val mapsReady: Boolean = false,
    /** The client's private home (#37): a new request starts with it and can be edited. */
    val home: es.teloarreglo.home.HomeAddress? = null,
)

/**
 * Appointment requests and proposals inside a conversation. Polls only while visible, like the chat.
 * Nothing is shown as sent until the server answers; an uncertain result keeps its request key and
 * locks the form so a retry can never create a second request or proposal.
 */
@Composable
fun AppointmentsPanel(
    appointments: Appointments, accountId: String, conversation: Conversation,
    scope: CoroutineScope, pins: PinSource,
    /** Incidents and private evidence (#26); null hides the section. */
    incidentTools: IncidentTools? = null,
    /** Reviews of performed appointments (#28); null hides the section. */
    reviews: Reviews? = null,
    /** Work zone notices (ADR 0001): informative only; null hides them. */
    zones: WorkZones? = null,
    /** Ventana de llegada on the client's confirmed appointment (#84); null hides it. */
    arrivals: es.teloarreglo.appointments.Arrivals? = null,
    /** Asistente of Pro Asistente (#92): fills the proposal form; null hides «Borrador». */
    assistant: es.teloarreglo.assistant.Assistant? = null,
    /** Confirmación de visita (#92): the client's answer; null hides the block. */
    visitConfirmations: es.teloarreglo.appointments.VisitConfirmations? = null,
    /** What this account last saw of each conversation (#87): the banner beats on news; null never beats. */
    bannerPulse: BannerPulse? = null,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // #87: the first load after entering the conversation (or coming back to the app on it) compares with what this
    // account last saw; later loads, own actions included, count as seen. [beat] starts the pulse.
    var entering by remember(conversation.id) { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { entering = true }
    var beat by remember(conversation.id) { mutableIntStateOf(0) }
    var news by remember(conversation.id) { mutableStateOf(false) }
    var list by remember(conversation.id) { mutableStateOf<List<Appointment>?>(null) }
    var reviewStates by remember(conversation.id) { mutableStateOf<Map<String, AppointmentReviewState>>(emptyMap()) }
    var loadFailed by remember(conversation.id) { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    // "list", "request", "propose:<id>", "change:<id>" or "correction:<id>"; null keeps the chat in front.
    var sheet by rememberSaveable(conversation.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(appointments, conversation.id, refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    val loaded = appointments.list(conversation.id)
                    list = loaded; loadFailed = false
                    if (bannerPulse != null) {
                        if (entering) {
                            entering = false
                            if (bannerPulse.entered(accountId, conversation.id, loaded)) { news = true; beat++ }
                        } else bannerPulse.seen(accountId, conversation.id, loaded)
                    }
                }
                catch (error: Exception) { if (error is CancellationException) throw error; loadFailed = true }
                if (reviews != null) try { reviewStates = reviews.states(conversation.id) }
                catch (error: Exception) { if (error is CancellationException) throw error }
                delay(2500)
            }
        }
    }
    val isClient = conversation.clientId == accountId
    // The profile's public zone, for the informative notices; the professional's one-tap addition updates it.
    var publicZone by remember(conversation.profileId) { mutableStateOf<List<Coverage>?>(null) }
    LaunchedEffect(zones, conversation.profileId) {
        if (zones != null) try { publicZone = zones.publicZone(conversation.profileId) }
        catch (error: Exception) { if (error is CancellationException) throw error }
    }
    val zoneNotice: (@Composable (Appointment) -> Unit)? = zones?.let { z -> { appointment ->
        AppointmentZoneNotice(appointment, appointment.professionalId == accountId, conversation.name, conversation.profileId,
            z, publicZone, scope, onZoneChanged = { publicZone = it })
    } }
    val current = list.orEmpty()
    // The chat behind (if any) learns where its messages can be added as incident evidence (#26).
    val evidence = LocalChatEvidence.current?.takeIf { incidentTools != null }
    LaunchedEffect(evidence, list, accountId) {
        if (evidence != null && list != null) evidence.targets = evidenceTargets(conversation.id, current, accountId)
    }
    val chooseMessages: ((String) -> Unit)? = evidence?.let { link -> { incidentId -> link.requested = incidentId; sheet = null } }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("appointments_summary")) {
        if (loadFailed) Text(stringResource(R.string.appointment_load_error), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
        val latest = current.firstOrNull()
        if (latest == null) {
            // #87: no appointment means the conversation is still only that, a conversation.
            if (list != null) Text(stringResource(R.string.appointment_none), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("appointment_none"))
            if (isClient) OutlinedButton(onClick = { sheet = "request" }, modifier = Modifier.testTag("appointment_request")) {
                Text(stringResource(R.string.appointment_request))
            }
        } else {
            val pulse = rememberBannerPulse(beat)
            val newsLabel = stringResource(R.string.appointment_banner_news)
            ElevatedCard(onClick = { news = false; sheet = "list" }, modifier = Modifier.fillMaxWidth()
                .graphicsLayer { scaleX = pulse.value; scaleY = pulse.value }
                .then(if (news) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CardDefaults.elevatedShape) else Modifier)
                .testTag("appointment_card")) {
                Column(Modifier.padding(12.dp)) {
                    // Words as well as motion and colour: TalkBack hears it, and it stays with animations off.
                    if (news) Text(newsLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("appointment_card_news").semantics { liveRegion = LiveRegionMode.Polite })
                    Text(noticeText(latest, accountId), style = MaterialTheme.typography.bodyMedium)
                    ReservationLine(latest, latest.professionalId == accountId)
                    Text(stringResource(R.string.appointment_view_all, current.size), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
            if (visitConfirmations != null) VisitConfirmationBlock(latest, isClient, visitConfirmations, scope,
                onChanged = { refresh++ }, onReschedule = { sheet = "change:${latest.id}" })
        }
    }
    val shown = sheet ?: return
    Dialog(onDismissRequest = { sheet = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(16.dp)
                .verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { sheet = if (shown == "list") null else "list" }) {
                        Text(stringResource(if (shown == "list") R.string.appointment_close else R.string.catalogue_back))
                    }
                    Text(stringResource(R.string.appointment_title), style = MaterialTheme.typography.titleLarge)
                }
                when {
                    shown == "request" -> RequestForm(appointments, conversation, scope, pins, current,
                        onDone = { refresh++; sheet = "list" },
                        zoneLine = zones?.let { z -> { lat, lng -> RequestZoneLine(z, publicZone, lat, lng) } })
                    shown.startsWith("propose:") -> current.firstOrNull { it.id == shown.removePrefix("propose:") }
                        ?.let { ProposalForm(appointments, it, scope, current, onDone = { refresh++; sheet = "list" }, assistant = assistant) }
                    shown.startsWith("change:") -> current.firstOrNull { it.id == shown.removePrefix("change:") }
                        ?.let { ChangeForm(appointments, it, accountId, scope, current, pins.mapsReady,
                            onDone = { refresh++; sheet = "list" }) }
                    shown.startsWith("correction:") -> current.firstOrNull { it.id == shown.removePrefix("correction:") }
                        ?.let { CorrectionForm(appointments, it, scope, current, onDone = { refresh++; sheet = "list" }) }
                    else -> {
                        if (isClient) Button(onClick = { sheet = "request" }, modifier = Modifier.testTag("appointment_new_request")) {
                            Text(stringResource(R.string.appointment_new_request))
                        }
                        // #87: with more than one appointment each folds into its date and state (accordion, one open).
                        // Folding keeps what each appointment saves (an uncertain payment's retry key among it).
                        var unfolded by rememberSaveable(conversation.id) { mutableStateOf<String?>(null) }
                        val folded = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                        current.forEach { appointment ->
                            if (current.size > 1) AppointmentFold(appointment, unfolded == appointment.id,
                                onToggle = { unfolded = if (unfolded == appointment.id) null else appointment.id })
                            if (current.size == 1 || unfolded == appointment.id) folded.SaveableStateProvider(appointment.id) { AppointmentDetails(appointment, accountId, appointments, scope, pins.mapsReady,
                                onPropose = { sheet = "propose:${appointment.id}" }, onChanged = { refresh++ },
                                onChange = { sheet = "change:${appointment.id}" },
                                onCorrection = { sheet = "correction:${appointment.id}" }, incidentTools = incidentTools,
                                reviews = reviews, reviewState = reviewStates[appointment.id],
                                onChooseMessages = chooseMessages, zoneNotice = zoneNotice,
                                arrivalWindow = arrivals?.let { a -> { ArrivalWindowSection(it, it.professionalId == accountId, a, pins.mapsReady) } },
                                clientName = conversation.counterpartName(accountId)) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Whether the system lets things move (#87): «Quitar animaciones» and an animator scale of 0 both mean no. The
 * banner then does not beat; its border and «Novedades» still tell the news.
 */
internal fun pulseMoves(animatorScale: Float): Boolean = animatorScale > 0f

/** Scale of the banner: three short beats each time [beat] grows, unless the system asks for no motion. */
@Composable
private fun rememberBannerPulse(beat: Int): Animatable<Float, *> {
    val scale = remember { Animatable(1f) }
    val context = LocalContext.current
    LaunchedEffect(beat) {
        if (beat == 0) return@LaunchedEffect
        val animatorScale = android.provider.Settings.Global.getFloat(context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (!pulseMoves(animatorScale)) return@LaunchedEffect
        repeat(3) {
            scale.animateTo(1.04f, tween(260))
            scale.animateTo(1f, tween(340))
        }
    }
    return scale
}

@StringRes
internal fun phaseLabel(phase: AppointmentPhase): Int = when (phase) {
    AppointmentPhase.REQUESTED -> R.string.appointment_phase_requested
    AppointmentPhase.SCHEDULED -> R.string.appointment_phase_scheduled
    AppointmentPhase.IN_PROGRESS -> R.string.appointment_phase_in_progress
    AppointmentPhase.DONE -> R.string.appointment_phase_done
    AppointmentPhase.PAID -> R.string.appointment_phase_paid
    AppointmentPhase.CLOSED -> R.string.appointment_phase_closed
    AppointmentPhase.CANCELLED -> R.string.appointment_phase_cancelled
    AppointmentPhase.INCIDENT -> R.string.appointment_phase_incident
}

/**
 * One folded appointment of the accordion (#87): its date and, on the right, its state. A tap unfolds its
 * details below (and folds the one that was open); TalkBack hears the date, the state and whether it is open.
 */
@Composable
private fun AppointmentFold(appointment: Appointment, open: Boolean, onToggle: () -> Unit) {
    val date = dateTimeFormat().format(appointment.shownStart)
    val phase = stringResource(phaseLabel(appointment.phase))
    val description = stringResource(R.string.appointment_fold_description, date, phase, appointment.problem)
    val state = stringResource(if (open) R.string.appointment_fold_open else R.string.appointment_fold_closed)
    val action = stringResource(if (open) R.string.appointment_fold_close else R.string.appointment_fold_unfold)
    val ended = appointment.phase in setOf(AppointmentPhase.CANCELLED, AppointmentPhase.PAID, AppointmentPhase.CLOSED)
    Surface(
        color = if (open) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(top = TeloTheme.spacing.small).heightIn(min = 56.dp)
            .clickable(onClickLabel = action, role = Role.Button, onClick = onToggle)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = state
            }
            .testTag("appointment_fold_${appointment.id}"),
    ) {
        Row(Modifier.padding(horizontal = TeloTheme.spacing.medium, vertical = TeloTheme.spacing.small),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Column(Modifier.weight(1f)) {
                Text(date, style = MaterialTheme.typography.titleSmall)
                Text(appointment.problem, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Surface(
                color = if (ended) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(phase, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = TeloTheme.spacing.small, vertical = 2.dp)
                        .testTag("appointment_fold_phase_${appointment.id}"))
            }
            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null)
        }
    }
}

@Composable
private fun noticeText(appointment: Appointment, accountId: String): String {
    val version = appointment.currentProposal?.version ?: 0
    return when (appointment.notice(accountId)) {
        AppointmentNotice.AWAITING_PROPOSAL -> stringResource(R.string.appointment_notice_awaiting_proposal)
        AppointmentNotice.SEND_PROPOSAL -> stringResource(R.string.appointment_notice_send_proposal)
        AppointmentNotice.DECIDE_PROPOSAL -> stringResource(R.string.appointment_notice_decide, version)
        AppointmentNotice.AWAITING_CLIENT -> stringResource(R.string.appointment_notice_awaiting_client, version)
        AppointmentNotice.AWAITING_NEW_PROPOSAL -> stringResource(R.string.appointment_notice_awaiting_new)
        AppointmentNotice.SEND_NEW_PROPOSAL -> stringResource(R.string.appointment_notice_send_new)
        AppointmentNotice.CONFIRMED -> stringResource(R.string.appointment_notice_confirmed)
        AppointmentNotice.DECIDE_CHANGE -> stringResource(R.string.change_notice_decide)
        AppointmentNotice.AWAITING_CHANGE -> stringResource(R.string.change_notice_awaiting)
        AppointmentNotice.CORRECT_ADDRESS -> stringResource(R.string.change_notice_correct_address)
        AppointmentNotice.STARTED -> stringResource(R.string.start_cancel_notice_started)
        AppointmentNotice.CANCELLED -> stringResource(R.string.start_cancel_notice_cancelled)
        AppointmentNotice.CONFIRM_DONE -> stringResource(R.string.completion_notice_confirm)
        AppointmentNotice.AWAITING_CONFIRMATION -> stringResource(R.string.completion_notice_awaiting)
        AppointmentNotice.COMPLETED -> stringResource(R.string.completion_notice_completed)
        AppointmentNotice.COMPLETED_NO_ANSWER -> stringResource(R.string.completion_notice_no_answer)
        AppointmentNotice.INCIDENT_OPEN -> stringResource(R.string.incident_notice_open)
        AppointmentNotice.COMPLETED_BY_ADMINISTRATION -> stringResource(R.string.resolution_notice_completed)
    }
}

/** States plainly whether the interval is reserved: only a confirmed appointment occupies the agenda. */
@Composable
private fun ReservationLine(appointment: Appointment, professional: Boolean) {
    val confirmed = appointment.confirmedProposal
    val reserved = appointment.stage == AppointmentStage.CONFIRMED || appointment.stage == AppointmentStage.STARTED ||
        appointment.stage == AppointmentStage.DONE
    when {
        // A completed appointment states its completion in CompletionSection; it is neither pending nor reserved.
        appointment.stage == AppointmentStage.COMPLETED -> Unit
        reserved && confirmed != null -> Text(stringResource(R.string.appointment_confirmed_reserved,
            dateTimeFormat().format(confirmed.startAt), confirmed.durationMinutes), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("appointment_confirmed_${appointment.id}"))
        appointment.stage == AppointmentStage.CANCELLED -> Text(stringResource(R.string.start_cancel_released),
            style = MaterialTheme.typography.labelSmall)
        else -> Text(stringResource(R.string.appointment_unreserved), style = MaterialTheme.typography.labelSmall)
    }
    appointment.payment?.let { PaymentLine(it, appointment.id, professional) }
}

/** The simulated balance (integrated) or the bare agreement (direct): the app never certifies external money. */
@Composable
private fun PaymentLine(payment: AppointmentPayment, appointmentId: String, professional: Boolean) {
    val text = when (payment.mode) {
        PaymentMode.INTEGRATED -> stringResource(R.string.payment_integrated_summary, euros(payment.paidCents),
            euros(payment.pendingCents), euros(payment.refundedCents), euros(payment.deliveredCents))
        PaymentMode.DIRECT -> stringResource(R.string.payment_direct_summary, euros(payment.agreedCents))
    }
    Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("payment_summary_$appointmentId"))
    ProtectionLine(payment.breakdown(professional), "payment_protection_$appointmentId")
}

@Composable
internal fun dateTimeFormat(): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).withZone(ZoneId.systemDefault())
    }
}

@Composable
internal fun euros(cents: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    return NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance("EUR") }
        .format(BigDecimal.valueOf(cents.toLong(), 2))
}

@Composable
internal fun failureText(failure: AppointmentFailure?): String = stringResource(when (failure) {
    AppointmentFailure.ACCESS -> R.string.appointment_error_access
    AppointmentFailure.INVALID -> R.string.appointment_error_invalid
    AppointmentFailure.OUTSIDE_AREA -> R.string.appointment_error_outside_area
    AppointmentFailure.STALE -> R.string.appointment_error_stale
    AppointmentFailure.RETRY_CONFLICT -> R.string.appointment_error_conflict
    AppointmentFailure.SLOT_UNAVAILABLE -> R.string.appointment_error_slot
    AppointmentFailure.OUTSIDE_HOURS -> R.string.appointment_error_hours
    AppointmentFailure.ALREADY_STARTED -> R.string.start_cancel_error_started
    AppointmentFailure.INCIDENT_BLOCKING -> R.string.completion_error_incident
    null -> R.string.appointment_error_network
})

/** The answer changed what is current (a newer version or a taken/closed hour): reload the appointment. */
internal fun AppointmentFailure?.refreshesAgenda() = this == AppointmentFailure.STALE ||
    this == AppointmentFailure.SLOT_UNAVAILABLE || this == AppointmentFailure.OUTSIDE_HOURS

/**
 * Refusals while sending a time (#20 proposal, #23 change): the author learns at once, before the client
 * pays. The professional reads about its own agenda; a client changing the time, about the professional's.
 */
@Composable
internal fun sendFailureText(failure: AppointmentFailure?, professional: Boolean): String = when (failure) {
    AppointmentFailure.SLOT_UNAVAILABLE -> stringResource(
        if (professional) R.string.agenda_send_error_slot else R.string.agenda_send_error_slot_client)
    AppointmentFailure.OUTSIDE_HOURS -> stringResource(
        if (professional) R.string.agenda_send_error_hours else R.string.agenda_send_error_hours_client)
    else -> failureText(failure)
}

@Composable
private fun AppointmentDetails(
    appointment: Appointment, accountId: String, appointments: Appointments, scope: CoroutineScope,
    mapsReady: Boolean, onPropose: () -> Unit, onChanged: () -> Unit,
    onChange: () -> Unit = {}, onCorrection: () -> Unit = {}, incidentTools: IncidentTools? = null,
    reviews: Reviews? = null, reviewState: AppointmentReviewState? = null,
    onChooseMessages: ((String) -> Unit)? = null,
    zoneNotice: (@Composable (Appointment) -> Unit)? = null,
    arrivalWindow: (@Composable (Appointment) -> Unit)? = null,
    /** For the professional's «Compartir mi ubicación» (#85). */
    clientName: String? = null,
) {
    val format = dateTimeFormat()
    val professional = appointment.professionalId == accountId
    var confirmReject by remember { mutableStateOf<AppointmentProposal?>(null) }
    var confirmAccept by remember { mutableStateOf<AppointmentProposal?>(null) }
    // Paid confirmation (#22): the chosen mode and, while its result is uncertain, the retry key.
    var payChoice by remember { mutableStateOf<PaymentMode?>(null) }
    var payKey by rememberSaveable(appointment.id) { mutableStateOf<String?>(null) }
    var payMode by rememberSaveable(appointment.id) { mutableStateOf<String?>(null) }
    // A confirmation whose answer was lost is recognised by the next poll; the key is then released.
    LaunchedEffect(appointment.stage, appointment.payment) {
        if (payKey != null && appointment.stage == AppointmentStage.CONFIRMED) { payKey = null; payMode = null }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<AppointmentFailure?>(null) }
    // Order (#47): what it is, whose turn, the next action and its answer; then the details; history folded last.
    OutlinedCard(Modifier.fillMaxWidth().padding(vertical = TeloTheme.spacing.small).testTag("appointment_${appointment.id}")) {
        Column(Modifier.padding(TeloTheme.spacing.medium), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.extraSmall)) {
            Text(appointment.problem, style = MaterialTheme.typography.titleMedium)
            NoticeBanner(appointment, accountId)
            zoneNotice?.invoke(appointment)
            ReservationLine(appointment, professional)
            arrivalWindow?.invoke(appointment)
            val pending = appointment.currentProposal
            if (professional && pending != null && !pending.isFree)
                ProtectionLine(pending.integratedBreakdown(professional = true), "proposal_protection_${pending.id}")
            if (professional && appointment.stage == AppointmentStage.PENDING) Button(onClick = onPropose, modifier = Modifier.testTag("appointment_propose")) {
                Text(stringResource(if (appointment.proposals.isEmpty()) R.string.appointment_propose else R.string.appointment_propose_new))
            }
            if (!professional && pending != null) {
                if (pending.isFree) Button(onClick = { confirmAccept = pending }, enabled = !busy,
                    modifier = Modifier.testTag("appointment_accept")) { Text(stringResource(R.string.appointment_accept)) }
                else {
                    Text(stringResource(R.string.appointment_paid_later), style = MaterialTheme.typography.bodySmall)
                    // While a key is pending only that same intention can be retried.
                    val locked = payMode?.let(PaymentMode::valueOf)
                    Button(onClick = { payChoice = PaymentMode.INTEGRATED }, enabled = !busy && locked != PaymentMode.DIRECT,
                        modifier = Modifier.testTag("payment_integrated")) {
                        Text(stringResource(if (locked == PaymentMode.INTEGRATED) R.string.payment_retry
                            else R.string.payment_integrated, euros(pending.payableCents + pending.protectionCents)))
                    }
                    OutlinedButton(onClick = { payChoice = PaymentMode.DIRECT }, enabled = !busy && locked != PaymentMode.INTEGRATED,
                        modifier = Modifier.testTag("payment_direct")) {
                        Text(stringResource(if (locked == PaymentMode.DIRECT) R.string.payment_retry
                            else R.string.payment_direct, euros(pending.payableCents)))
                    }
                }
            }
            if (!professional && pending != null) OutlinedButton(onClick = { confirmReject = pending }, enabled = !busy,
                modifier = Modifier.testTag("appointment_reject")) { Text(stringResource(R.string.appointment_reject)) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null) Text(failureText(failure), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("appointment_decision_error"))
            // Changes are open while confirmed and during the job (price, scope, duration only once started).
            if (appointment.canProposeChange(accountId)) ChangeSection(appointment, accountId, appointments, scope, onChange, onCorrection, onChanged)
            StartCancelSection(appointment, accountId, appointments, scope, onChanged)
            ArrivalSharingSection(appointment, accountId, clientName)
            CompletionSection(appointment, accountId, appointments, scope, onChanged)
            IncidentSection(appointment, accountId, incidentTools, scope, onChanged, onChooseMessages)
            WarrantySection(appointment, accountId, incidentTools?.warrantyClaims, scope, onChanged)
            ReviewSection(appointment, accountId, reviewState, reviews, scope, onChanged)
            Text(stringResource(R.string.appointment_requested_window,
                format.format(appointment.requestedStart), format.format(appointment.requestedEnd)),
                modifier = Modifier.testTag("appointment_window_${appointment.id}"))
            AppointmentLocationBlock(appointment, professional, mapsReady)
            appointment.proposalInForce?.let { ProposalCard(it, format) }
            ProposalHistory(appointment, format)
            KeptPrices(appointment)
        }
    }
    confirmAccept?.let { proposal ->
        AlertDialog(onDismissRequest = { confirmAccept = null },
            title = { Text(stringResource(R.string.appointment_accept_title)) },
            text = { Text(stringResource(R.string.appointment_accept_confirm, proposal.version)) },
            dismissButton = { TextButton(onClick = { confirmAccept = null }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    confirmAccept = null
                    busy = true; error = null
                    // Accepting a given version is idempotent on the server: a lost answer is retried safely.
                    scope.launch {
                        try { appointments.accept(proposal.id); onChanged() }
                        catch (e: Exception) {
                            if (e is CancellationException) throw e
                            failure = (e as? AppointmentException)?.failure; error = e.message.orEmpty()
                            if (failure.refreshesAgenda()) onChanged()
                        } finally { busy = false }
                    }
                }, modifier = Modifier.testTag("appointment_accept_confirm")) { Text(stringResource(R.string.appointment_accept)) }
            })
    }
    val payable = appointment.currentProposal
    val mode = payChoice
    if (mode != null && payable != null) {
        AlertDialog(onDismissRequest = { payChoice = null },
            title = { Text(stringResource(if (mode == PaymentMode.INTEGRATED) R.string.payment_integrated_title
                else R.string.payment_direct_title)) },
            text = {
                // Scope, interval and amount in force are shown before the client agrees.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("payment_terms")) {
                    Text(payable.scope)
                    Text(stringResource(R.string.appointment_proposal_when, format.format(payable.startAt), payable.durationMinutes))
                    Text(stringResource(R.string.appointment_amount, euros(payable.payableCents)),
                        style = MaterialTheme.typography.titleSmall)
                    if (mode == PaymentMode.INTEGRATED) {
                        ProtectionLine(payable.integratedBreakdown(professional = false), "payment_protection_breakdown")
                        ProtectionCovers()
                    } else Text(stringResource(R.string.protection_direct_none), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(if (mode == PaymentMode.INTEGRATED) R.string.payment_integrated_explain
                        else R.string.payment_direct_explain, payable.version))
                }
            },
            dismissButton = { TextButton(onClick = { payChoice = null }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    payChoice = null
                    val key = payKey ?: UUID.randomUUID().toString().also { payKey = it; payMode = mode.name }
                    busy = true; error = null
                    scope.launch {
                        try { appointments.confirm(payable.id, key, mode); payKey = null; payMode = null; onChanged() }
                        catch (e: Exception) {
                            if (e is CancellationException) throw e
                            failure = (e as? AppointmentException)?.failure; error = e.message.orEmpty()
                            // A definitive answer frees the key; uncertainty keeps it so a retry cannot pay twice.
                            if (failure != null) { payKey = null; payMode = null }
                            if (failure.refreshesAgenda()) onChanged()
                        } finally { busy = false }
                    }
                }, modifier = Modifier.testTag("payment_confirm")) {
                    Text(stringResource(if (mode == PaymentMode.INTEGRATED) R.string.payment_integrated_confirm
                        else R.string.payment_direct_confirm))
                }
            })
    }
    confirmReject?.let { proposal ->
        DestructiveConfirmDialog(
            title = stringResource(R.string.appointment_reject_title),
            text = { Text(stringResource(R.string.appointment_reject_confirm, proposal.version)) },
            confirmLabel = stringResource(R.string.appointment_reject),
            onConfirm = {
                confirmReject = null
                busy = true; error = null
                // Rejecting a given version is idempotent on the server: retrying is always safe.
                scope.launch {
                    try { appointments.reject(proposal.id); onChanged() }
                    catch (e: Exception) {
                        if (e is CancellationException) throw e
                        failure = (e as? AppointmentException)?.failure; error = e.message.orEmpty()
                        if (failure == AppointmentFailure.STALE) onChanged()
                    } finally { busy = false }
                }
            },
            onDismiss = { confirmReject = null },
            confirmTag = "appointment_reject_confirm", dismissTag = "appointment_reject_dismiss")
    }
}

/**
 * Whose move the notice announces (#47): this account's turn stands out in the primary container,
 * a wait in a neutral one; both say it in words so colour is never the only cue.
 */
@Composable
private fun NoticeBanner(appointment: Appointment, accountId: String) {
    val turn = appointment.notice(accountId).turn
    val notice = noticeText(appointment, accountId)
    val noticeTag = Modifier.testTag("appointment_notice_${appointment.id}")
    if (turn == NoticeTurn.NONE) {
        Text(notice, style = MaterialTheme.typography.bodyMedium, modifier = noticeTag)
        return
    }
    val yours = turn == NoticeTurn.YOURS
    Surface(color = if (yours) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(TeloTheme.spacing.medium), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.extraSmall)) {
            Text(stringResource(if (yours) R.string.appointment_turn_yours else R.string.appointment_turn_waiting),
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("appointment_turn_${appointment.id}"))
            Text(notice, style = MaterialTheme.typography.bodyMedium, modifier = noticeTag)
        }
    }
}

/** Earlier proposals, newest first, behind «Ver historial (n)» (#47): kept, but out of the way of the decision. */
@Composable
private fun ProposalHistory(appointment: Appointment, format: DateTimeFormatter) {
    val earlier = appointment.earlierProposals
    if (earlier.isEmpty()) return
    var open by rememberSaveable(appointment.id) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, modifier = Modifier.testTag("appointment_history_toggle_${appointment.id}")) {
        Text(if (open) stringResource(R.string.appointment_history_hide)
            else stringResource(R.string.appointment_history_show, earlier.size))
    }
    if (open) earlier.forEach { ProposalCard(it, format) }
}

/**
 * The reference prices kept with this request (2026-11-23). In this chat they replace the live profile prices: a later
 * profile edit never reaches a request already sent, and each proposal keeps its own amount (shown in its card).
 */
@Composable
private fun KeptPrices(appointment: Appointment) {
    if (appointment.referencePrices.isEmpty()) return
    // Folded (#47): reference material, not the next step.
    var open by rememberSaveable(appointment.id) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, modifier = Modifier.testTag("kept_prices_toggle_${appointment.id}")) {
        Text(stringResource(if (open) R.string.kept_prices_hide else R.string.kept_prices_show))
    }
    if (open) Column(Modifier.fillMaxWidth().testTag("kept_prices_${appointment.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.kept_prices_title), style = MaterialTheme.typography.titleSmall)
        appointment.referencePrices.forEach { price ->
            Text(stringResource(R.string.kept_prices_item, price.service, priceText(price)), style = MaterialTheme.typography.bodySmall)
        }
        Text(stringResource(R.string.kept_prices_hint), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ProposalCard(proposal: AppointmentProposal, format: DateTimeFormatter) {
    val current = proposal.status == ProposalStatus.PENDING || proposal.status == ProposalStatus.ACCEPTED
    Surface(color = if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().testTag("proposal_${proposal.version}")) {
        Column(Modifier.padding(10.dp)) {
            Text(stringResource(R.string.appointment_proposal_version, proposal.version) + " · " + stringResource(when (proposal.status) {
                ProposalStatus.PENDING -> R.string.appointment_status_pending
                ProposalStatus.REJECTED -> R.string.appointment_status_rejected
                ProposalStatus.SUPERSEDED -> R.string.appointment_status_superseded
                ProposalStatus.ACCEPTED -> R.string.appointment_status_accepted
                ProposalStatus.REPLACED -> R.string.change_status_replaced
            }), style = MaterialTheme.typography.labelLarge)
            Text(proposal.scope)
            Text(stringResource(R.string.appointment_proposal_when, format.format(proposal.startAt), proposal.durationMinutes))
            Text(stringResource(R.string.appointment_amount, euros(proposal.amountCents)), style = MaterialTheme.typography.titleSmall)
            Text(proposal.visitFeeCents?.let { stringResource(R.string.appointment_visit_fee, euros(it)) }
                ?: stringResource(R.string.appointment_no_visit_fee), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(if (proposal.materialsIncluded) R.string.appointment_materials_included else R.string.appointment_materials_excluded) +
                " · " + stringResource(if (proposal.travelIncluded) R.string.appointment_travel_included else R.string.appointment_travel_excluded),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun localInstant(date: LocalDate?, time: String): Instant? = try {
    date?.let { LocalDateTime.of(it, LocalTime.parse(time.trim())).atZone(ZoneId.systemDefault()).toInstant() }
} catch (_: Exception) { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(date: LocalDate?, enabled: Boolean, range: ClosedRange<LocalDate>? = null, onDate: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    OutlinedButton(onClick = { picking = true }, enabled = enabled, modifier = Modifier.testTag("appointment_date")) {
        Text(date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
            ?: stringResource(R.string.appointment_pick_date))
    }
    if (picking) {
        val selectable = remember(range) {
            if (range == null) DatePickerDefaults.AllDates else object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() in range
                override fun isSelectableYear(year: Int) = year in range.start.year..range.endInclusive.year
            }
        }
        val state = rememberDatePickerState(initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            selectableDates = selectable)
        DatePickerDialog(onDismissRequest = { picking = false },
            confirmButton = { TextButton(onClick = {
                state.selectedDateMillis?.let { onDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                picking = false
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } }) {
            DatePicker(state)
        }
    }
}

@Composable
private fun SubmitArea(busy: Boolean, keyPending: Boolean, failure: AppointmentFailure?, shownError: Boolean,
                       label: Int, tag: String, sendsTime: Boolean = false, onSubmit: () -> Unit) {
    if (busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(R.string.appointment_sending))
    }
    if (shownError) Text(if (sendsTime) sendFailureText(failure, professional = true) else failureText(failure), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("appointment_error"))
    Button(onClick = onSubmit, enabled = !busy, modifier = Modifier.testTag(tag)) {
        Text(stringResource(if (keyPending) R.string.appointment_retry_send else label))
    }
}

@Composable
private fun RequestForm(
    appointments: Appointments, conversation: Conversation, scope: CoroutineScope, pins: PinSource,
    known: List<Appointment>, onDone: () -> Unit,
    /** Informative zone line for the chosen point (ADR 0001); null hides it. */
    zoneLine: (@Composable (Double?, Double?) -> Unit)? = null,
) {
    var problem by rememberSaveable(conversation.id) { mutableStateOf("") }
    var dateText by rememberSaveable(conversation.id) { mutableStateOf<String?>(LocalDate.now().plusDays(1).toString()) }
    var from by rememberSaveable(conversation.id) { mutableStateOf("09:00") }
    var to by rememberSaveable(conversation.id) { mutableStateOf("11:00") }
    // The home (#37) is only a suggestion: the client can change any of it before sending.
    val home = pins.home
    var address by rememberSaveable(conversation.id) { mutableStateOf(home?.address.orEmpty()) }
    var lat by rememberSaveable(conversation.id) { mutableStateOf(home?.let { "%.6f".format(Locale.ROOT, it.lat) }.orEmpty()) }
    var lng by rememberSaveable(conversation.id) { mutableStateOf(home?.let { "%.6f".format(Locale.ROOT, it.lng) }.orEmpty()) }
    var pointFrom by rememberSaveable(conversation.id) { mutableStateOf(if (home != null) PointFrom.HOME else null) }
    var key by rememberSaveable(conversation.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var noLocation by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var shownError by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AppointmentFailure?>(null) }
    val date = dateText?.let(LocalDate::parse)
    // A request whose response was lost is recognised in the history by its key.
    LaunchedEffect(known, key) { if (key != null && !busy && known.any { it.requestId == key }) { key = null; onDone() } }
    val editable = key == null && !busy
    val scrollSafe = Modifier.fillMaxWidth()
    Text(stringResource(R.string.appointment_price_later), style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(problem, { if (it.length <= 2000) problem = it }, enabled = editable, minLines = 2,
        label = { Text(stringResource(R.string.appointment_problem)) }, modifier = scrollSafe.testTag("appointment_problem"))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.appointment_date))
        DateField(date, editable) { dateText = it.toString() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TimeField(from, stringResource(R.string.appointment_from), editable, "appointment_from", Modifier.weight(1f)) { from = it }
        TimeField(to, stringResource(R.string.appointment_to), editable, "appointment_to", Modifier.weight(1f)) { to = it }
    }
    OutlinedTextField(address, { if (it.length <= 300) address = it }, enabled = editable,
        label = { Text(stringResource(R.string.appointment_address)) }, modifier = scrollSafe.testTag("appointment_address"))
    if (home != null && address == home.address) Text(stringResource(R.string.home_appointment_prefilled),
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("appointment_home_prefilled"))
    Text(stringResource(R.string.appointment_address_privacy), style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = {
        locating = true; noLocation = false
        scope.launch {
            try {
                val position = if (pins.ensurePermission()) pins.locate() else Located.Unavailable
                if (position is Located.Position) {
                    lat = "%.6f".format(Locale.ROOT, position.lat); lng = "%.6f".format(Locale.ROOT, position.lng)
                    pointFrom = PointFrom.GPS
                } else noLocation = true
            } finally { locating = false }
        }
    }, enabled = editable && !locating, modifier = Modifier.testTag("appointment_locate")) {
        Text(stringResource(if (locating) R.string.appointment_locating else R.string.appointment_use_location))
    }
    if (noLocation) Text(stringResource(R.string.appointment_location_unavailable), style = MaterialTheme.typography.bodySmall)
    var picking by remember { mutableStateOf(false) }
    if (pins.mapsReady) OutlinedButton(onClick = { picking = true }, enabled = editable,
        modifier = Modifier.testTag("map_pick_on_map")) { Text(stringResource(R.string.map_pick_on_map)) }
    Text(stringResource(R.string.map_pin_not_address), style = MaterialTheme.typography.bodySmall)
    if (picking) MapPickDialog(
        initial = lat.replace(',', '.').toDoubleOrNull()?.let { a -> lng.replace(',', '.').toDoubleOrNull()?.let { b ->
            es.teloarreglo.search.GeoPoint(a, b) } }?.takeIf { it.valid },
        onDismiss = { picking = false },
    ) { point ->
        lat = "%.6f".format(Locale.ROOT, point.lat); lng = "%.6f".format(Locale.ROOT, point.lng); picking = false
        pointFrom = PointFrom.PIN
    }
    PointFromLine(pointFrom.takeIf { lat.isNotBlank() && lng.isNotBlank() }, "appointment_point")
    zoneLine?.invoke(lat.replace(',', '.').toDoubleOrNull(), lng.replace(',', '.').toDoubleOrNull())
    // Without a map, typing the point is the only alternative to GPS; with a map people never see coordinates (#41).
    if (!pins.mapsReady) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        OutlinedTextField(lat, { lat = it.take(12); pointFrom = PointFrom.TYPED }, enabled = editable, singleLine = true,
            keyboardOptions = decimal, label = { Text(stringResource(R.string.appointment_latitude)) },
            modifier = Modifier.weight(1f).testTag("appointment_lat"))
        OutlinedTextField(lng, { lng = it.take(12); pointFrom = PointFrom.TYPED }, enabled = editable, singleLine = true,
            keyboardOptions = decimal, label = { Text(stringResource(R.string.appointment_longitude)) },
            modifier = Modifier.weight(1f).testTag("appointment_lng"))
    }
    if (invalid) Text(stringResource(R.string.appointment_form_invalid), color = MaterialTheme.colorScheme.error)
    SubmitArea(busy, key != null, failure, shownError, R.string.appointment_send_request, "appointment_send_request") {
        val start = localInstant(date, from)
        val end = localInstant(date, to)
        val latitude = lat.replace(',', '.').toDoubleOrNull()
        val longitude = lng.replace(',', '.').toDoubleOrNull()
        invalid = problem.isBlank() || address.isBlank() || start == null || end == null || !end.isAfter(start) ||
            latitude == null || longitude == null
        if (invalid) return@SubmitArea
        val requestKey = key ?: UUID.randomUUID().toString().also { key = it }
        busy = true; shownError = false; failure = null
        scope.launch {
            try {
                appointments.request(conversation.id, requestKey,
                    AppointmentRequest(problem.trim(), start!!, end!!, address.trim(), latitude!!, longitude!!))
                key = null; problem = ""; address = home?.address.orEmpty(); onDone()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failure = (e as? AppointmentException)?.failure
                // A definitive rejection frees the form for correction; uncertainty keeps the key.
                if (failure != null) key = null
                shownError = true
            } finally { busy = false }
        }
    }
}

/** Where a typed-in job point came from, said in words instead of coordinates (#41). */
internal enum class PointFrom { HOME, GPS, PIN, TYPED, APPOINTMENT }

@Composable
internal fun PointFromLine(from: PointFrom?, tag: String) {
    Text(stringResource(when (from) {
        null -> R.string.location_point_missing
        PointFrom.HOME -> R.string.location_point_home
        PointFrom.GPS -> R.string.location_point_gps
        PointFrom.PIN -> R.string.location_point_pin
        PointFrom.TYPED -> R.string.location_point_typed
        PointFrom.APPOINTMENT -> R.string.location_point_appointment
    }), Modifier.testTag(tag), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ProposalForm(
    appointments: Appointments, appointment: Appointment, scope: CoroutineScope,
    known: List<Appointment>, onDone: () -> Unit,
    assistant: es.teloarreglo.assistant.Assistant? = null,
) {
    val zone = ZoneId.systemDefault()
    val requested = appointment.requestedStart.atZone(zone)
    val previous = appointment.proposals.lastOrNull()
    var scopeText by rememberSaveable(appointment.id) { mutableStateOf(previous?.scope ?: "") }
    var dateText by rememberSaveable(appointment.id) { mutableStateOf<String?>(requested.toLocalDate().toString()) }
    var start by rememberSaveable(appointment.id) { mutableStateOf(requested.toLocalTime().toString().take(5)) }
    var minutes by rememberSaveable(appointment.id) {
        mutableStateOf(Duration.between(appointment.requestedStart, appointment.requestedEnd).toMinutes().coerceIn(15, 1440).toString())
    }
    var amount by rememberSaveable(appointment.id) { mutableStateOf("") }
    var visitFee by rememberSaveable(appointment.id) { mutableStateOf("") }
    var materials by rememberSaveable(appointment.id) { mutableStateOf(previous?.materialsIncluded ?: false) }
    var travel by rememberSaveable(appointment.id) { mutableStateOf(previous?.travelIncluded ?: true) }
    var key by rememberSaveable(appointment.id) { mutableStateOf<String?>(null) }
    // The version this draft is based on; a newer server version makes it stale instead of silently overriding.
    var expected by rememberSaveable(appointment.id) { mutableIntStateOf(appointment.version) }
    val latestKnown by rememberUpdatedState(known)
    var busy by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var shownError by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AppointmentFailure?>(null) }
    val date = dateText?.let(LocalDate::parse)
    LaunchedEffect(known, key) {
        if (key != null && !busy && known.any { a -> a.id == appointment.id && a.proposals.any { it.requestId == key } }) {
            key = null; onDone()
        }
    }
    val editable = key == null && !busy
    Text(appointment.problem, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.appointment_unreserved), style = MaterialTheme.typography.bodySmall)
    // The prices the client saw when asking, not the profile's current ones.
    KeptPrices(appointment)
    // «Borrador» (#92): scope, price and time from the conversation, photos, prices and free agenda; nothing is sent.
    if (assistant != null) AssistantDraftButton(assistant, appointment.conversationId,
        es.teloarreglo.assistant.DraftKind.PROPOSAL, enabled = editable) { draft ->
        es.teloarreglo.assistant.proposalFormFill(draft, zone)?.let { fill ->
            scopeText = fill.scope
            fill.amount?.let { amount = it }
            fill.date?.let { dateText = it }
            fill.start?.let { start = it }
            minutes = fill.minutes
        }
    }
    OutlinedTextField(scopeText, { if (it.length <= 2000) scopeText = it }, enabled = editable, minLines = 2,
        label = { Text(stringResource(R.string.appointment_scope)) }, modifier = Modifier.fillMaxWidth().testTag("proposal_scope"))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.appointment_date))
        DateField(date, editable) { dateText = it.toString() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TimeField(start, stringResource(R.string.appointment_start), editable, "proposal_start", Modifier.weight(1f)) { start = it }
        OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(4) }, enabled = editable, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(stringResource(R.string.appointment_duration)) }, modifier = Modifier.weight(1f).testTag("proposal_minutes"))
    }
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    OutlinedTextField(amount, { amount = it.take(10) }, enabled = editable, singleLine = true, keyboardOptions = decimal,
        label = { Text(stringResource(R.string.appointment_amount_input)) }, modifier = Modifier.fillMaxWidth().testTag("proposal_amount"))
    OutlinedTextField(visitFee, { visitFee = it.take(10) }, enabled = editable, singleLine = true, keyboardOptions = decimal,
        label = { Text(stringResource(R.string.appointment_visit_fee_input)) }, modifier = Modifier.fillMaxWidth().testTag("proposal_visit_fee"))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(materials, { materials = it }, enabled = editable, modifier = Modifier.testTag("proposal_materials"))
        Text(stringResource(R.string.appointment_materials_included))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(travel, { travel = it }, enabled = editable, modifier = Modifier.testTag("proposal_travel"))
        Text(stringResource(R.string.appointment_travel_included))
    }
    if (invalid) Text(stringResource(R.string.appointment_form_invalid), color = MaterialTheme.colorScheme.error)
    SubmitArea(busy, key != null, failure, shownError,
        if (previous == null) R.string.appointment_propose else R.string.appointment_propose_new, "proposal_send",
        sendsTime = true) {
        val startAt = localInstant(date, start)
        val duration = minutes.toIntOrNull()
        val cents = parseEuroCents(amount)
        val fee = if (visitFee.isBlank()) null else parseEuroCents(visitFee)
        invalid = scopeText.isBlank() || startAt == null || duration == null || duration !in 15..1440 || cents == null ||
            (visitFee.isNotBlank() && fee == null)
        if (invalid) return@SubmitArea
        val requestKey = key ?: UUID.randomUUID().toString().also { key = it }
        busy = true; shownError = false; failure = null
        scope.launch {
            try {
                appointments.propose(appointment.id, expected, requestKey,
                    ProposalDraft(scopeText.trim(), startAt!!, duration!!, cents!!, fee, materials, travel))
                key = null; onDone()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failure = (e as? AppointmentException)?.failure
                if (failure != null) key = null
                // Rebase only after telling the user; the next send is an explicit new decision.
                if (failure == AppointmentFailure.STALE) latestKnown.firstOrNull { it.id == appointment.id }?.let { expected = it.version }
                shownError = true
            } finally { busy = false }
        }
    }
}

/**
 * Where the job is, as the server allows (#38). Exact: address, pin and directions; for the client, while
 * pending, a reminder that the professional only sees the area. Approximate: the 400 m circle on the map
 * (or its text when there is no map) and no directions, since its centre is not the home.
 */
@Composable
private fun AppointmentLocationBlock(appointment: Appointment, professional: Boolean, mapsReady: Boolean) {
    when (val location = appointment.location) {
        null -> Text(stringResource(R.string.area_loading), style = MaterialTheme.typography.bodySmall)
        is AppointmentLocation.Exact -> {
            Text(stringResource(R.string.appointment_address_label, location.address), style = MaterialTheme.typography.bodySmall)
            appointment.callPhone(professional)?.let { CallButton(it) }
            if (!professional && appointment.stage == AppointmentStage.PENDING) Text(
                stringResource(R.string.area_client_notice, appointment.place?.areaRadiusMeters ?: 400),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("area_client_notice"))
            val context = androidx.compose.ui.platform.LocalContext.current
            var noMapsApp by remember { mutableStateOf(false) }
            TextButton(onClick = { noMapsApp = !openExternalMaps(context, location.point) },
                modifier = Modifier.testTag("map_open_appointment")) { Text(stringResource(R.string.map_open_appointment)) }
            if (noMapsApp) Text(stringResource(R.string.map_no_app), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("map_no_app"))
        }
        is AppointmentLocation.Approximate -> {
            Text(location.concejoName?.let { stringResource(R.string.area_approximate, location.radiusMeters, it) }
                ?: stringResource(R.string.area_approximate_no_concejo, location.radiusMeters),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("area_text"))
            if (mapsReady) ApproximateAreaMap(location.center, location.radiusMeters)
            Text(stringResource(R.string.area_exact_after_confirmation), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Full-screen map to place the appointment point; the typed address stays the reference. */
@Composable
internal fun MapPickDialog(
    initial: es.teloarreglo.search.GeoPoint?, onDismiss: () -> Unit, onPick: (es.teloarreglo.search.GeoPoint) -> Unit,
) {
    var pin by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp).safeDrawingPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.map_pick_on_map), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.map_pin_hint), style = MaterialTheme.typography.bodySmall)
                MapPointPicker(initial ?: es.teloarreglo.search.ASTURIAS_CENTER, pin, onPin = { pin = it })
                Text(stringResource(R.string.map_pin_not_address), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pin?.let(onPick) }, enabled = pin != null,
                        modifier = Modifier.testTag("map_pick_confirm")) { Text(stringResource(R.string.map_pick_confirm)) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}
