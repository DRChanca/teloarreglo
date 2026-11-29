package es.teloarreglo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.teloarreglo.notices.Notice
import es.teloarreglo.notices.NoticeDestination
import es.teloarreglo.notices.NoticeOpening
import es.teloarreglo.notices.destination
import es.teloarreglo.notices.readOnSight
import es.teloarreglo.notices.NoticeTopic
import es.teloarreglo.notices.Notices
import es.teloarreglo.notices.PushRegistration
import es.teloarreglo.notices.PushStatus
import es.teloarreglo.notices.topic
import es.teloarreglo.notices.warrantyResolution
import es.teloarreglo.notices.topicText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Persisted notices of the signed-in account (#32), read from the server every time the screen opens, so they
 * survive closing the app and missed pushes. Push settings for this device live at the top.
 */
@Composable
fun NoticesScreen(
    notices: Notices, push: PushRegistration?, accountId: String, operationScope: CoroutineScope,
    askPermission: suspend () -> Unit,
    onOpenConversation: suspend (String) -> NoticeOpening, onOpenAccount: () -> Unit, onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var attempt by remember { mutableIntStateOf(0) }
    var items by remember(accountId) { mutableStateOf<List<Notice>?>(null) }
    var failed by remember { mutableStateOf(false) }
    // The conversation of a tapped notice could not be opened: say why instead of doing nothing (#47).
    var opening by remember { mutableStateOf<NoticeOpening?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(accountId, attempt) {
        failed = false
        try {
            val loaded = notices.list()
            items = loaded
            // Notices that lead nowhere are read once seen; they keep their «Nuevo» mark until the next load.
            val seen = loaded.readOnSight()
            if (seen.isNotEmpty()) operationScope.launch {
                try { notices.markRead(seen) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
    }
    LaunchedEffect(accountId) { push?.sync(accountId) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = TeloTheme.spacing.screen)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.notices_title), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = { attempt++ }, Modifier.testTag("notices_refresh")) {
                    Text(stringResource(R.string.notices_refresh))
                }
            }
            PushCard(push, operationScope, askPermission)
            Spacer(Modifier.size(TeloTheme.spacing.medium))
            val current = items
            when {
                failed && current == null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(stringResource(R.string.notices_error))
                    Button(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
                }
                current == null -> Box(Modifier.fillMaxWidth().padding(TeloTheme.spacing.extraLarge), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                current.isEmpty() -> Text(stringResource(R.string.notices_empty), Modifier.padding(vertical = TeloTheme.spacing.extraLarge))
                else -> LazyColumn(Modifier.testTag("notices_list")) {
                    if (failed) item { Text(stringResource(R.string.notices_error), color = MaterialTheme.colorScheme.error) }
                    when (opening) {
                        NoticeOpening.NOT_FOUND -> item {
                            Text(stringResource(R.string.notices_conversation_missing), color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("notices_conversation_missing").semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        NoticeOpening.UNREACHABLE -> item {
                            Text(stringResource(R.string.notices_conversation_unreachable), color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("notices_conversation_unreachable").semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        else -> Unit
                    }
                    items(current, key = { it.id }) { notice ->
                        val destination = notice.destination()
                        NoticeRow(notice, destination, onClick = destination?.let { target -> {
                            items = current.map { if (it.id == notice.id) it.copy(read = true) else it }
                            if (!notice.read) operationScope.launch {
                                try { notices.markRead(listOf(notice.id)) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                            }
                            when (target) {
                                is NoticeDestination.Conversation -> scope.launch {
                                    opening = null
                                    opening = onOpenConversation(target.id)
                                }
                                NoticeDestination.Account -> onOpenAccount()
                            }
                        } })
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** A notice and, when it leads somewhere, where: only those rows are tappable (#47). */
@Composable
private fun NoticeRow(notice: Notice, destination: NoticeDestination?, onClick: (() -> Unit)?) {
    val time = remember(notice.createdAt) {
        runCatching {
            OffsetDateTime.parse(notice.createdAt).atZoneSameInstant(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
        }.getOrDefault("")
    }
    val action = when (destination) {
        is NoticeDestination.Conversation -> stringResource(R.string.notices_open_conversation)
        NoticeDestination.Account -> stringResource(R.string.notices_open_account)
        null -> null
    }
    val tappable = if (onClick != null) Modifier.clickable(onClickLabel = action, role = Role.Button, onClick = onClick) else Modifier
    Row(Modifier.fillMaxWidth().then(tappable).padding(vertical = TeloTheme.spacing.medium).testTag("notice_${notice.id}"),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(if (notice.read) Color.Transparent else MaterialTheme.colorScheme.primary, CircleShape))
        Spacer(Modifier.width(TeloTheme.spacing.medium))
        Column(Modifier.weight(1f)) {
            Text(stringResource(topicText(notice.topic())),
                fontWeight = if (notice.read) FontWeight.Normal else FontWeight.SemiBold)
            notice.warrantyResolution()?.let {
                Text(stringResource(R.string.notices_warranty_resolution, euros(it.amountCents), it.reason),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (notice.topic() == NoticeTopic.MESSAGE && !notice.read) {
                Text(pluralStringResource(R.plurals.notices_messages, notice.count, notice.count),
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (!notice.read) Text(stringResource(R.string.notices_unread), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
            if (action != null) Row(Modifier.testTag("notice_action_${notice.id}"), verticalAlignment = Alignment.CenterVertically) {
                Text(action, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun PushCard(push: PushRegistration?, operationScope: CoroutineScope, askPermission: suspend () -> Unit) {
    val status by (push?.status ?: remember { MutableStateFlow(PushStatus.NOT_CONFIGURED) }).collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    fun run(action: suspend () -> Unit) {
        busy = true
        operationScope.launch { try { action() } finally { busy = false } }
    }
    // Active notifications need no card: they are turned off in Android settings, which brings it back (#51).
    if (status == PushStatus.ACTIVE) return
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("notices_push")) {
        Column(Modifier.padding(TeloTheme.spacing.large).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Text(stringResource(when (status) {
                PushStatus.ACTIVE -> R.string.notices_push_active
                PushStatus.OFF -> R.string.notices_push_off
                PushStatus.PERMISSION_NEEDED -> R.string.notices_push_permission
                PushStatus.FAILED -> R.string.notices_push_failed
                PushStatus.NOT_CONFIGURED -> R.string.notices_push_not_configured
                PushStatus.SIGNED_OUT -> R.string.notices_push_checking
            }), fontWeight = FontWeight.SemiBold)
            if (push != null && !busy) when (status) {
                PushStatus.OFF -> Button(onClick = { run { askPermission(); push.setEnabled(true) } }) {
                    Text(stringResource(R.string.notices_push_enable))
                }
                PushStatus.PERMISSION_NEEDED -> Button(onClick = { run { askPermission(); push.setEnabled(true) } }) {
                    Text(stringResource(R.string.notices_push_allow))
                }
                PushStatus.FAILED -> Button(onClick = { run { push.setEnabled(true) } }) { Text(stringResource(R.string.retry)) }
                else -> Unit
            } else if (busy) CircularProgressIndicator(Modifier.size(24.dp))
            Text(stringResource(R.string.notices_push_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}
