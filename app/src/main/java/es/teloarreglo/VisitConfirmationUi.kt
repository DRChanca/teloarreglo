package es.teloarreglo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import es.teloarreglo.appointments.Appointment
import es.teloarreglo.appointments.VisitAnswer
import es.teloarreglo.appointments.VisitConfirmationException
import es.teloarreglo.appointments.VisitConfirmationFailure
import es.teloarreglo.appointments.VisitConfirmationView
import es.teloarreglo.appointments.VisitConfirmations
import es.teloarreglo.appointments.visitConfirmationView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun visitAnswerText(answer: VisitAnswer): Int = when (answer) {
    VisitAnswer.YES -> R.string.visit_answer_yes
    VisitAnswer.LATE -> R.string.visit_answer_late
    VisitAnswer.RESCHEDULE -> R.string.visit_answer_reschedule
}

/**
 * Confirmación de visita (#92) on a confirmed appointment. Client: «¿Estarás en casa?» with Sí / Llego tarde /
 * Cambiar hora («Cambiar hora» also opens the existing change flow through [onReschedule]). Professional: the answer.
 */
@Composable
fun VisitConfirmationBlock(
    appointment: Appointment, isClient: Boolean, confirmations: VisitConfirmations, scope: CoroutineScope,
    onChanged: () -> Unit, onReschedule: () -> Unit,
) {
    val view = visitConfirmationView(appointment, isClient)
    if (view == VisitConfirmationView.None) return
    var busy by remember(appointment.id) { mutableStateOf(false) }
    var failure by remember(appointment.id) { mutableStateOf<VisitConfirmationFailure?>(null) }
    var chosen by remember(appointment.id) { mutableStateOf<VisitAnswer?>(null) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(top = TeloTheme.spacing.small).testTag("visit_confirmation")) {
        Column(Modifier.padding(TeloTheme.spacing.medium).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            when (view) {
                is VisitConfirmationView.Ask -> {
                    Text(stringResource(R.string.visit_question), fontWeight = FontWeight.SemiBold)
                    val current = chosen ?: view.current
                    current?.let { Text(stringResource(R.string.visit_answered, stringResource(visitAnswerText(it))),
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("visit_current")) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
                        VisitAnswer.entries.forEach { answer ->
                            val choose: () -> Unit = {
                                busy = true; failure = null
                                scope.launch {
                                    try {
                                        chosen = confirmations.answer(appointment.id, answer).answer
                                        onChanged()
                                        if (answer.opensChange) onReschedule()
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: VisitConfirmationException) { failure = e.failure }
                                    catch (_: Exception) { failure = VisitConfirmationFailure.UNCONFIRMED }
                                    finally { busy = false }
                                }
                            }
                            val modifier = Modifier.testTag("visit_${answer.wire}")
                            val label = stringResource(when (answer) {
                                VisitAnswer.YES -> R.string.visit_choice_yes
                                VisitAnswer.LATE -> R.string.visit_choice_late
                                VisitAnswer.RESCHEDULE -> R.string.visit_choice_reschedule
                            })
                            if (answer == current) Button(onClick = choose, enabled = !busy, modifier = modifier) { Text(label) }
                            else OutlinedButton(onClick = choose, enabled = !busy, modifier = modifier) { Text(label) }
                        }
                    }
                    failure?.let {
                        Text(stringResource(when (it) {
                            VisitConfirmationFailure.UNAVAILABLE -> R.string.visit_error_unavailable
                            VisitConfirmationFailure.ACCESS -> R.string.visit_error_access
                            VisitConfirmationFailure.UNCONFIRMED -> R.string.visit_error_unconfirmed
                        }), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("visit_error"))
                    }
                }
                VisitConfirmationView.Waiting -> Text(stringResource(R.string.visit_waiting), modifier = Modifier.testTag("visit_professional"))
                is VisitConfirmationView.Answer -> Text(stringResource(R.string.visit_professional_answer, stringResource(visitAnswerText(view.answer))),
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("visit_professional"))
                VisitConfirmationView.None -> Unit
            }
        }
    }
}
