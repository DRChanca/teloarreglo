package es.teloarreglo

import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import es.teloarreglo.avelino.AVELINO_MAX_PHOTOS
import es.teloarreglo.avelino.AVELINO_MAX_TEXT
import es.teloarreglo.avelino.Avelino
import es.teloarreglo.avelino.ComposerPhoto
import es.teloarreglo.avelino.ConsultaNotice
import es.teloarreglo.avelino.ConsultaSession
import es.teloarreglo.avelino.ConsultaState
import es.teloarreglo.avelino.ConsultaTurn
import es.teloarreglo.avelino.AvelinoInput
import es.teloarreglo.avelino.AvelinoRequests
import es.teloarreglo.avelino.RequestChannels
import es.teloarreglo.avelino.RequestsState
import es.teloarreglo.avelino.RequestItem
import es.teloarreglo.avelino.Recipient
import es.teloarreglo.avelino.RequestStatus
import es.teloarreglo.catalogue.Catalogue
import es.teloarreglo.chat.Conversation
import es.teloarreglo.home.HomeAddress
import es.teloarreglo.chat.AVELINO_PHOTO_MAX_SIDE
import es.teloarreglo.chat.preparePhoto

/**
 * Card at the top of the search list, under the trade chips (#101, variant A). Without a home it asks for it and
 * Avelino does not open; without a session it says to sign in.
 */
@Composable
fun AvelinoEntryCard(entry: AvelinoEntry, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("avelino_entry"),
        colors = CardDefaults.cardColors(containerColor = TeloTheme.extended.card)) {
        Column(Modifier.padding(TeloTheme.spacing.medium), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Text(stringResource(R.string.avelino_entry_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(when (entry) {
                AvelinoEntry.READY -> R.string.avelino_entry_text
                AvelinoEntry.NO_HOME -> R.string.avelino_entry_no_home_text
                AvelinoEntry.SIGNED_OUT -> R.string.avelino_entry_sign_in_text
            }), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("avelino_entry_action")) {
                Text(stringResource(if (entry == AvelinoEntry.NO_HOME) R.string.avelino_entry_no_home_action
                    else R.string.avelino_entry_action))
            }
        }
    }
}

/** Keeps the Consulta and the requests being sent across rotation; one per account. */
private class ConsultaHolder(avelino: Avelino, channels: ((cachedPhoto: (String) -> ByteArray?) -> RequestChannels)?) : ViewModel() {
    val session = ConsultaSession(avelino, viewModelScope).also { it.load() }
    val requests = channels?.let { AvelinoRequests(it(session::cachedPhoto), viewModelScope) }
}

/** What the screen needs besides the Consulta: the catalogue for the cards, the client's home and where links go. */
class AvelinoLinks(
    val catalogue: Catalogue,
    val home: HomeAddress?,
    val onOpenProfile: (String) -> Unit,
    val onOpenConversation: (Conversation) -> Unit,
)

/** The screen of the Consulta (#108), without the bottom bar. [onOpenSearch] opens the Búsqueda with a trade (or none). */
@Composable
fun AvelinoRoute(
    avelino: Avelino, accountId: String, onBack: () -> Unit, onOpenSearch: (String?) -> Unit, onSetHome: () -> Unit,
    links: AvelinoLinks, channels: ((cachedPhoto: (String) -> ByteArray?) -> RequestChannels)?,
) {
    val holder = viewModel(key = "avelino/$accountId") { ConsultaHolder(avelino, channels) }
    AvelinoScreen(holder.session, avelino::photoUrl, onBack, onOpenSearch, onSetHome, holder.requests, links)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AvelinoScreen(
    session: ConsultaSession, photoUrl: suspend (String) -> String,
    onBack: () -> Unit, onOpenSearch: (String?) -> Unit, onSetHome: () -> Unit,
    requests: AvelinoRequests?, links: AvelinoLinks,
) {
    BackHandler(onBack = onBack)
    val state by session.state.collectAsStateWithLifecycle()
    val sending by (requests?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow(RequestsState()) }).collectAsStateWithLifecycle()
    // Requests sent earlier in this Consulta (by their derived key) are recognised when the screen opens.
    val recommendedIds = state.turns.flatMap { it.recommended.orEmpty() }.map { it.profileId }.distinct()
    LaunchedEffect(state.consultationId, recommendedIds, state.loading) { if (!state.loading) requests?.recall(state.consultationId, recommendedIds) }
    // Requests sent before the screen opened have no progress of their own: they show as sent, without a link.
    val progress = sending.takeIf { it.consultationId == state.consultationId }?.let { s ->
        if (s.items.isNotEmpty()) s
        else state.chosen.filter { it.profileId in s.earlier }.takeIf { it.isNotEmpty() }?.let { earlier ->
            s.copy(items = earlier.map { RequestItem(Recipient(it.profileId, it.name), RequestStatus.Sent("", 0)) })
        }
    }
    val sent = if (sending.consultationId == state.consultationId) sending.sent else emptySet()
    val prepared = state.prepared
    val consultationId = state.consultationId
    var reviewDraft by rememberSaveable(consultationId) { mutableStateOf(ReviewDraft()) }
    if (state.reviewing && prepared != null && consultationId != null && requests != null) {
        RequestReview(consultationId, prepared, state.chosen, state.consultaPhotos, links.home, requests, photoUrl,
            reviewDraft, onDraft = { reviewDraft = it }, onClose = session::closeReview)
        return
    }
    var confirmingNew by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) session.attach { preparePhoto(context.contentResolver, uri, AVELINO_PHOTO_MAX_SIDE).bytes }
    }
    // New turns, the typing line and the notices appear at the bottom: keep them (and the safety box) in sight.
    LaunchedEffect(state.turns.size, state.waiting, state.dailyLimitReached, state.full) {
        val last = list.layoutInfo.totalItemsCount - 1
        if (last >= 0) list.animateScrollToItem(last)
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(horizontal = TeloTheme.spacing.screen)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, modifier = Modifier.testTag("avelino_back")) { Text(stringResource(R.string.catalogue_back)) }
                Column(Modifier.weight(1f)) {
                    Text("Avelino", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(stringResource(R.string.avelino_subtitle), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { confirmingNew = true }, enabled = !state.waiting && !state.loading && state.turns.isNotEmpty(),
                    modifier = Modifier.testTag("avelino_new")) { Text(stringResource(R.string.avelino_new)) }
            }
            Text(stringResource(R.string.avelino_privacy), style = MaterialTheme.typography.bodySmall)
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f).testTag("avelino_thread"), state = list,
                contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "greeting") { AvelinoBubble { Text(stringResource(R.string.avelino_greeting)) } }
                items(state.turns, key = { "turn_${it.seq}" }) { turn -> ConsultaTurnItem(turn, photoUrl) }
                state.choosing?.let { cards ->
                    item(key = "cards") {
                        RecommendedCards(cards, state.marked, sent, state.turns.last().problemType, links.home?.concejoName,
                            links.catalogue, enabled = !state.waiting, onToggle = session::toggle, onViewProfile = links.onOpenProfile)
                    }
                }
                if (state.dating != null) item(key = "date") {
                    DateCard(state.consultationId, enabled = !state.waiting) { date, slot, bubble ->
                        session.act(AvelinoInput.SetDate(date.toString(), slot), clientText = bubble)
                    }
                }
                if (prepared != null && requests != null && !state.waiting &&
                    state.chosen.any { it.profileId !in sent && progress?.items?.none { i -> i.recipient.profileId == it.profileId } != false }) {
                    item(key = "review") {
                        Button(onClick = session::openReview, modifier = Modifier.fillMaxWidth().testTag("avelino_open_review")) {
                            Text(stringResource(R.string.avelino_review_action))
                        }
                    }
                }
                progress?.let { p ->
                    item(key = "progress") { RequestsProgress(p, onRetry = { requests?.retry(it) }, onOpenConversation = links.onOpenConversation) }
                }
                state.sending?.let { sending ->
                    item(key = "sending") {
                        ClientBubble {
                            if (sending.photoCount > 0) Text(stringResource(R.string.avelino_photos_count, sending.photoCount),
                                style = MaterialTheme.typography.labelSmall)
                            if (sending.text.isNotEmpty()) Text(sending.text)
                        }
                    }
                }
                if (state.waiting) item(key = "typing") {
                    Text(stringResource(R.string.avelino_typing), style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("avelino_typing"))
                }
                if (!state.waiting) item(key = "exits") { ConsultaExits(state, onOpenSearch, onNew = { confirmingNew = true }) }
            }
            ConsultaNoticeLine(state.notice, onRetry = session::retry, onSetHome = onSetHome, onDismiss = session::dismissNotice)
            val choosing = state.choosing
            val chooseText = stringResource(R.string.avelino_choose_bubble,
                namesList(choosing.orEmpty().filter { it.ref in state.marked }.map { it.name }))
            val rejectText = stringResource(R.string.avelino_reject)
            if (choosing != null) PickBar(choosing.count { it.ref in state.marked }, enabled = !state.waiting && !state.loading,
                onChoose = { session.chooseMarked(chooseText) }, onReject = { session.act(AvelinoInput.Reject(), rejectText) })
            else if (!state.full) ConsultaComposer(state, session, onPickPhoto = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
        }
    }
    if (confirmingNew) DestructiveConfirmDialog(
        title = stringResource(R.string.avelino_new_confirm_title),
        text = { Text(stringResource(R.string.avelino_new_confirm_text)) },
        confirmLabel = stringResource(R.string.avelino_new_confirm_action),
        onConfirm = { confirmingNew = false; session.startNew() }, onDismiss = { confirmingNew = false },
        confirmTag = "avelino_new_confirm")
}

@Composable
private fun AvelinoBubble(content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) { ChatBubble(false, "Avelino", content = content) }

@Composable
private fun ClientBubble(content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        ChatBubble(true, stringResource(R.string.chat_you), content = content)
    }

/** The client's message, the highlighted safety advice and Avelino's reply; the cards follow the last turn (#109). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsultaTurnItem(turn: ConsultaTurn, photoUrl: suspend (String) -> String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("avelino_turn_${turn.seq}")) {
        if (!turn.clientText.isNullOrBlank() || turn.photoPaths.isNotEmpty()) ClientBubble {
            if (turn.photoPaths.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                turn.photoPaths.forEach { ChatPhotoBubble(it, photoUrl, DpSize(120.dp, 90.dp)) }
            }
            turn.clientText?.takeIf { it.isNotBlank() }?.let { Text(it) }
        }
        turn.safety?.let { SafetyBox(it) }
        AvelinoBubble {
            Text(turn.reply)
            if (turn.simulated) Text(stringResource(R.string.avelino_simulated), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(top = 4.dp).testTag("avelino_simulated"))
        }
    }
}

@Composable
private fun SafetyBox(text: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium, border = BorderStroke(2.dp, MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive }.testTag("avelino_safety")) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.avelino_safety_title), style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Ways out under the thread: the daily limit, a full Consulta, or the Búsqueda with the trade. */
@Composable
private fun ConsultaExits(state: ConsultaState, onOpenSearch: (String?) -> Unit, onNew: () -> Unit) {
    val context = LocalContext.current
    val search = @Composable { primary: Boolean ->
        val label = @Composable { Text(stringResource(R.string.avelino_open_search)) }
        if (primary) Button(onClick = { onOpenSearch(state.searchTrade) }, modifier = Modifier.testTag("avelino_open_search")) { label() }
        else OutlinedButton(onClick = { onOpenSearch(state.searchTrade) }, modifier = Modifier.testTag("avelino_open_search")) { label() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            state.full -> NoticeCard(stringResource(R.string.avelino_full_title), stringResource(R.string.avelino_full_text), "avelino_full") {
                Button(onClick = onNew, modifier = Modifier.testTag("avelino_full_new")) { Text(stringResource(R.string.avelino_new)) }
            }
            state.dailyLimitReached -> {
                val resumesAt = state.resetsAt?.let {
                    DateUtils.formatDateTime(context, it.toEpochMilli(),
                        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
                } ?: ""
                NoticeCard(stringResource(R.string.avelino_limit_title), stringResource(R.string.avelino_limit_text, resumesAt),
                    "avelino_daily_limit") { search(false) }
            }
            state.offersSearch -> search(true)
        }
    }
}

@Composable
private fun NoticeCard(title: String, text: String, tag: String, action: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag(tag)) {
        Column(Modifier.padding(TeloTheme.spacing.medium), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            action()
        }
    }
}

@Composable
private fun ConsultaNoticeLine(notice: ConsultaNotice?, onRetry: () -> Unit, onSetHome: () -> Unit, onDismiss: () -> Unit) {
    notice ?: return
    val text = when (notice) {
        ConsultaNotice.Busy -> R.string.avelino_busy
        ConsultaNotice.Closed -> R.string.avelino_closed
        ConsultaNotice.OtherOpen -> R.string.avelino_other_open
        ConsultaNotice.HomeRequired -> R.string.avelino_home_required
        ConsultaNotice.PhotoLimit -> R.string.avelino_photo_limit
        ConsultaNotice.PhotoUnsupported -> R.string.avelino_photo_unsupported
        ConsultaNotice.Rejected -> R.string.avelino_rejected
        ConsultaNotice.Access -> R.string.avelino_access
        ConsultaNotice.LoadFailed -> R.string.avelino_load_error
        is ConsultaNotice.SendFailed -> if (notice.offline) R.string.avelino_offline else R.string.avelino_error
    }
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(text), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("avelino_notice"))
        Row {
            when (notice) {
                is ConsultaNotice.SendFailed, ConsultaNotice.LoadFailed ->
                    TextButton(onClick = onRetry, modifier = Modifier.testTag("avelino_retry")) { Text(stringResource(R.string.retry)) }
                ConsultaNotice.HomeRequired -> TextButton(onClick = onSetHome, modifier = Modifier.testTag("avelino_set_home")) {
                    Text(stringResource(R.string.avelino_entry_no_home_action))
                }
                else -> TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
            }
        }
    }
}

/** Photos (n/3, no video) and the chat's text box, with what is left today and in the Consulta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ConsultaComposer(state: ConsultaState, session: ConsultaSession, onPickPhoto: () -> Unit) {
    if (state.photos.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 4.dp)) {
        state.photos.forEachIndexed { index, photo -> ComposerThumb(photo, index + 1, enabled = !state.waiting) { session.remove(photo.id) } }
    }
    if (state.preparingPhotos > 0) Text(stringResource(R.string.avelino_preparing_photo), style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag("avelino_preparing_photo"))
    val writable = !state.loading && !state.waiting && !state.dailyLimitReached
    OutlinedButton(onClick = onPickPhoto, enabled = state.canAttach, modifier = Modifier.testTag("avelino_add_photo")) {
        Text(stringResource(R.string.avelino_add_photo, state.photosUsed))
    }
    ChatComposer(state.draft, session::edit, enabled = writable, canSend = state.canSend, onSend = session::send,
        label = stringResource(R.string.avelino_input), maxLength = AVELINO_MAX_TEXT,
        inputTag = "avelino_input", sendTag = "avelino_send")
    val messages = state.remainingToday?.let {
        if (it == 0) stringResource(R.string.avelino_no_messages) else pluralStringResource(R.plurals.avelino_messages_left, it, it)
    }
    Text(listOfNotNull(messages, stringResource(R.string.avelino_photos_count, state.photosUsed.coerceAtMost(AVELINO_MAX_PHOTOS)))
        .joinToString(" · "), style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(bottom = 4.dp).testTag("avelino_quota"))
}

@Composable
private fun ComposerThumb(photo: ComposerPhoto, number: Int, enabled: Boolean, onRemove: () -> Unit) {
    // Decoded small and off the main thread: up to three 1568 px photos would stutter the composer.
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, photo.jpeg) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            BitmapFactory.decodeByteArray(photo.jpeg, 0, photo.jpeg.size, BitmapFactory.Options().apply { inSampleSize = 8 })
                ?.asImageBitmap()
        }
    }
    val description = stringResource(R.string.avelino_photo_attached, number)
    val removeLabel = stringResource(R.string.avelino_remove_photo, number)
    Box(Modifier.size(72.dp).semantics { contentDescription = description }.testTag("avelino_photo_$number")) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        // 48 dp so the remove button is easy to hit (#101).
        FilledTonalIconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.align(Alignment.TopEnd).size(48.dp)
            .semantics { contentDescription = removeLabel }.testTag("avelino_remove_photo_$number")) {
            Text("×", style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}
