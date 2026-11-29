package es.teloarreglo.avelino

import es.teloarreglo.appointments.AppointmentException
import es.teloarreglo.appointments.AppointmentFailure
import es.teloarreglo.appointments.AppointmentRequest
import es.teloarreglo.appointments.Appointments
import es.teloarreglo.chat.AttachmentKind
import es.teloarreglo.chat.AttachmentProgress
import es.teloarreglo.chat.Chat
import es.teloarreglo.chat.ChatAttachments
import es.teloarreglo.chat.Conversation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/**
 * The calls that already exist (#99): open the conversation (idempotent), request the appointment, send a photo as a
 * chat attachment; plus reading the Consulta's photo and, to recognise requests sent earlier, the client's
 * conversations and the request ids in one. [ChannelsOf] wires them to the app's clients.
 */
interface RequestChannels {
    suspend fun open(profileId: String): Conversation
    suspend fun request(conversationId: String, requestId: String, request: AppointmentRequest)
    suspend fun sendPhoto(conversationId: String, requestId: String, mime: String, bytes: ByteArray)
    suspend fun photo(path: String): ByteArray
    suspend fun conversations(): List<Conversation>
    suspend fun requestIds(conversationId: String): List<String>
}

/** The single draft the client reviews (#99): one problem, date, slot, home and the marked photos for everyone. */
data class RequestDraft(
    val problem: String, val problemType: String?, val start: Instant, val end: Instant,
    val address: String, val latitude: Double, val longitude: Double, val photoPaths: List<String>,
)

data class Recipient(val profileId: String, val name: String)

sealed interface RequestStatus {
    data object Sending : RequestStatus
    data class Sent(val conversationId: String, val photos: Int) : RequestStatus
    /** [requestSent]: only photos are missing. [failure]: the server refused the request; null when uncertain. */
    data class Failed(val requestSent: Boolean, val failure: AppointmentFailure?, val offline: Boolean) : RequestStatus
}

data class RequestItem(val recipient: Recipient, val status: RequestStatus, val conversation: Conversation? = null)

data class RequestsState(
    val consultationId: String? = null,
    val items: List<RequestItem> = emptyList(),
    /** Professionals of this Consulta with a request sent before the screen was opened. */
    val earlier: Set<String> = emptySet(),
) {
    /** «Solicitud enviada»: these cannot be marked again in this Consulta. */
    val sent: Set<String> get() = earlier + items.filter { it.status is RequestStatus.Sent }.map { it.recipient.profileId }
    val sending: Boolean get() = items.any { it.status == RequestStatus.Sending }
}

private val REQUEST_NAMESPACE: UUID = UUID.fromString("6f1d3c2a-8b4e-4f0a-9c7d-2e5b1a9f3c11")

/** Name-based UUID (version 5, SHA-1), so the same input always gives the same request id. */
internal fun nameUuid(namespace: UUID, name: String): UUID {
    val digest = MessageDigest.getInstance("SHA-1").apply {
        update(java.nio.ByteBuffer.allocate(16).putLong(namespace.mostSignificantBits).putLong(namespace.leastSignificantBits).array())
        update(name.encodeToByteArray())
    }.digest()
    digest[6] = ((digest[6].toInt() and 0x0f) or 0x50).toByte()
    digest[8] = ((digest[8].toInt() and 0x3f) or 0x80).toByte()
    val buffer = java.nio.ByteBuffer.wrap(digest, 0, 16)
    return UUID(buffer.long, buffer.long)
}

/** The request id of the solicitud de cita of [consultationId] to [profileId]: a retry never duplicates it. */
fun requestKey(consultationId: String, profileId: String): String = nameUuid(REQUEST_NAMESPACE, "$consultationId/$profileId").toString()

/** The id of the chat attachment of [path] sent with the request [requestKey]. */
fun photoKey(requestKey: String, path: String): String = nameUuid(UUID.fromString(requestKey), "photo/$path").toString()

private fun mimeOf(path: String) = if (path.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"

/**
 * Sends the reviewed draft as one solicitud de cita per chosen professional (#109): conversation, then the request with
 * the tipo de problema, then the marked photos. Each professional goes on its own: a failure leaves the others alone
 * and [retry] repeats only what was missing, with the same keys.
 */
class AvelinoRequests(private val channels: RequestChannels, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(RequestsState())
    val state: StateFlow<RequestsState> = mutable.asStateFlow()

    /** What each professional already has, so a retry does not repeat it. */
    private class Progress(val draft: RequestDraft, var conversation: Conversation? = null, var requested: Boolean = false,
                           val photosSent: MutableSet<String> = mutableSetOf())
    private val progress = mutableMapOf<String, Progress>()

    fun send(consultationId: String, draft: RequestDraft, recipients: List<Recipient>) {
        forConsultation(consultationId)
        val fresh = recipients.filter { it.profileId !in state.value.sent && progress[it.profileId] == null }
        fresh.forEach { progress[it.profileId] = Progress(draft) }
        mutable.update { s -> s.copy(items = s.items + fresh.map { RequestItem(it, RequestStatus.Sending) }) }
        fresh.forEach { run(consultationId, it.profileId) }
    }

    fun retry(profileId: String) {
        val consultationId = state.value.consultationId ?: return
        val item = state.value.items.firstOrNull { it.recipient.profileId == profileId } ?: return
        if (item.status !is RequestStatus.Failed) return
        status(profileId, RequestStatus.Sending)
        run(consultationId, profileId)
    }

    /** Looks for requests of [consultationId] already sent to [profileIds] (after reopening the screen). */
    fun recall(consultationId: String?, profileIds: List<String>) {
        if (consultationId == null) { forConsultation(null); return }
        forConsultation(consultationId)
        if (profileIds.isEmpty()) return
        scope.launch {
            val found = try {
                channels.conversations().filter { it.profileId in profileIds }.filter { conversation ->
                    requestKey(consultationId, conversation.profileId) in channels.requestIds(conversation.id)
                }.map { it.profileId }.toSet()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { emptySet() }
            mutable.update { if (it.consultationId == consultationId) it.copy(earlier = it.earlier + found) else it }
        }
    }

    /** Another Consulta starts from nothing. */
    private fun forConsultation(consultationId: String?) {
        if (state.value.consultationId == consultationId) return
        progress.clear()
        mutable.value = RequestsState(consultationId)
    }

    private fun run(consultationId: String, profileId: String) = scope.launch {
        val p = progress.getValue(profileId)
        val key = requestKey(consultationId, profileId)
        try {
            val conversation = p.conversation ?: channels.open(profileId).also { p.conversation = it }
            mutable.update { s -> s.copy(items = s.items.map { if (it.recipient.profileId == profileId) it.copy(conversation = conversation) else it }) }
            if (!p.requested) {
                channels.request(conversation.id, key, AppointmentRequest(p.draft.problem, p.draft.start, p.draft.end,
                    p.draft.address, p.draft.latitude, p.draft.longitude, p.draft.problemType))
                p.requested = true
            }
            // After the request, so no photo is left loose in the chat if the server refuses it (#99).
            for (path in p.draft.photoPaths) {
                if (path in p.photosSent) continue
                channels.sendPhoto(conversation.id, photoKey(key, path), mimeOf(path), channels.photo(path))
                p.photosSent += path
            }
            status(profileId, RequestStatus.Sent(conversation.id, p.photosSent.size))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            val failure = (e as? AppointmentException)?.failure
            status(profileId, RequestStatus.Failed(p.requested, failure,
                offline = e is IOException || e.cause is IOException))
        }
    }

    private fun status(profileId: String, status: RequestStatus) = mutable.update { s ->
        s.copy(items = s.items.map { if (it.recipient.profileId == profileId) it.copy(status = status) else it })
    }
}

/** The production wiring of [RequestChannels]. [cachedPhoto]: the bytes still on the device; otherwise downloaded. */
class ChannelsOf(
    private val chat: Chat, private val appointments: Appointments, private val attachments: ChatAttachments,
    private val avelino: Avelino, private val cachedPhoto: (String) -> ByteArray?,
) : RequestChannels {
    override suspend fun open(profileId: String) = chat.open(profileId)
    override suspend fun request(conversationId: String, requestId: String, request: AppointmentRequest) {
        appointments.request(conversationId, requestId, request)
    }
    override suspend fun sendPhoto(conversationId: String, requestId: String, mime: String, bytes: ByteArray) {
        attachments.send(conversationId, requestId, AttachmentKind.PHOTO, mime, bytes)
            .filterIsInstance<AttachmentProgress.Sent>().first()
    }
    override suspend fun photo(path: String): ByteArray = cachedPhoto(path) ?: download(avelino.photoUrl(path))

    /** The Consulta's photo through its signed URL; an HTTP error is a failure, never bytes to send. */
    private suspend fun download(url: String): ByteArray = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        connection.connectTimeout = 15_000; connection.readTimeout = 30_000
        try {
            if (connection.responseCode !in 200..299) throw IOException("photo download: HTTP ${connection.responseCode}")
            connection.inputStream.use { it.readBytes() }
        } finally { connection.disconnect() }
    }
    override suspend fun conversations() = chat.conversations()
    override suspend fun requestIds(conversationId: String) = appointments.list(conversationId).map { it.requestId }
}
