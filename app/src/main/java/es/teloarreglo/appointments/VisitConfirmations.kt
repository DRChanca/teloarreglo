package es.teloarreglo.appointments

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Confirmación de visita (#92): two hours before a confirmed appointment of a Pro Asistente professional the client is
 * asked «¿Estarás en casa?». The server only exposes the question about the current start, so after a change of time
 * the old answer disappears until the new question.
 */
@Serializable
enum class VisitAnswer(val wire: String) {
    @SerialName("yes") YES("yes"),
    @SerialName("late") LATE("late"),
    @SerialName("reschedule") RESCHEDULE("reschedule");

    /** «Cambiar hora» opens the existing change of appointment flow (#23). */
    val opensChange: Boolean get() = this == RESCHEDULE
}

@Serializable
data class VisitConfirmation(
    @SerialName("appointment_id") val appointmentId: String,
    @SerialName("starts_at") val startsAt: String,
    val answer: VisitAnswer? = null,
)

/** What the appointment shows about the confirmation. */
sealed interface VisitConfirmationView {
    data object None : VisitConfirmationView
    /** Client: the three choices, with the current answer marked (it can be changed until the start). */
    data class Ask(val current: VisitAnswer?) : VisitConfirmationView
    /** Professional: asked, no answer yet. */
    data object Waiting : VisitConfirmationView
    /** Professional: the client's answer. */
    data class Answer(val answer: VisitAnswer) : VisitConfirmationView
}

fun visitConfirmationView(appointment: Appointment, isClient: Boolean): VisitConfirmationView {
    val confirmation = appointment.visitConfirmation
    if (confirmation == null || appointment.stage != AppointmentStage.CONFIRMED) return VisitConfirmationView.None
    return when {
        isClient -> VisitConfirmationView.Ask(confirmation.answer)
        confirmation.answer == null -> VisitConfirmationView.Waiting
        else -> VisitConfirmationView.Answer(confirmation.answer)
    }
}

/** UNAVAILABLE: no open question for the current start (changed time, started, cancelled). */
enum class VisitConfirmationFailure { ACCESS, UNAVAILABLE, UNCONFIRMED }
class VisitConfirmationException(val failure: VisitConfirmationFailure, cause: Exception) : Exception(failure.name, cause)

interface VisitConfirmations {
    suspend fun answer(appointmentId: String, answer: VisitAnswer): VisitConfirmation
}

class SupabaseVisitConfirmations(private val client: SupabaseClient) : VisitConfirmations {
    override suspend fun answer(appointmentId: String, answer: VisitAnswer): VisitConfirmation = try {
        client.postgrest.rpc("answer_visit_confirmation", buildJsonObject {
            put("p_appointment_id", appointmentId); put("p_answer", answer.wire)
        }).decodeAs()
    } catch (error: RestException) {
        val failure = when {
            error.message?.contains("visit_confirmation_unavailable") == true -> VisitConfirmationFailure.UNAVAILABLE
            error.statusCode == 401 || error.statusCode == 403 -> VisitConfirmationFailure.ACCESS
            else -> VisitConfirmationFailure.UNCONFIRMED
        }
        throw VisitConfirmationException(failure, error)
    }
}
