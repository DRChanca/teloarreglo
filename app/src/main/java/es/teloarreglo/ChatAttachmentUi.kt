package es.teloarreglo

import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import es.teloarreglo.chat.*
import kotlinx.coroutines.CancellationException

private class KindText(
    @StringRes val preparing: Int, @StringRes val preparingPercent: Int, @StringRes val uploading: Int,
    @StringRes val unsupported: Int, @StringRes val tooLarge: Int, @StringRes val quota: Int,
    @StringRes val access: Int, @StringRes val conflict: Int, @StringRes val network: Int,
)

private val PHOTO_TEXT = KindText(R.string.photo_preparing, R.string.photo_preparing, R.string.photo_uploading,
    R.string.photo_error_unsupported, R.string.photo_error_too_large, R.string.photo_error_quota,
    R.string.photo_error_access, R.string.photo_error_conflict, R.string.photo_error_network)
private val VIDEO_TEXT = KindText(R.string.video_preparing, R.string.video_preparing_percent, R.string.video_uploading,
    R.string.video_error_unsupported, R.string.video_error_too_large, R.string.video_error_quota,
    R.string.video_error_access, R.string.video_error_conflict, R.string.video_error_network)
private fun AttachmentKind.text() = if (this == AttachmentKind.VIDEO) VIDEO_TEXT else PHOTO_TEXT

/** Photo and video buttons plus compression/upload progress, cancellation and explained failures. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatAttachmentControls(
    attachments: ChatAttachments, accountId: String, conversationId: String, enabled: Boolean,
    onSent: (ChatMessage) -> Unit,
) {
    val context = LocalContext.current
    val sender = viewModel(key = "chat-attachment/$accountId/$conversationId") {
        ChatAttachmentSender(attachments, conversationId)
    }
    val state by sender.state.collectAsState()
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) sender.pick(AttachmentKind.PHOTO) { preparePhoto(context.contentResolver, uri) }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) sender.pick(AttachmentKind.VIDEO) { progress -> prepareVideo(context, uri, progress) }
    }
    LaunchedEffect(state) {
        (state as? AttachmentSendState.Sent)?.let { onSent(it.message); sender.dismiss() }
    }
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        when (val current = state) {
            is AttachmentSendState.Preparing, is AttachmentSendState.Uploading -> {
                val (kind, fraction, label) = when (current) {
                    is AttachmentSendState.Preparing -> Triple(current.kind, current.fraction,
                        current.fraction?.let { stringResource(current.kind.text().preparingPercent, (it * 100).toInt()) }
                            ?: stringResource(current.kind.text().preparing))
                    is AttachmentSendState.Uploading -> Triple(current.kind, current.fraction,
                        stringResource(current.kind.text().uploading, (current.fraction * 100).toInt()))
                    else -> error("unreachable")
                }
                Text(label, Modifier.testTag(if (kind == AttachmentKind.VIDEO) "video_progress" else "photo_progress"))
                if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = sender::cancel, modifier = Modifier.testTag("attachment_cancel")) {
                    Text(stringResource(R.string.cancel))
                }
            }
            is AttachmentSendState.Ready -> AttachmentConfirmation(current.prepared, sender::confirm, sender::cancel)
            is AttachmentSendState.Failed -> {
                val text = current.kind.text()
                Text(stringResource(when (current.failure) {
                    AttachmentFailure.UNSUPPORTED -> text.unsupported
                    AttachmentFailure.TOO_LARGE -> text.tooLarge
                    AttachmentFailure.TOO_LONG -> R.string.video_error_too_long
                    AttachmentFailure.QUOTA -> text.quota
                    AttachmentFailure.ACCESS -> text.access
                    AttachmentFailure.CONFLICT -> text.conflict
                    null -> text.network
                }), Modifier.testTag("attachment_error"), color = MaterialTheme.colorScheme.error)
                Row {
                    if (sender.retryable) TextButton(onClick = sender::retry, modifier = Modifier.testTag("attachment_retry")) {
                        Text(stringResource(R.string.retry))
                    }
                    TextButton(onClick = sender::cancel, modifier = Modifier.testTag("attachment_discard")) {
                        Text(stringResource(R.string.photo_discard))
                    }
                }
            }
            else -> {}
        }
        if (state == AttachmentSendState.Idle || (state is AttachmentSendState.Failed && !sender.retryable)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = enabled, modifier = Modifier.testTag("photo_attach"), onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text(stringResource(R.string.photo_attach)) }
                OutlinedButton(enabled = enabled, modifier = Modifier.testTag("video_attach"), onClick = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }) { Text(stringResource(R.string.video_attach)) }
            }
        }
    }
}

/** Shows the compressed photo (or the video's length) and waits for «Enviar» or «Descartar» (#41). */
@Composable
private fun AttachmentConfirmation(prepared: PreparedAttachment, onSend: () -> Unit, onDiscard: () -> Unit) {
    val video = prepared as? PreparedVideo
    if (video != null) {
        val seconds = (video.durationMs / 1000).toInt()
        Text(stringResource(R.string.attachment_ready_video, "%d:%02d".format(seconds / 60, seconds % 60)),
            Modifier.testTag("attachment_ready"))
    } else {
        Text(stringResource(R.string.attachment_ready_photo), Modifier.testTag("attachment_ready"))
        val bitmap = remember(prepared) {
            BitmapFactory.decodeByteArray(prepared.bytes, 0, prepared.bytes.size)?.asImageBitmap()
        }
        if (bitmap != null) Image(bitmap, stringResource(R.string.photo_message),
            Modifier.size(220.dp, 160.dp).testTag("attachment_preview"), contentScale = ContentScale.Crop)
    }
    Row {
        Button(onClick = onSend, modifier = Modifier.testTag("attachment_send")) {
            Text(stringResource(R.string.attachment_send))
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onDiscard, modifier = Modifier.testTag("attachment_discard")) {
            Text(stringResource(R.string.photo_discard))
        }
    }
}

/** A confirmed private attachment, opened through a short signed URL. */
@Composable
internal fun ChatAttachmentBubble(message: ChatMessage, attachments: ChatAttachments) {
    val path = message.attachmentPath ?: return
    if (message.attachmentKind == AttachmentKind.VIDEO.wire) ChatVideoBubble(path, message.attachmentSize, attachments)
    else ChatPhotoBubble(path, attachments)
}

/** Opens a confirmed private photo through a short signed URL; tap shows it full screen. */
@Composable
internal fun ChatPhotoBubble(path: String, attachments: ChatAttachments) = ChatPhotoBubble(path, attachments::url)

/** A private photo opened through [signedUrl] (#108: also the photos of a Consulta with Avelino). */
@Composable
internal fun ChatPhotoBubble(path: String, signedUrl: suspend (String) -> String, size: DpSize = DpSize(220.dp, 160.dp)) {
    var url by remember(path) { mutableStateOf<String?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    var retry by remember(path) { mutableIntStateOf(0) }
    var open by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path, retry) {
        failed = false
        try { url = signedUrl(path) }
        catch (error: Exception) {
            if (error is CancellationException) throw error
            failed = true
        }
    }
    val context = LocalContext.current
    val description = stringResource(R.string.photo_message)
    val model = url?.let { ImageRequest.Builder(context).data(it).memoryCacheKey(path).diskCacheKey(path).build() }
    if (failed || model == null) {
        Box(Modifier.size(size).background(MaterialTheme.colorScheme.surface).testTag("chat_photo"),
            contentAlignment = Alignment.Center) {
            if (failed) TextButton(onClick = { retry++ }) { Text(stringResource(R.string.photo_open_error)) }
            else CircularProgressIndicator()
        }
    } else {
        SubcomposeAsyncImage(model = model, contentDescription = description, contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clickable { open = true }.testTag("chat_photo"),
            loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
            error = { TextButton(onClick = { url = null; retry++ }) { Text(stringResource(R.string.photo_open_error)) } })
    }
    if (open && model != null) Dialog(onDismissRequest = { open = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("chat_photo_viewer")) {
            SubcomposeAsyncImage(model = model, contentDescription = description, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
                error = { Text(stringResource(R.string.photo_open_error), color = Color.White) })
            TextButton(onClick = { open = false }, modifier = Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp)) {
                Text(stringResource(R.string.photo_close), color = Color.White)
            }
        }
    }
}

/**
 * A confirmed private video: tapping asks for a fresh 10-minute signed URL and plays
 * the stored MP4 full screen with Media3. Reopening the chat always works because the
 * link is requested again; nothing is downloaded to public storage.
 */
@Composable
internal fun ChatVideoBubble(path: String, size: Long?, attachments: ChatAttachments) {
    var open by remember(path) { mutableStateOf(false) }
    val context = LocalContext.current
    val description = stringResource(R.string.video_message)
    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.small,
        modifier = Modifier.size(220.dp, 124.dp).clickable { open = true }.testTag("chat_video")
            .semantics { contentDescription = description }) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("▶", style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.video_play))
            size?.let { Text(Formatter.formatShortFileSize(context, it), style = MaterialTheme.typography.labelSmall) }
        }
    }
    if (open) Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("chat_video_player")) {
            ChatVideoPlayer(path, attachments)
            TextButton(onClick = { open = false }, modifier = Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp)) {
                Text(stringResource(R.string.photo_close), color = Color.White)
            }
        }
    }
}

@Composable
private fun BoxScope.ChatVideoPlayer(path: String, attachments: ChatAttachments) {
    var url by remember(path) { mutableStateOf<String?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    var retry by remember(path) { mutableIntStateOf(0) }
    LaunchedEffect(path, retry) {
        failed = false
        url = null
        try { url = attachments.url(path) }
        catch (error: Exception) {
            if (error is CancellationException) throw error
            failed = true
        }
    }
    val current = url
    if (failed) {
        TextButton(onClick = { retry++ }, modifier = Modifier.align(Alignment.Center).testTag("chat_video_error")) {
            Text(stringResource(R.string.video_open_error), color = Color.White)
        }
    } else if (current == null) {
        CircularProgressIndicator(Modifier.align(Alignment.Center))
    } else {
        val context = LocalContext.current
        val player = remember(current) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(current))
                prepare()
                playWhenReady = true
            }
        }
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { failed = true }
            }
            player.addListener(listener)
            onDispose { player.removeListener(listener); player.release() }
        }
        AndroidView(factory = { PlayerView(it).apply { this.player = player } },
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing))
    }
}
