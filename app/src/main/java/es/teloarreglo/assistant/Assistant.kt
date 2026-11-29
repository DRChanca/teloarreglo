package es.teloarreglo.assistant

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/**
 * Asistente of Pro Asistente (#92): asks the Edge Function `assistant-draft` for a draft of a chat reply or a proposal.
 * It never sends anything: the draft goes into the editable box or the proposal form and the professional sends it.
 * Plan and the daily limit of 30 are checked on the server; `simulated` marks a draft made without Claude.
 */
@Serializable
enum class DraftKind(val wire: String) { @SerialName("message") MESSAGE("message"), @SerialName("proposal") PROPOSAL("proposal") }

@Serializable
data class ProposalFields(
    val scope: String,
    @SerialName("amount_cents") val amountCents: Int? = null,
    @SerialName("start_at") val startAt: String? = null,
    @SerialName("duration_minutes") val durationMinutes: Int = 60,
) {
    val startInstant: Instant? get() = startAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
}

@Serializable
data class AssistantDraft(
    val kind: DraftKind,
    val simulated: Boolean,
    val remaining: Int,
    val text: String? = null,
    val proposal: ProposalFields? = null,
)

@Serializable
data class AssistantQuota(val available: Boolean, val used: Int, val limit: Int, val remaining: Int)

/** ACCESS: no session. PLAN: the plan does not include the Asistente. LIMIT: 30 drafts today. */
enum class AssistantFailure { ACCESS, PLAN, LIMIT, NETWORK, SERVICE }
class AssistantException(val failure: AssistantFailure, cause: Throwable? = null) : Exception(failure.name, cause)

interface Assistant {
    suspend fun quota(): AssistantQuota
    suspend fun draft(conversationId: String, kind: DraftKind): AssistantDraft
}

private val json = Json { ignoreUnknownKeys = true }

/** HTTP part of the Asistente; [token] is the professional's current access token (null when signed out). */
class HttpAssistant(
    supabaseUrl: String,
    private val publishableKey: String,
    private val http: HttpClient,
    private val token: suspend () -> String?,
    private val quotaReader: (suspend () -> AssistantQuota)? = null,
) : Assistant {
    private val endpoint = supabaseUrl.trimEnd('/') + "/functions/v1/assistant-draft"

    override suspend fun quota(): AssistantQuota =
        quotaReader?.invoke() ?: throw AssistantException(AssistantFailure.SERVICE)

    override suspend fun draft(conversationId: String, kind: DraftKind): AssistantDraft {
        val session = token() ?: throw AssistantException(AssistantFailure.ACCESS)
        val body = buildJsonObject { put("conversation_id", conversationId); put("kind", kind.wire) }.toString()
        val response = try {
            http.post(endpoint) {
                header("apikey", publishableKey)
                header(HttpHeaders.Authorization, "Bearer $session")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        } catch (e: CancellationException) { throw e } catch (e: IOException) {
            throw AssistantException(AssistantFailure.NETWORK, e)
        } catch (e: Exception) { throw AssistantException(AssistantFailure.SERVICE, e) }
        when (response.status.value) {
            200 -> return runCatching { json.decodeFromString<AssistantDraft>(response.bodyAsText()) }
                .getOrElse { throw AssistantException(AssistantFailure.SERVICE, it) }
            401 -> throw AssistantException(AssistantFailure.ACCESS)
            403 -> throw AssistantException(AssistantFailure.PLAN)
            429 -> throw AssistantException(AssistantFailure.LIMIT)
            else -> throw AssistantException(AssistantFailure.SERVICE)
        }
    }
}

/** The quota, read from `assistant_quota` with the app's Supabase session. */
suspend fun readAssistantQuota(client: SupabaseClient): AssistantQuota = try {
    client.postgrest.rpc("assistant_quota").decodeAs()
} catch (e: RestException) {
    throw AssistantException(if (e.statusCode == 401 || e.statusCode == 403) AssistantFailure.ACCESS else AssistantFailure.SERVICE, e)
}

/** The chat box after «Borrador»: the draft replaces the text so the professional edits it; nothing is sent. */
fun composerWithDraft(current: String, draft: AssistantDraft): String =
    draft.text?.takeIf { it.isNotBlank() }?.take(4000) ?: current

/** Text values for the proposal form; null fields are left as they were. */
data class ProposalFormFill(val scope: String, val amount: String?, val date: String?, val start: String?, val minutes: String)

fun proposalFormFill(draft: AssistantDraft, zone: ZoneId): ProposalFormFill? {
    val fields = draft.proposal ?: return null
    val local = fields.startInstant?.atZone(zone)
    val amount = fields.amountCents?.let { String.format(java.util.Locale.ROOT, "%d,%02d", it / 100, it % 100) }
    return ProposalFormFill(fields.scope.take(2000), amount, local?.toLocalDate()?.toString(),
        local?.toLocalTime()?.toString()?.take(5), fields.durationMinutes.coerceIn(15, 1440).toString())
}
