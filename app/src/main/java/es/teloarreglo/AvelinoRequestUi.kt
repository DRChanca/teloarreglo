package es.teloarreglo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import es.teloarreglo.avelino.AvelinoRecommended
import es.teloarreglo.avelino.AvelinoRequest
import es.teloarreglo.avelino.AvelinoRequests
import es.teloarreglo.avelino.AvelinoSlot
import es.teloarreglo.avelino.MotiveLine
import es.teloarreglo.avelino.Recipient
import es.teloarreglo.avelino.RequestDraft
import es.teloarreglo.avelino.RequestStatus
import es.teloarreglo.avelino.RequestsState
import es.teloarreglo.avelino.motiveLines
import es.teloarreglo.avelino.problemTypeLabel
import es.teloarreglo.catalogue.Catalogue
import es.teloarreglo.catalogue.PublicProfile
import es.teloarreglo.chat.Conversation
import es.teloarreglo.home.HomeAddress
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What the client changed in the review: the problem text (null: as Avelino wrote it) and the photos left out. */
data class ReviewDraft(val problem: String? = null, val unmarked: List<String> = emptyList()) : java.io.Serializable

/** Days ahead a request can be dated (#101): from tomorrow to +60. */
private const val DATE_DAYS_AHEAD = 60L

/** «Ana», «Ana y Luis», «Ana, Luis y Eva». */
@Composable
internal fun namesList(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    else -> stringResource(R.string.avelino_names_and, names.dropLast(1).joinToString(", "), names.last())
}

@Composable
private fun slotText(slot: AvelinoSlot) =
    stringResource(if (slot == AvelinoSlot.MANANA) R.string.avelino_slot_morning else R.string.avelino_slot_afternoon)

@Composable
private fun dateText(date: LocalDate): String =
    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]))

/** The public profile behind a card: still listed, gone (no longer in the catalogue) or unknown (could not check). */
private sealed interface CardProfile {
    data object Unknown : CardProfile
    data object Gone : CardProfile
    data class Listed(val profile: PublicProfile) : CardProfile
}

/**
 * Up to 3 cards in the thread (#101): the whole card toggles its box; name, service and the motive in lines; no
 * «Destacado» and no score. A profile no longer listed cannot be marked; one already requested says so.
 */
@Composable
internal fun RecommendedCards(
    cards: List<AvelinoRecommended>, marked: Set<String>, sent: Set<String>, problemType: String?, concejo: String?,
    catalogue: Catalogue, enabled: Boolean, onToggle: (String) -> Unit, onViewProfile: (String) -> Unit,
) {
    val label = stringResource(R.string.avelino_cards_label)
    Column(Modifier.fillMaxWidth().semantics { contentDescription = label }.testTag("avelino_cards"),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cards.forEach { card ->
            val profile by produceState<CardProfile>(CardProfile.Unknown, card.profileId) {
                value = try { catalogue.profile(card.profileId)?.let { CardProfile.Listed(it) } ?: CardProfile.Gone }
                catch (e: Exception) { if (e is CancellationException) throw e; CardProfile.Unknown }
            }
            RecommendedCard(card, profile, checked = card.ref in marked, alreadySent = card.profileId in sent,
                problemType, concejo, enabled, onToggle = { onToggle(card.ref) }, onViewProfile = { onViewProfile(card.profileId) })
            if (profile == CardProfile.Gone) Text(stringResource(R.string.avelino_profile_gone_hint, card.name),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

@Composable
private fun RecommendedCard(
    card: AvelinoRecommended, profile: CardProfile, checked: Boolean, alreadySent: Boolean, problemType: String?,
    concejo: String?, enabled: Boolean, onToggle: () -> Unit, onViewProfile: () -> Unit,
) {
    val gone = profile == CardProfile.Gone
    val selectable = enabled && !gone && !alreadySent
    val pickLabel = stringResource(R.string.avelino_pick_card, card.name)
    Card(Modifier.fillMaxWidth().testTag("avelino_card_${card.ref}"),
        colors = CardDefaults.cardColors(containerColor = TeloTheme.extended.card)) {
        Row(Modifier.fillMaxWidth()
            .toggleable(value = checked && selectable, enabled = selectable, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = pickLabel }
            .padding(TeloTheme.spacing.medium), horizontalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Checkbox(checked = checked && selectable, onCheckedChange = null, enabled = selectable,
                modifier = Modifier.testTag("avelino_card_check_${card.ref}"))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                (profile as? CardProfile.Listed)?.profile?.let { p ->
                    (p.services.firstOrNull() ?: p.trades.firstOrNull()?.let { stringResource(tradeLabel(it)) })?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                when {
                    gone -> Text(stringResource(R.string.avelino_profile_gone), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("avelino_card_gone_${card.ref}"))
                    else -> {
                        if (alreadySent) Text(stringResource(R.string.avelino_request_sent_badge),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("avelino_card_sent_${card.ref}"))
                        Motive(motiveLines(card, problemType, concejo), card.ref)
                        TextButton(onClick = onViewProfile, contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.testTag("avelino_view_profile_${card.ref}")) {
                            Text(stringResource(R.string.avelino_view_profile))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Motive(lines: List<MotiveLine>, ref: String) {
    val label = stringResource(R.string.avelino_motive_label)
    val small = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.semantics { contentDescription = label }.testTag("avelino_motive_$ref"),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { line ->
            when (line) {
                is MotiveLine.Experience -> Text(pluralStringResource(R.plurals.avelino_motive_experience, line.count, line.count,
                    stringResource(problemTypeLabel(line.problemType)!!)),
                    style = small, color = MaterialTheme.colorScheme.primary)
                is MotiveLine.Rating -> ProfileRating(line.rating, line.reviewCount, compact = true)
                MotiveLine.NoReviews -> Text(stringResource(R.string.avelino_motive_no_reviews), style = small, color = muted)
                is MotiveLine.Distance -> Text(distanceText(line.bandM), style = small, color = muted)
                is MotiveLine.OutOfZone -> Text(stringResource(R.string.search_out_of_zone, line.concejo), style = small, color = muted)
                is MotiveLine.ResponseTime -> ResponseTime(line.band, style = small)
            }
        }
    }
}

/** «Elegir marcados (n)», with the hint when none is marked, and «Ninguno me convence» (no confirmation, #101). */
@Composable
internal fun PickBar(markedCount: Int, enabled: Boolean, onChoose: () -> Unit, onReject: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (markedCount == 0) Text(stringResource(R.string.avelino_choose_hint), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("avelino_choose_hint"))
        Button(onClick = onChoose, enabled = enabled && markedCount > 0, modifier = Modifier.fillMaxWidth().testTag("avelino_choose")) {
            Text(stringResource(R.string.avelino_choose_marked, markedCount))
        }
        TextButton(onClick = onReject, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("avelino_reject")) {
            Text(stringResource(R.string.avelino_reject))
        }
    }
}

/** Date (tomorrow to +60 days) and slot in the thread, then «Revisar la solicitud», which fixes them with Avelino. */
@Composable
internal fun DateCard(consultationId: String?, enabled: Boolean, onFix: (LocalDate, AvelinoSlot, String) -> Unit) {
    var dateText by rememberSaveable(consultationId) { mutableStateOf<String?>(null) }
    var slot by rememberSaveable(consultationId) { mutableStateOf<AvelinoSlot?>(null) }
    val today = LocalDate.now()
    val range = today.plusDays(1)..today.plusDays(DATE_DAYS_AHEAD)
    val date = dateText?.let(LocalDate::parse)?.takeIf { it in range }
    Card(Modifier.fillMaxWidth().testTag("avelino_date_card"), colors = CardDefaults.cardColors(containerColor = TeloTheme.extended.card)) {
        Column(Modifier.padding(TeloTheme.spacing.medium), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Text(stringResource(R.string.avelino_date_label), style = MaterialTheme.typography.labelLarge)
            DateField(date, enabled, range) { dateText = it.toString() }
            Text(stringResource(R.string.avelino_date_range, dateText(range.endInclusive)), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.avelino_slot_label), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AvelinoSlot.entries.forEach { option ->
                    FilterChip(selected = slot == option, onClick = { slot = option }, enabled = enabled,
                        label = { Text(slotText(option)) }, modifier = Modifier.testTag("avelino_slot_${option.wire}"))
                }
            }
            val bubble = if (date != null && slot != null) "${dateText(date)} · ${slotText(slot!!)}" else ""
            if (date == null || slot == null) Text(stringResource(R.string.avelino_date_hint), style = MaterialTheme.typography.bodySmall)
            Button(onClick = { onFix(date!!, slot!!, bubble) }, enabled = enabled && date != null && slot != null,
                modifier = Modifier.fillMaxWidth().testTag("avelino_fix_date")) {
                Text(stringResource(R.string.avelino_review_action))
            }
        }
    }
}

/** What was sent, per professional (#101): «Ver conversación», or the error with «Reintentar». */
@Composable
internal fun RequestsProgress(state: RequestsState, onRetry: (String) -> Unit, onOpenConversation: (Conversation) -> Unit) {
    val sentNames = state.items.filter { it.status is RequestStatus.Sent }.map { it.recipient.name }
    Card(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("avelino_progress")) {
        Column(Modifier.padding(TeloTheme.spacing.medium), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Text(when {
                state.sending -> stringResource(R.string.avelino_progress_sending_title)
                sentNames.isEmpty() -> stringResource(R.string.avelino_progress_none_sent)
                else -> stringResource(R.string.avelino_progress_sent_title, namesList(sentNames))
            }, style = MaterialTheme.typography.titleSmall)
            state.items.forEach { item ->
                val id = item.recipient.profileId
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("avelino_progress_$id")) {
                    Column(Modifier.weight(1f)) {
                        Text(item.recipient.name, style = MaterialTheme.typography.labelLarge)
                        val status = item.status
                        Text(when (status) {
                            RequestStatus.Sending -> stringResource(R.string.avelino_progress_sending)
                            is RequestStatus.Sent -> if (status.photos == 0) stringResource(R.string.avelino_request_sent_badge)
                                else pluralStringResource(R.plurals.avelino_progress_sent, status.photos, status.photos)
                            is RequestStatus.Failed -> when {
                                status.requestSent -> stringResource(R.string.avelino_progress_photos_failed)
                                status.failure != null -> failureText(status.failure)
                                status.offline -> stringResource(R.string.avelino_progress_offline)
                                else -> stringResource(R.string.avelino_progress_failed)
                            }
                        }, style = MaterialTheme.typography.bodySmall,
                            color = if (status is RequestStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (item.status) {
                        RequestStatus.Sending -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        is RequestStatus.Sent -> item.conversation?.let { conversation ->
                            TextButton(onClick = { onOpenConversation(conversation) }, modifier = Modifier.testTag("avelino_open_conversation_$id")) {
                                Text(stringResource(R.string.avelino_view_conversation))
                            }
                        }
                        is RequestStatus.Failed -> OutlinedButton(onClick = { onRetry(id) }, modifier = Modifier.testTag("avelino_retry_$id")) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }
            if (!state.sending) Text(stringResource(R.string.avelino_progress_next), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * The review of the single draft (#99, #101): the problem (editable), date, slot, home, the photos with a box each, what
 * is sent, and «Enviar N solicitudes». Back returns to the thread with the draft kept.
 */
@Composable
internal fun RequestReview(
    consultationId: String, request: AvelinoRequest, chosen: List<AvelinoRecommended>, photos: List<String>,
    home: HomeAddress?, requests: AvelinoRequests, photoUrl: suspend (String) -> String,
    /** The edited problem (null: Avelino's) and the unmarked photos, kept by the caller so Back does not lose them. */
    draft: ReviewDraft, onDraft: (ReviewDraft) -> Unit, onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val problem = draft.problem ?: request.problem
    val unmarked = draft.unmarked
    val sent = requests.state.collectAsState().value.sent
    val recipients = chosen.filter { it.profileId !in sent }
    val date = request.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val start = localInstant(date, request.startTime.orEmpty())
    val end = localInstant(date, request.endTime.orEmpty())
    val names = namesList(recipients.map { it.name })
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(horizontal = TeloTheme.spacing.screen)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose, modifier = Modifier.testTag("avelino_review_back")) { Text(stringResource(R.string.catalogue_back)) }
                Text(stringResource(R.string.avelino_review_title), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() })
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("avelino_review"),
                verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
                Text(stringResource(R.string.avelino_review_to, names), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(problem, { if (it.length <= 2000) onDraft(draft.copy(problem = it)) }, minLines = 4,
                    label = { Text(stringResource(R.string.avelino_review_problem)) },
                    modifier = Modifier.fillMaxWidth().testTag("avelino_review_problem"))
                Text(stringResource(R.string.avelino_review_problem_help, problem.length), style = MaterialTheme.typography.bodySmall)
                if (problem.isBlank()) Text(stringResource(R.string.avelino_review_problem_empty),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Card(colors = CardDefaults.cardColors(containerColor = TeloTheme.extended.card)) {
                    Column(Modifier.fillMaxWidth().padding(TeloTheme.spacing.medium), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ReviewRow(stringResource(R.string.avelino_date_label), date?.let { dateText(it) } ?: "—")
                        ReviewRow(stringResource(R.string.avelino_slot_label), request.slot?.let { slotText(it) } ?: "—")
                        ReviewRow(stringResource(R.string.avelino_review_where), home?.concejoName
                            ?.let { stringResource(R.string.avelino_review_home, it) } ?: stringResource(R.string.avelino_review_home_plain))
                    }
                }
                if (photos.isNotEmpty()) {
                    Text(stringResource(R.string.avelino_review_photos), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        photos.forEachIndexed { index, path ->
                            val checkLabel = stringResource(R.string.avelino_review_photo_check, index + 1)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                ChatPhotoBubble(path, photoUrl, DpSize(96.dp, 72.dp))
                                Checkbox(checked = path !in unmarked,
                                    onCheckedChange = { onDraft(draft.copy(unmarked = if (it) unmarked - path else unmarked + path)) },
                                    modifier = Modifier.semantics { contentDescription = checkLabel }.testTag("avelino_review_photo_${index + 1}"))
                            }
                        }
                    }
                }
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(stringResource(R.string.avelino_review_what_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.avelino_review_what_text, names), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val ready = recipients.isNotEmpty() && problem.isNotBlank() && start != null && end != null && home != null
            Button(onClick = {
                requests.send(consultationId, RequestDraft(problem.trim(), request.problemType, start!!, end!!, home!!.address,
                    home.lat, home.lng, photos.filter { it !in unmarked }), recipients.map { Recipient(it.profileId, it.name) })
                onClose()
            }, enabled = ready, modifier = Modifier.fillMaxWidth().testTag("avelino_send_requests")) {
                Text(pluralStringResource(R.plurals.avelino_review_send, recipients.size.coerceAtLeast(1), recipients.size))
            }
            Text(stringResource(R.string.avelino_review_nothing_until), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun ReviewRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
