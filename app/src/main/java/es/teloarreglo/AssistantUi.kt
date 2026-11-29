package es.teloarreglo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import es.teloarreglo.assistant.Assistant
import es.teloarreglo.assistant.AssistantDraft
import es.teloarreglo.assistant.AssistantException
import es.teloarreglo.assistant.AssistantFailure
import es.teloarreglo.assistant.DraftKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * «Borrador» of the Asistente (#92): asks for a draft and hands it to [onDraft], which puts it in the editable box or
 * the proposal form. Nothing is sent. Hidden when the plan does not include the Asistente; disabled once the 30
 * drafts of the day are used. A simulated draft (no Claude) is said so.
 */
@Composable
fun AssistantDraftButton(
    assistant: Assistant, conversationId: String, kind: DraftKind, enabled: Boolean = true,
    onDraft: (AssistantDraft) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var available by remember(conversationId) { mutableStateOf<Boolean?>(null) }
    var remaining by remember(conversationId) { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AssistantFailure?>(null) }
    var simulated by remember { mutableStateOf(false) }
    LaunchedEffect(assistant, conversationId) {
        try { assistant.quota().let { available = it.available; remaining = it.remaining } }
        catch (e: CancellationException) { throw e } catch (_: Exception) { available = false }
    }
    if (available != true) return
    val left = remaining ?: 0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        OutlinedButton(
            onClick = {
                busy = true; failure = null
                scope.launch {
                    try {
                        val draft = assistant.draft(conversationId, kind)
                        remaining = draft.remaining; simulated = draft.simulated
                        onDraft(draft)
                    } catch (e: CancellationException) { throw e }
                    catch (e: AssistantException) { failure = e.failure; if (e.failure == AssistantFailure.LIMIT) remaining = 0 }
                    catch (_: Exception) { failure = AssistantFailure.SERVICE }
                    finally { busy = false }
                }
            },
            enabled = enabled && !busy && left > 0,
            modifier = Modifier.testTag(if (kind == DraftKind.MESSAGE) "assistant_draft_message" else "assistant_draft_proposal"),
        ) { Text(stringResource(if (busy) R.string.working else R.string.assistant_draft)) }
        Text(stringResource(if (left > 0) R.string.assistant_remaining else R.string.assistant_limit_reached, left),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("assistant_remaining"))
    }
    if (simulated) Text(stringResource(R.string.assistant_simulated), style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag("assistant_simulated"))
    failure?.let {
        Text(stringResource(when (it) {
            AssistantFailure.LIMIT -> R.string.assistant_error_limit
            AssistantFailure.PLAN -> R.string.assistant_error_plan
            AssistantFailure.ACCESS -> R.string.assistant_error_access
            AssistantFailure.NETWORK, AssistantFailure.SERVICE -> R.string.assistant_error_service
        }), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("assistant_error"))
    }
}
