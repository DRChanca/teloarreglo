package es.teloarreglo.avelino

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

const val AVELINO_MAX_PHOTOS = 3
const val AVELINO_MAX_MESSAGES = 20
const val AVELINO_MAX_TEXT = 2000

/** A photo in the composer, prepared on the device; [path] once uploaded, so a retry never uploads it twice. */
class ComposerPhoto(val id: String, val jpeg: ByteArray, val path: String? = null)

/**
 * One exchange of the thread: what the client sent and Avelino's reply. [safety] and [trade] only come with a live
 * reply (the stored turns do not keep them).
 */
data class ConsultaTurn(
    val seq: Int,
    val clientText: String?,
    val photoPaths: List<String>,
    val reply: String,
    val phase: AvelinoPhase,
    val recommended: List<AvelinoRecommended>? = null,
    val request: AvelinoRequest? = null,
    val simulated: Boolean = false,
    val safety: String? = null,
    val trade: String? = null,
    val relaxedMinRating: Boolean = false,
    /** Tipo de problema of the search, for the experience line of the cards; only with a live reply. */
    val problemType: String? = null,
)

/** The client's message while Avelino answers, shown as their bubble. */
data class SendingMessage(val text: String, val photoCount: Int)

/** Something to tell after an action; the daily limit and the full Consulta are states, not notices. */
sealed interface ConsultaNotice {
    /** Another turn was in progress; the Consulta was reloaded and the message is still in the composer. */
    data object Busy : ConsultaNotice
    /** The Consulta the screen held was closed; it was reloaded. */
    data object Closed : ConsultaNotice
    /** Another Consulta was open (another device); it was loaded. */
    data object OtherOpen : ConsultaNotice
    data object HomeRequired : ConsultaNotice
    data object PhotoLimit : ConsultaNotice
    data object PhotoUnsupported : ConsultaNotice
    data object Rejected : ConsultaNotice
    data object Access : ConsultaNotice
    /** Not done; «Reintentar» ([ConsultaSession.retry]) does it again. [offline]: no connection rather than a server error. */
    data class SendFailed(val offline: Boolean) : ConsultaNotice
    data object LoadFailed : ConsultaNotice
}

data class ConsultaState(
    val loading: Boolean = true,
    val consultationId: String? = null,
    /** Id chosen by the app for a new Consulta, so its photos can be uploaded before the first message. */
    val newId: String? = null,
    val turns: List<ConsultaTurn> = emptyList(),
    /** Messages left today; null until known. */
    val remainingToday: Int? = null,
    /** When today's messages come back. */
    val resetsAt: Instant? = null,
    val messagesRemaining: Int = AVELINO_MAX_MESSAGES,
    val photosRemaining: Int = AVELINO_MAX_PHOTOS,
    val draft: String = "",
    val photos: List<ComposerPhoto> = emptyList(),
    val preparingPhotos: Int = 0,
    val sending: SendingMessage? = null,
    /** «Avelino está escribiendo…»: a turn (message or button) is in flight. */
    val waiting: Boolean = false,
    val notice: ConsultaNotice? = null,
    /** Refs of the recommended cards the client has marked (#109). */
    val marked: Set<String> = emptySet(),
    /** The review of the prepared request is open over the thread. */
    val reviewing: Boolean = false,
) {
    /** The cards to choose from: the recommended of the last turn while Avelino waits for a choice. */
    val choosing: List<AvelinoRecommended>? get() = turns.lastOrNull()
        ?.takeIf { it.phase == AvelinoPhase.RECOMENDANDO }?.recommended?.takeIf { it.isNotEmpty() }?.take(3)
    /** The request waiting for a date and slot (phase `fecha`). */
    val dating: AvelinoRequest? get() = turns.lastOrNull()?.takeIf { it.phase == AvelinoPhase.FECHA }?.request
    /** The request ready to review and send: date, slot and hours fixed by the server. */
    val prepared: AvelinoRequest? get() = turns.lastOrNull { it.request != null }?.request
        ?.takeIf { it.date != null && it.slot != null && it.startTime != null && it.endTime != null }
    /** The chosen professionals of the latest request, with the data of their cards. */
    val chosen: List<AvelinoRecommended> get() {
        val ids = (turns.lastOrNull { it.request != null }?.request?.profileIds).orEmpty()
        val known = turns.flatMap { it.recommended.orEmpty() }.associateBy { it.profileId }
        return ids.mapNotNull { known[it] }
    }
    /** Every photo the client sent to Avelino in this Consulta (at most 3). */
    val consultaPhotos: List<String> get() = turns.flatMap { it.photoPaths }.distinct()
    val dailyLimitReached: Boolean get() = remainingToday == 0
    /** 20 messages in this Consulta: only «Nueva consulta» lets the client write again. */
    val full: Boolean get() = consultationId != null && messagesRemaining <= 0
    private val canWrite: Boolean get() = !loading && !waiting && !full && !dailyLimitReached
    val canAttach: Boolean get() = canWrite && photos.size + preparingPhotos < photosRemaining
    val canSend: Boolean get() = canWrite && preparingPhotos == 0 && (draft.isNotBlank() || photos.isNotEmpty())
    /** «Fotos: n/3»: those already in the Consulta plus those in the composer. */
    val photosUsed: Int get() = AVELINO_MAX_PHOTOS - photosRemaining + photos.size + preparingPhotos
    /** The trade to open the Búsqueda with: the last diagnosis, or the tipo de problema of the prepared request. */
    val searchTrade: String? get() = turns.lastOrNull()?.let { turn ->
        turn.trade ?: (turn.request ?: turns.lastOrNull { it.request != null }?.request)?.problemType?.substringBefore('.')
    }
    /** Phases whose way out is the Búsqueda (and the daily limit, to search meanwhile). */
    val offersSearch: Boolean get() = dailyLimitReached ||
        turns.lastOrNull()?.phase.let { it == AvelinoPhase.DERIVADA || it == AvelinoPhase.SIN_RESULTADOS }
}

private fun AvelinoTurn.toTurn() = ConsultaTurn(seq, clientText, photoPaths, reply, phase, recommendations, request, simulated)

/**
 * State of the screen of the Consulta (#108). Holds the composer, uploads the photos to the Consulta before the message,
 * sends turns through [avelino] and turns each failure into what the screen can do about it. [act] is for the buttons
 * of the recommended and the date (#109).
 */
class ConsultaSession(
    private val avelino: Avelino,
    private val scope: CoroutineScope,
    /** Id for a new Consulta. */
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** Name of each photo in storage, kept across retries. */
    private val photoId: () -> String = { UUID.randomUUID().toString() },
) {
    private val mutable = MutableStateFlow(ConsultaState())
    val state: StateFlow<ConsultaState> = mutable.asStateFlow()
    /** What «Reintentar» repeats: the last action that failed for lack of connection or a server error. */
    private var lastAction: (() -> Unit)? = null
    /** The photos sent in this session, by their path in the Consulta, so the requests need not download them. */
    private val sentPhotos = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    fun cachedPhoto(path: String): ByteArray? = sentPhotos[path]

    fun load() {
        lastAction = ::load
        mutable.update { it.copy(loading = true, notice = it.notice.takeUnless { n -> n == ConsultaNotice.LoadFailed }) }
        scope.launch {
            try { reload() } catch (e: CancellationException) { throw e } catch (_: Exception) {
                mutable.update { it.copy(loading = false, notice = ConsultaNotice.LoadFailed) }
            }
        }
    }

    private suspend fun reload() {
        val quota = scope.async { runCatching { avelino.quota() }.getOrNull() }
        val open = avelino.consultation()
        val q = quota.await()
        mutable.update { s ->
            val sameConsulta = open != null && open.id == s.consultationId
            s.copy(loading = false, consultationId = open?.id,
                newId = if (open == null) s.newId else null,
                turns = open?.turns?.map { stored ->
                    // A live reply keeps its safety advice and trade, which are not stored.
                    s.turns.firstOrNull { sameConsulta && it.seq == stored.seq } ?: stored.toTurn()
                } ?: emptyList(),
                messagesRemaining = open?.messagesRemaining ?: AVELINO_MAX_MESSAGES,
                photosRemaining = open?.photosRemaining ?: AVELINO_MAX_PHOTOS,
                remainingToday = q?.remaining ?: s.remainingToday,
                resetsAt = q?.resetsAtInstant ?: s.resetsAt,
                // Photos uploaded for another Consulta must be uploaded again.
                photos = if (uploadsStillValid(open, s)) s.photos else s.photos.map { ComposerPhoto(photoId(), it.jpeg) })
        }
    }

    /** Uploaded photos belong to the Consulta the screen held (or to the new id while none is open). */
    private fun uploadsStillValid(open: AvelinoConsultation?, s: ConsultaState): Boolean =
        if (open == null) s.consultationId == null else open.id == s.consultationId

    fun edit(text: String) = mutable.update { it.copy(draft = text.take(AVELINO_MAX_TEXT)) }

    /** Adds a photo once [prepare] (resize, JPEG, no EXIF) is done; at most what is left in the Consulta. */
    fun attach(prepare: suspend () -> ByteArray) {
        if (!state.value.canAttach) return
        mutable.update { it.copy(preparingPhotos = it.preparingPhotos + 1, notice = null) }
        scope.launch {
            val jpeg = try { prepare() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            mutable.update {
                if (jpeg == null) it.copy(preparingPhotos = it.preparingPhotos - 1, notice = ConsultaNotice.PhotoUnsupported)
                else it.copy(preparingPhotos = it.preparingPhotos - 1, photos = it.photos + ComposerPhoto(photoId(), jpeg))
            }
        }
    }

    fun remove(photoId: String) = mutable.update { s -> s.copy(photos = s.photos.filterNot { it.id == photoId }) }

    fun dismissNotice() = mutable.update { it.copy(notice = null) }

    /** «Reintentar»: repeats the failed load, message, button or «Nueva consulta». */
    fun retry() { lastAction?.invoke() }

    /** Sends the composer: photos first (to the open Consulta, or to a new id), then the message. */
    fun send() {
        val start = state.value
        if (!start.canSend) return
        val text = start.draft.trim()
        lastAction = ::send
        mutable.update { it.copy(waiting = true, sending = SendingMessage(text, it.photos.size), draft = "", notice = null) }
        scope.launch {
            try {
                val id = start.consultationId ?: start.newId ?: newId().also { id -> mutable.update { it.copy(newId = id) } }
                val paths = mutableListOf<String>()
                for (photo in start.photos) {
                    val path = photo.path ?: avelino.uploadPhoto(id, photo.id, photo.jpeg).also { uploaded ->
                        sentPhotos[uploaded] = photo.jpeg
                        mutable.update { s -> s.copy(photos = s.photos.map { if (it.id == photo.id) ComposerPhoto(it.id, it.jpeg, uploaded) else it }) }
                    }
                    paths += path
                }
                val consultationId = if (start.consultationId == null && paths.isEmpty()) null else id
                replied(avelino.send(consultationId, AvelinoInput.Message(text, paths)), text, paths)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                failed(e, restoreDraft = text)
            }
        }
    }

    /** A button of the thread (choose, date, «Ninguno me convence»); works also with the daily limit or a full Consulta. */
    fun act(input: AvelinoInput, clientText: String? = null) {
        if (state.value.waiting || state.value.loading) return
        lastAction = { act(input, clientText) }
        mutable.update { it.copy(waiting = true, notice = null) }
        scope.launch {
            try {
                val reply = avelino.send(state.value.consultationId, input)
                replied(reply, clientText, emptyList())
                // The date fixed: the request is ready, so the review opens (#101).
                if (input is AvelinoInput.SetDate && reply.view.phase == AvelinoPhase.PREPARADA) openReview()
            }
            catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e, restoreDraft = null) }
        }
    }

    /** Marks or unmarks one of the cards being chosen from. */
    fun toggle(ref: String) = mutable.update { s ->
        if (s.choosing?.any { it.ref == ref } != true) s
        else s.copy(marked = if (ref in s.marked) s.marked - ref else s.marked + ref)
    }

    /** «Elegir marcados (n)», with the client's bubble [clientText]; nothing without a marked card. */
    fun chooseMarked(clientText: String) {
        val s = state.value
        val refs = s.choosing.orEmpty().map { it.ref }.filter { it in s.marked }
        if (refs.isEmpty()) return
        act(AvelinoInput.Choose(refs), clientText)
    }

    fun openReview() = mutable.update { if (it.prepared != null) it.copy(reviewing = true) else it }
    fun closeReview() = mutable.update { it.copy(reviewing = false) }

    /** «Nueva consulta», after the confirmation: closes the open one and starts empty. */
    fun startNew() {
        if (state.value.waiting) return
        lastAction = ::startNew
        mutable.update { it.copy(loading = true, notice = null) }
        scope.launch {
            try {
                avelino.close()
                // What the client was writing stays; photos uploaded for the closed Consulta are uploaded again.
                mutable.update { ConsultaState(loading = false, remainingToday = it.remainingToday, resetsAt = it.resetsAt,
                    draft = it.draft, photos = it.photos.map { p -> ComposerPhoto(photoId(), p.jpeg) }) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                mutable.update { it.copy(loading = false, notice = ConsultaNotice.SendFailed(offline = (e as? AvelinoException)?.failure == AvelinoFailure.NETWORK)) }
            }
        }
    }

    private fun replied(reply: AvelinoReply, clientText: String?, paths: List<String>) = mutable.update { s ->
        val view = reply.view
        s.copy(waiting = false, sending = null, consultationId = reply.consultationId, newId = null,
            marked = if (view.recommended != null || s.choosing != null) emptySet() else s.marked,
            photos = if (paths.isEmpty()) s.photos else emptyList(),
            remainingToday = reply.remaining, messagesRemaining = reply.messagesRemaining, photosRemaining = reply.photosRemaining,
            turns = s.turns + ConsultaTurn(reply.seq, clientText, paths, view.message, view.phase, view.recommended, view.request,
                reply.simulated, view.safety, view.trade, view.relaxedMinRating, view.problemType))
    }

    private suspend fun failed(error: Exception, restoreDraft: String?) {
        val failure = (error as? AvelinoException)?.failure ?: AvelinoFailure.SERVICE
        val limit = (error as? AvelinoException)?.limit
        mutable.update { s ->
            val back = s.copy(waiting = false, sending = null,
                draft = if (restoreDraft != null && s.draft.isEmpty()) restoreDraft else s.draft)
            when (failure) {
                AvelinoFailure.DAILY_LIMIT -> back.copy(remainingToday = 0, resetsAt = limit?.resetsAt ?: s.resetsAt,
                    messagesRemaining = limit?.messagesRemaining ?: s.messagesRemaining,
                    photosRemaining = limit?.photosRemaining ?: s.photosRemaining)
                AvelinoFailure.CONSULTATION_FULL -> back.copy(messagesRemaining = 0,
                    consultationId = limit?.consultationId ?: s.consultationId ?: s.newId,
                    remainingToday = limit?.remaining ?: s.remainingToday, resetsAt = limit?.resetsAt ?: s.resetsAt)
                AvelinoFailure.BUSY -> back.copy(notice = ConsultaNotice.Busy)
                AvelinoFailure.CLOSED -> back.copy(notice = ConsultaNotice.Closed)
                AvelinoFailure.OTHER_OPEN -> back.copy(notice = ConsultaNotice.OtherOpen)
                // A new name for each photo, so they are uploaded again and not taken as reused.
                AvelinoFailure.PHOTO_REJECTED -> back.copy(notice = ConsultaNotice.Rejected,
                    photos = s.photos.map { ComposerPhoto(photoId(), it.jpeg) })
                AvelinoFailure.HOME_REQUIRED -> back.copy(notice = ConsultaNotice.HomeRequired)
                AvelinoFailure.PHOTO_LIMIT -> back.copy(notice = ConsultaNotice.PhotoLimit)
                AvelinoFailure.REJECTED -> back.copy(notice = ConsultaNotice.Rejected)
                AvelinoFailure.ACCESS -> back.copy(notice = ConsultaNotice.Access)
                AvelinoFailure.NETWORK, AvelinoFailure.SERVICE ->
                    back.copy(notice = ConsultaNotice.SendFailed(offline = failure == AvelinoFailure.NETWORK))
            }
        }
        // The server knows better: another turn, another Consulta or the photos already stored.
        if (failure == AvelinoFailure.BUSY || failure == AvelinoFailure.CLOSED || failure == AvelinoFailure.OTHER_OPEN ||
            failure == AvelinoFailure.PHOTO_LIMIT) {
            runCatching { reload() }.onFailure { if (it is CancellationException) throw it }
        }
    }
}
