package es.teloarreglo.avelino

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import java.io.IOException

/**
 * Avelino (#103): the client's consultant. Each turn of the open Consulta goes through the Edge Function `avelino`
 * (#107); reading the open Consulta, the daily quota and closing it go through RPCs (#105); photos are uploaded to the
 * private bucket `avelino-photos` before the message that carries them.
 */

/** Phases of a turn, as the server names them. */
@Serializable
enum class AvelinoPhase {
    @SerialName("saludo") SALUDO,
    @SerialName("aclarando") ACLARANDO,
    @SerialName("recomendando") RECOMENDANDO,
    @SerialName("fecha") FECHA,
    @SerialName("preparada") PREPARADA,
    @SerialName("sin_resultados") SIN_RESULTADOS,
    @SerialName("fuera_de_oficio") FUERA_DE_OFICIO,
    @SerialName("derivada") DERIVADA,
}

@Serializable
enum class AvelinoSlot(val wire: String) { @SerialName("manana") MANANA("manana"), @SerialName("tarde") TARDE("tarde") }

/** One of the (up to 3) profiles of a Recomendación, with the data its motive is built from. */
@Serializable
data class AvelinoRecommended(
    val ref: String,
    @SerialName("profile_id") val profileId: String,
    val name: String,
    val rating: Double? = null,
    @SerialName("review_count") val reviewCount: Int = 0,
    /** Experiencia en el problema: closed appointments of this tipo de problema. */
    val experience: Int = 0,
    @SerialName("distance_band_m") val distanceBandM: Int? = null,
    @SerialName("in_zone") val inZone: Boolean = true,
    @SerialName("response_band") val responseBand: String? = null,
)

/** The solicitud de cita Avelino prepares (phases `fecha` and `preparada`); the client always sends it. */
@Serializable
data class AvelinoRequest(
    val problem: String,
    @SerialName("problem_type") val problemType: String? = null,
    val date: String? = null,
    val slot: AvelinoSlot? = null,
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    @SerialName("profile_ids") val profileIds: List<String> = emptyList(),
)

/** What the app shows for a turn. [safety], when present, goes highlighted above [message]. */
@Serializable
data class AvelinoView(
    val message: String,
    val safety: String? = null,
    val phase: AvelinoPhase,
    @SerialName("problem_type") val problemType: String? = null,
    @SerialName("relaxed_min_rating") val relaxedMinRating: Boolean = false,
    val request: AvelinoRequest? = null,
    /** Trade of the diagnosis, to open the Búsqueda with it. */
    val trade: String? = null,
    val recommended: List<AvelinoRecommended>? = null,
)

/** 200 of the Edge Function. [remaining]: messages left today; the other two: what is left in the Consulta. */
@Serializable
data class AvelinoReply(
    @SerialName("consultation_id") val consultationId: String,
    val seq: Int,
    val simulated: Boolean = false,
    val remaining: Int,
    @SerialName("messages_remaining") val messagesRemaining: Int,
    @SerialName("photos_remaining") val photosRemaining: Int,
    val view: AvelinoView,
)

/** What the client sends in a turn: a message, or one of the buttons (which never open a Consulta). */
sealed interface AvelinoInput {
    data class Message(val text: String, val photos: List<String> = emptyList()) : AvelinoInput
    data class Choose(val refs: List<String>) : AvelinoInput
    data class SetDate(val date: String, val slot: AvelinoSlot) : AvelinoInput
    /** «Ninguno me convence». */
    data class Reject(val text: String? = null) : AvelinoInput
}

internal fun AvelinoInput.toJson(): JsonObject = buildJsonObject {
    when (val input = this@toJson) {
        is AvelinoInput.Message -> {
            put("type", "mensaje"); put("text", input.text)
            if (input.photos.isNotEmpty()) putJsonArray("photos") { input.photos.forEach { add(it) } }
        }
        is AvelinoInput.Choose -> { put("type", "elegir"); putJsonArray("refs") { input.refs.forEach { add(it) } } }
        is AvelinoInput.SetDate -> { put("type", "fijar_cita"); put("fecha", input.date); put("franja", input.slot.wire) }
        is AvelinoInput.Reject -> { put("type", "rechazar"); input.text?.let { put("text", it) } }
    }
}

/**
 * ACCESS: no session. HOME_REQUIRED: the account has no home. DAILY_LIMIT and CONSULTATION_FULL: 429 with [AvelinoLimit]
 * (choosing, the date and sending still work). BUSY: another turn is in progress (reload the Consulta). CLOSED: the
 * Consulta the app holds was closed (or the prompt changed): reload. OTHER_OPEN: another Consulta is open: reload.
 * PHOTO_LIMIT: 3 photos already in the Consulta. PHOTO_REJECTED: a photo is invalid or was already used: upload it
 * again under a new name. REJECTED: the server refused the input (out of phase, invalid).
 */
enum class AvelinoFailure {
    ACCESS, HOME_REQUIRED, DAILY_LIMIT, CONSULTATION_FULL, BUSY, CLOSED, OTHER_OPEN, PHOTO_LIMIT, PHOTO_REJECTED, REJECTED,
    NETWORK, SERVICE,
}

/** What is left when a message hits a limit; [resetsAt] is when the client can write again today's messages. */
data class AvelinoLimit(
    val consultationId: String?, val remaining: Int, val messagesRemaining: Int?, val photosRemaining: Int?,
    val resetsAt: java.time.Instant?,
)

class AvelinoException(val failure: AvelinoFailure, cause: Throwable? = null, val limit: AvelinoLimit? = null) :
    Exception(failure.name, cause)

@Serializable
private data class AvelinoError(
    val error: String? = null,
    @SerialName("consultation_id") val consultationId: String? = null,
    val remaining: Int? = null,
    @SerialName("messages_remaining") val messagesRemaining: Int? = null,
    @SerialName("photos_remaining") val photosRemaining: Int? = null,
    @SerialName("resets_at") val resetsAt: String? = null,
)

internal fun avelinoFailure(status: Int, body: String): AvelinoException {
    val error = runCatching { avelinoJson.decodeFromString<AvelinoError>(body) }.getOrNull()
    val failure = when (error?.error) {
        "avelino_daily_limit" -> AvelinoFailure.DAILY_LIMIT
        "avelino_consultation_full" -> AvelinoFailure.CONSULTATION_FULL
        "avelino_busy" -> AvelinoFailure.BUSY
        "home_required" -> AvelinoFailure.HOME_REQUIRED
        "avelino_consultation_closed", "avelino_prompt_changed", "avelino_consultation_required" -> AvelinoFailure.CLOSED
        "avelino_consultation_open" -> AvelinoFailure.OTHER_OPEN
        "avelino_photo_limit" -> AvelinoFailure.PHOTO_LIMIT
        "avelino_photo_reused", "invalid_photo" -> AvelinoFailure.PHOTO_REJECTED
        else -> when (status) {
            401, 403 -> AvelinoFailure.ACCESS
            400 -> AvelinoFailure.REJECTED
            else -> AvelinoFailure.SERVICE
        }
    }
    val limit = if (status == 429 && error != null) AvelinoLimit(error.consultationId, error.remaining ?: 0,
        error.messagesRemaining, error.photosRemaining,
        error.resetsAt?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }) else null
    return AvelinoException(failure, limit = limit)
}

/**
 * A stored turn of the open Consulta, as `avelino_consultation()` returns it, with what the screen shows again on
 * reload (safety advice, trade for the Búsqueda, tipo de problema and relaxed minimum rating; null/false in older turns).
 */
@Serializable
data class AvelinoTurn(
    val seq: Int,
    @SerialName("client_text") val clientText: String? = null,
    @SerialName("photo_paths") val photoPaths: List<String> = emptyList(),
    val reply: String,
    val phase: AvelinoPhase,
    val recommendations: List<AvelinoRecommended>? = null,
    val request: AvelinoRequest? = null,
    val simulated: Boolean = false,
    val safety: String? = null,
    val trade: String? = null,
    @SerialName("problem_type") val problemType: String? = null,
    @SerialName("relaxed_min_rating") val relaxedMinRating: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class AvelinoConsultation(
    val id: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("messages_remaining") val messagesRemaining: Int,
    @SerialName("photos_remaining") val photosRemaining: Int,
    val turns: List<AvelinoTurn> = emptyList(),
)

@Serializable
data class AvelinoQuota(val used: Int = 0, val limit: Int, val remaining: Int, @SerialName("resets_at") val resetsAt: String? = null) {
    val resetsAtInstant: java.time.Instant? get() = resetsAt?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
}

/** `avelino_consultation()`: null when there is no open Consulta. */
fun parseConsultation(text: String): AvelinoConsultation? =
    text.trim().takeIf { it.isNotEmpty() && it != "null" }?.let { raw ->
        avelinoJson.decodeFromString<AvelinoConsultation>(raw).let { c -> c.copy(turns = c.turns.sortedBy { it.seq }) }
    }

fun parseQuota(text: String): AvelinoQuota = avelinoJson.decodeFromString(text)

interface Avelino {
    /** One turn of the Consulta [consultationId] (null: the open one, created by a message). */
    suspend fun send(consultationId: String?, input: AvelinoInput): AvelinoReply
    /** The open Consulta with its turns, or null. */
    suspend fun consultation(): AvelinoConsultation?
    suspend fun quota(): AvelinoQuota
    /** «Nueva consulta»: closes the open one; the next message opens another. */
    suspend fun close()
    /**
     * Uploads a prepared JPEG for the Consulta [consultationId] under the name [photoId] and returns its storage path
     * (sent with the message). The same id always gives the same path, so a retry never stores a second copy.
     */
    suspend fun uploadPhoto(consultationId: String, photoId: String, jpeg: ByteArray): String
    /** A short signed URL to show a photo of the Consulta. */
    suspend fun photoUrl(path: String): String
}

/** The Supabase side of Avelino (RPCs and the private bucket), kept apart so the HTTP part is testable. */
interface AvelinoStore {
    suspend fun userId(): String?
    /** Raw JSON result of a parameterless RPC. */
    suspend fun rpc(name: String): String
    /** Never overwrites; an object already stored at [path] (a lost response) counts as uploaded. */
    suspend fun upload(path: String, bytes: ByteArray, contentType: String)
    suspend fun signedUrl(path: String): String
}

internal val avelinoJson = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

/** HTTP part of Avelino; [token] is the client's current access token (null when signed out). */
class HttpAvelino(
    supabaseUrl: String,
    private val publishableKey: String,
    private val http: HttpClient,
    private val token: suspend () -> String?,
    private val store: AvelinoStore? = null,
) : Avelino {
    private fun store() = store ?: throw AvelinoException(AvelinoFailure.SERVICE)

    override suspend fun consultation(): AvelinoConsultation? = decoded { parseConsultation(store().rpc("avelino_consultation")) }
    override suspend fun quota(): AvelinoQuota = decoded { parseQuota(store().rpc("avelino_quota")) }
    override suspend fun close() { store().rpc("close_avelino_consultation") }
    override suspend fun photoUrl(path: String): String = store().signedUrl(path)

    override suspend fun uploadPhoto(consultationId: String, photoId: String, jpeg: ByteArray): String {
        val uid = store().userId() ?: throw AvelinoException(AvelinoFailure.ACCESS)
        val path = "${uid.lowercase()}/${consultationId.lowercase()}/${photoId.lowercase()}.jpg"
        store().upload(path, jpeg, "image/jpeg")
        return path
    }

    private inline fun <T> decoded(block: () -> T): T = try { block() } catch (e: AvelinoException) { throw e }
        catch (e: CancellationException) { throw e } catch (e: kotlinx.serialization.SerializationException) {
            throw AvelinoException(AvelinoFailure.SERVICE, e)
        } catch (e: IllegalArgumentException) { throw AvelinoException(AvelinoFailure.SERVICE, e) }

    private val endpoint = supabaseUrl.trimEnd('/') + "/functions/v1/avelino"

    override suspend fun send(consultationId: String?, input: AvelinoInput): AvelinoReply {
        val session = token() ?: throw AvelinoException(AvelinoFailure.ACCESS)
        val body = buildJsonObject {
            consultationId?.let { put("consultation_id", it) }
            put("input", input.toJson())
        }.toString()
        val response = try {
            http.post(endpoint) {
                header("apikey", publishableKey)
                header(HttpHeaders.Authorization, "Bearer $session")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        } catch (e: CancellationException) { throw e } catch (e: IOException) {
            throw AvelinoException(AvelinoFailure.NETWORK, e)
        } catch (e: Exception) { throw AvelinoException(AvelinoFailure.SERVICE, e) }
        val text = try { response.bodyAsText() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            throw AvelinoException(AvelinoFailure.NETWORK, e)
        }
        return when (response.status.value) {
            200 -> runCatching { avelinoJson.decodeFromString<AvelinoReply>(text) }
                .getOrElse { throw AvelinoException(AvelinoFailure.SERVICE, it) }
            else -> throw avelinoFailure(response.status.value, text)
        }
    }
}
