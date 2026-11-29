package es.teloarreglo.notices

import es.teloarreglo.dialUri
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add

/**
 * A persisted notice (#32): the server writes one for every confirmed message, appointment event or administrative
 * decision. It is the source of truth; push only announces it. Payloads carry identifiers and kinds, never message
 * bodies or addresses. Messages of one conversation arrive grouped, with [count] unread ones.
 */
@Serializable
data class Notice(
    val id: String,
    val kind: String,
    val payload: JsonObject,
    @SerialName("created_at") val createdAt: String,
    val read: Boolean = false,
    val count: Int = 1,
) {
    val conversationId: String? get() = payload["conversation_id"]?.jsonPrimitive?.contentOrNull
    val event: String? get() = (payload["event"] ?: payload["status"])?.jsonPrimitive?.contentOrNull
}

/** What a notice is about, independent of language. Unknown future events keep a generic topic. */
enum class NoticeTopic {
    MESSAGE, REQUEST, PROPOSAL, REJECTED, CONFIRMED, CHANGE, CHANGE_DECIDED, PROFESSIONAL_NEAR, STARTED, CANCELLED, DONE,
    REMINDER, COMPLETED, INCIDENT, WARRANTY, REVIEW, APPOINTMENT_OTHER, PROFILE_APPROVED, PROFILE_REJECTED, CALL_CLIENT,
    VISIT_CONFIRMATION, CLIENT_CONFIRMED, OTHER,
}

/** Kind of the «Aviso para llamar» (#77): one hour before a confirmed appointment, to its professional. */
const val CALL_CLIENT_KIND = "call_client"

/** Confirmación de visita (#92): «¿Estarás en casa?» to the client, and «El cliente confirmó» to the professional. */
const val VISIT_CONFIRMATION_KIND = "visit_confirmation"
const val CLIENT_CONFIRMED_KIND = "client_confirmed"

fun topicOf(kind: String, event: String?): NoticeTopic = when (kind) {
    "message" -> NoticeTopic.MESSAGE
    CALL_CLIENT_KIND -> NoticeTopic.CALL_CLIENT
    VISIT_CONFIRMATION_KIND -> NoticeTopic.VISIT_CONFIRMATION
    CLIENT_CONFIRMED_KIND -> NoticeTopic.CLIENT_CONFIRMED
    "profile_review" -> if (event == "approved") NoticeTopic.PROFILE_APPROVED else NoticeTopic.PROFILE_REJECTED
    "appointment" -> when {
        event == "requested" -> NoticeTopic.REQUEST
        event == "proposed" -> NoticeTopic.PROPOSAL
        event == "rejected" -> NoticeTopic.REJECTED
        event == "accepted" -> NoticeTopic.CONFIRMED
        event == "change_proposed" || event == "address_correction_requested" -> NoticeTopic.CHANGE
        event == "change_accepted" || event == "change_rejected" -> NoticeTopic.CHANGE_DECIDED
        event == "professional_near" -> NoticeTopic.PROFESSIONAL_NEAR
        event == "started" -> NoticeTopic.STARTED
        event == "cancelled" -> NoticeTopic.CANCELLED
        event == "done" -> NoticeTopic.DONE
        event == "reminder" -> NoticeTopic.REMINDER
        event == "completed" -> NoticeTopic.COMPLETED
        event?.startsWith("incident") == true -> NoticeTopic.INCIDENT
        event == "warranty_resolved" -> NoticeTopic.WARRANTY
        event == "review_published" -> NoticeTopic.REVIEW
        else -> NoticeTopic.APPOINTMENT_OTHER
    }
    else -> NoticeTopic.OTHER
}

fun Notice.topic(): NoticeTopic = topicOf(kind, event)

/** Result of a warranty claim (story 11 of #90): its notice and push say how much is paid back and why. */
data class WarrantyResolution(val amountCents: Int, val reason: String)

private fun warrantyResolution(event: String?, amount: String?, reason: String?): WarrantyResolution? {
    if (event != "warranty_resolved") return null
    return WarrantyResolution(amount?.toIntOrNull() ?: return null, reason?.takeIf { it.isNotBlank() } ?: return null)
}

fun Notice.warrantyResolution(): WarrantyResolution? = warrantyResolution(event,
    payload["amount_cents"]?.jsonPrimitive?.contentOrNull, payload["reason"]?.jsonPrimitive?.contentOrNull)

fun pushWarrantyResolution(data: Map<String, String>): WarrantyResolution? =
    if (data["kind"] == "appointment") warrantyResolution(data["event"], data["amount_cents"], data["reason"]) else null

/** Where tapping a notice leads (#47): its conversation, the account for a profile review, or nowhere. */
sealed interface NoticeDestination {
    data class Conversation(val id: String) : NoticeDestination
    data object Account : NoticeDestination
}

fun Notice.destination(): NoticeDestination? =
    conversationId?.let { NoticeDestination.Conversation(it) } ?: if (kind == "profile_review") NoticeDestination.Account else null

/**
 * Where tapping a push leads, when it is not the notices list: the call notice (#77) opens its appointment, shown in
 * its conversation. The push carries identifiers only.
 */
fun pushDestination(data: Map<String, String>): NoticeDestination.Conversation? =
    callConversation(data)?.let { NoticeDestination.Conversation(it) }

/** The conversation of a call push, or null for any other push. */
private fun callConversation(data: Map<String, String>): String? =
    data["conversation_id"]?.takeIf { data["kind"] == CALL_CLIENT_KIND && it.isNotEmpty() }

/** Identifiers of the appointment a call push is about; the notification offers «Llamar» for it (#81). */
data class PushCall(val conversationId: String, val appointmentId: String)

fun pushCall(data: Map<String, String>): PushCall? {
    val conversation = callConversation(data) ?: return null
    val appointment = data["appointment_id"]?.takeIf { it.isNotEmpty() } ?: return null
    return PushCall(conversation, appointment)
}

/** What «Llamar» in the call notice (#81) does: open the dialer with [uri], or open the appointment's conversation. */
sealed interface CallNoticeAction {
    data class Dial(val uri: String) : CallNoticeAction
    data object OpenAppointment : CallNoticeAction
}

/**
 * Decides «Llamar» of the call notice (#81). The client's number is asked to [phone] now (the protected function
 * of the appointment, #79), never stored in the notice or the intent. A number that cannot be read (no network, no
 * access) counts as none.
 */
suspend fun callNoticeAction(
    conversationId: String, appointmentId: String, phone: suspend (String, String) -> String?,
): CallNoticeAction {
    val number = try { phone(conversationId, appointmentId) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    val uri = number?.let(::dialUri)
    return uri?.let { CallNoticeAction.Dial(it) } ?: CallNoticeAction.OpenAppointment
}

/** What came of opening a notice's conversation (#47): a missing conversation and an unreachable service read differently. */
enum class NoticeOpening { OPENED, NOT_FOUND, UNREACHABLE }

/**
 * Looks the notice's conversation up among the account's conversations and opens it. [load] returns null when there
 * is no chat service; a failure to load is a connection problem, not a missing conversation.
 */
suspend fun <T> openNoticeConversation(
    id: String, load: suspend () -> List<T>?, idOf: (T) -> String, open: (T) -> Unit,
): NoticeOpening {
    val conversations = try { load() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        ?: return NoticeOpening.UNREACHABLE
    val conversation = conversations.find { idOf(it) == id } ?: return NoticeOpening.NOT_FOUND
    open(conversation)
    return NoticeOpening.OPENED
}

/** Unread notices that lead nowhere: seeing them on the list is reading them. */
fun List<Notice>.readOnSight(): List<String> = filter { !it.read && it.destination() == null }.map { it.id }

interface Notices {
    suspend fun list(): List<Notice>
    suspend fun markRead(ids: List<String>)
}

/** This installation's push registration, owned by the signed-in account. */
interface PushDevices {
    suspend fun register(installationId: String, token: String, enabled: Boolean)
    suspend fun unregister(installationId: String)
}

class SupabaseNotices(private val client: SupabaseClient) : Notices, PushDevices {
    override suspend fun list(): List<Notice> = client.postgrest.rpc("my_notices").decodeList()

    override suspend fun markRead(ids: List<String>) {
        client.postgrest.rpc("mark_notices_read", buildJsonObject { putJsonArray("p_ids") { ids.forEach { add(it) } } })
    }

    override suspend fun register(installationId: String, token: String, enabled: Boolean) {
        client.postgrest.rpc("register_push_device", buildJsonObject {
            put("p_installation_id", installationId); put("p_token", token); put("p_enabled", enabled)
        })
    }

    override suspend fun unregister(installationId: String) {
        client.postgrest.rpc("unregister_push_device", buildJsonObject { put("p_installation_id", installationId) })
    }
}
