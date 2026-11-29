package es.teloarreglo.appointments

import es.teloarreglo.chat.ChatMessage
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Duration
import java.time.Instant

/**
 * Protección (#91, ADR 0003): every integrated payment carries it, paid by the client on top of the work and kept by
 * Teloarreglo in the fondo de Protección. The server computes it; the app only shows it. The client sees
 * «Trabajo + Protección = total»; the professional sees only its amount, with «El cliente paga aparte la Protección».
 */
sealed interface ProtectionBreakdown {
    data class ForClient(val workCents: Int, val protectionCents: Int, val totalCents: Int) : ProtectionBreakdown
    data class ForProfessional(val workCents: Int) : ProtectionBreakdown
}

private fun breakdown(workCents: Int, protectionCents: Int, professional: Boolean): ProtectionBreakdown =
    if (professional) ProtectionBreakdown.ForProfessional(workCents)
    else ProtectionBreakdown.ForClient(workCents, protectionCents, workCents + protectionCents)

/** What confirming this proposal with integrated payment would charge, as the server computed it. */
fun AppointmentProposal.integratedBreakdown(professional: Boolean) = breakdown(payableCents, protectionCents, professional)

/** The Protección still held for an integrated payment; null for direct payment, which carries none. */
fun AppointmentPayment.breakdown(professional: Boolean): ProtectionBreakdown? =
    if (mode != PaymentMode.INTEGRATED) null else breakdown(agreedCents, protectionHeldCents, professional)

/** How long after the close a warranty claim may be opened. */
val WARRANTY_PERIOD: Duration = Duration.ofDays(30)

@Serializable enum class WarrantyClaimStatus { @SerialName("open") OPEN, @SerialName("resolved") RESOLVED }

/** A chat message the client contributed when opening the claim, as the server copied it. */
@Serializable
data class WarrantyEvidence(
    val id: String,
    @SerialName("message_id") val messageId: String,
    @SerialName("message_body") val messageBody: String? = null,
    @SerialName("attachment_kind") val attachmentKind: String? = null,
    @SerialName("attachment_path") val attachmentPath: String? = null,
)

/**
 * Reclamación de garantía: the client asks the fondo de Protección to pay back part or all of a defective job, up to
 * 30 days after the close. Administration resolves it once with [amountCents] (0..work) and a [reason].
 */
@Serializable
data class WarrantyClaim(
    val id: String,
    @SerialName("appointment_id") val appointmentId: String,
    @SerialName("request_id") val requestId: String,
    val description: String,
    val status: WarrantyClaimStatus,
    @SerialName("amount_cents") val amountCents: Int? = null,
    val reason: String? = null,
    @SerialName("resolved_at") @Serializable(ServerInstant::class) val resolvedAt: Instant? = null,
    @SerialName("created_at") @Serializable(ServerInstant::class) val createdAt: Instant,
    @SerialName("warranty_claim_evidence") val evidence: List<WarrantyEvidence> = emptyList(),
)

/** Whether «Reclamar garantía» is offered on an appointment to this account. */
sealed interface WarrantyEligibility {
    data class Available(val until: Instant) : WarrantyEligibility
    data class Open(val claim: WarrantyClaim) : WarrantyEligibility
    /** The 30 days after the close have passed. */
    data object Expired : WarrantyEligibility
    /** Not the client, not integrated payment, or not closed. */
    data object NotAllowed : WarrantyEligibility
}

/** Same rules the server enforces: client only, integrated payment, closed at most 30 days ago, one open claim. */
fun Appointment.warrantyEligibility(accountId: String, now: Instant): WarrantyEligibility {
    val closedAt = completedAt
    if (accountId != clientId || payment?.mode != PaymentMode.INTEGRATED || stage != AppointmentStage.COMPLETED ||
        closedAt == null) return WarrantyEligibility.NotAllowed
    warrantyClaims.firstOrNull { it.status == WarrantyClaimStatus.OPEN }?.let { return WarrantyEligibility.Open(it) }
    val until = closedAt + WARRANTY_PERIOD
    return if (now.isAfter(until)) WarrantyEligibility.Expired else WarrantyEligibility.Available(until)
}

/**
 * Chat messages the client may attach to a claim as evidence: the photos of the conversation, newest first. The server
 * checks they belong to the appointment's conversation and copies them for administration.
 */
fun warrantyEvidenceChoices(messages: List<ChatMessage>): List<ChatMessage> =
    messages.filter { it.attachmentKind == "photo" }.sortedByDescending { it.createdAt }

enum class WarrantyFailure { ACCESS, INVALID, NOT_INTEGRATED, EXPIRED, STALE, ALREADY_OPEN, RETRY_CONFLICT }
class WarrantyException(val failure: WarrantyFailure, cause: Exception) : Exception(failure.name, cause)

/**
 * Sent only after the visibility notice: the chosen chat messages become visible to administration. Reuse the same
 * requestId after an uncertain answer; the server returns the first claim and never opens a second one.
 */
interface WarrantyClaims {
    suspend fun open(appointmentId: String, requestId: String, description: String, messageIds: List<String>): WarrantyClaim
}

class SupabaseWarrantyClaims(private val client: SupabaseClient) : WarrantyClaims {
    override suspend fun open(appointmentId: String, requestId: String, description: String, messageIds: List<String>) = try {
        client.postgrest.rpc("open_warranty_claim", buildJsonObject {
            put("p_appointment_id", appointmentId)
            put("p_request_id", requestId)
            put("p_description", description)
            putJsonArray("p_message_ids") { messageIds.forEach { add(it) } }
            put("p_visibility_acknowledged", true)
        }).decodeAs<WarrantyClaim>()
    } catch (error: RestException) {
        val message = error.message.orEmpty()
        val failure = when {
            error.statusCode == 401 || error.statusCode == 403 || "permission_denied" in message -> WarrantyFailure.ACCESS
            "not_integrated" in message -> WarrantyFailure.NOT_INTEGRATED
            "warranty_expired" in message -> WarrantyFailure.EXPIRED
            "claim_open" in message -> WarrantyFailure.ALREADY_OPEN
            "incompatible_state" in message -> WarrantyFailure.STALE
            "retry_conflict" in message -> WarrantyFailure.RETRY_CONFLICT
            "invalid_claim" in message || "visibility_not_acknowledged" in message -> WarrantyFailure.INVALID
            else -> null
        }
        throw if (failure != null) WarrantyException(failure, error) else error
    }
}
