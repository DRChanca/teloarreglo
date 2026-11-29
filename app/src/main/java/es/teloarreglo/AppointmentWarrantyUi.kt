package es.teloarreglo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import es.teloarreglo.appointments.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/**
 * Protección (#91): the client reads «Trabajo + Protección = total», the professional only its amount and that the
 * client pays Protección apart. Amounts come from the server; nothing is computed here.
 */
@Composable
internal fun ProtectionLine(breakdown: ProtectionBreakdown?, tag: String) {
    when (breakdown) {
        is ProtectionBreakdown.ForClient -> Text(stringResource(R.string.protection_breakdown, euros(breakdown.workCents),
            euros(breakdown.protectionCents), euros(breakdown.totalCents)), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag(tag))
        is ProtectionBreakdown.ForProfessional -> Text(stringResource(R.string.protection_professional_note),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(tag))
        null -> Unit
    }
}

/** «Qué cubre»: shown with the integrated payment choice, so the client can compare it with direct payment. */
@Composable
internal fun ProtectionCovers() {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(TeloTheme.spacing.small).testTag("protection_covers")) {
            Text(stringResource(R.string.protection_covers_title), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.protection_covers), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Warranty claims (#91) inside the appointment card: the state of each claim for both participants, and «Reclamar
 * garantía» for the client of a closed integrated appointment during 30 days. Administration resolves it; the fondo
 * de Protección pays, never the professional.
 */
@Composable
internal fun WarrantySection(
    appointment: Appointment, accountId: String, claims: WarrantyClaims?, scope: CoroutineScope, onChanged: () -> Unit,
) {
    val professional = appointment.professionalId == accountId
    appointment.warrantyClaims.forEach { claim ->
        val text = when {
            claim.status == WarrantyClaimStatus.OPEN -> stringResource(
                if (professional) R.string.warranty_status_open_pro else R.string.warranty_status_open)
            else -> stringResource(if (professional) R.string.warranty_status_resolved_pro else R.string.warranty_status_resolved,
                euros(claim.amountCents ?: 0), claim.reason.orEmpty())
        }
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("warranty_claim_${claim.id}"))
    }
    if (claims == null) return
    var opening by rememberSaveable(appointment.id) { mutableStateOf(false) }
    when (val eligibility = appointment.warrantyEligibility(accountId, Instant.now())) {
        is WarrantyEligibility.Available -> {
            Text(stringResource(R.string.warranty_until, dateTimeFormat().format(eligibility.until)),
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { opening = true }, modifier = Modifier.testTag("warranty_open")) {
                Text(stringResource(R.string.warranty_open))
            }
        }
        WarrantyEligibility.Expired -> Text(stringResource(R.string.warranty_expired), style = MaterialTheme.typography.bodySmall)
        else -> Unit
    }
    if (opening) OpenWarrantyDialog(appointment, claims, scope, onDismiss = { opening = false },
        onDone = { opening = false; onChanged() })
}

@Composable
internal fun warrantyFailureText(failure: WarrantyFailure?) = stringResource(when (failure) {
    WarrantyFailure.ACCESS -> R.string.appointment_error_access
    WarrantyFailure.INVALID -> R.string.warranty_error_invalid
    WarrantyFailure.NOT_INTEGRATED -> R.string.warranty_error_not_integrated
    WarrantyFailure.EXPIRED -> R.string.warranty_error_expired
    WarrantyFailure.STALE -> R.string.appointment_error_stale
    WarrantyFailure.ALREADY_OPEN -> R.string.warranty_error_already_open
    WarrantyFailure.RETRY_CONFLICT -> R.string.appointment_error_conflict
    null -> R.string.appointment_error_network
})

@Composable
private fun OpenWarrantyDialog(
    appointment: Appointment, claims: WarrantyClaims, scope: CoroutineScope, onDismiss: () -> Unit, onDone: () -> Unit,
) {
    var description by rememberSaveable { mutableStateOf("") }
    var accepted by rememberSaveable { mutableStateOf(false) }
    // While a result is uncertain the key is kept and the text locked: a retry returns the same claim.
    var key by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<WarrantyFailure?>(null) }
    DestructiveConfirmDialog(
        title = stringResource(R.string.warranty_open_title),
        confirmLabel = stringResource(if (key != null) R.string.incident_retry else R.string.warranty_send),
        onConfirm = {
            val sent = key ?: UUID.randomUUID().toString().also { key = it }
            busy = true; failed = false
            scope.launch {
                try { claims.open(appointment.id, sent, description.trim(), emptyList()); onDone() }
                catch (e: Exception) {
                    if (e is CancellationException) throw e
                    failure = (e as? WarrantyException)?.failure; failed = true
                    if (failure != null) key = null
                } finally { busy = false }
            }
        },
        onDismiss = onDismiss,
        confirmTag = "warranty_open_confirm",
        dismissTag = "warranty_open_cancel",
        busy = busy,
        confirmEnabled = accepted && description.isNotBlank(),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
                Text(stringResource(R.string.warranty_explain), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(description, { if (it.length <= 2000) description = it }, enabled = key == null,
                    label = { Text(stringResource(R.string.warranty_description)) }, minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("warranty_description"))
                VisibilityNotice(accepted) { accepted = it }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(warrantyFailureText(failure), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("warranty_error"))
            }
        },
    )
}
