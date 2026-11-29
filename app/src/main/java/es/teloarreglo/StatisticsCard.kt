package es.teloarreglo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import es.teloarreglo.statistics.BlockState
import es.teloarreglo.statistics.BusinessAnalytics
import es.teloarreglo.statistics.Statistics
import es.teloarreglo.statistics.StatisticsScreen
import es.teloarreglo.statistics.StatisticsSource
import es.teloarreglo.statistics.loadStatisticsScreen
import es.teloarreglo.subscription.Plan

/**
 * Ajustes › Estadísticas (#92). Two blocks: Estadísticas (Pro) and Analíticas del negocio (Pro Asistente). What the
 * [plan] does not include is a skeleton with a padlock and a button to the plans ([onPlans]); its figures are never
 * requested. [plan] is null until the subscription has been read.
 */
@Composable
fun StatisticsCard(source: StatisticsSource, plan: Plan?, onPlans: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf(StatisticsScreen()) }
    LaunchedEffect(open, plan, attempt) {
        if (open && plan != null) { screen = StatisticsScreen(); screen = loadStatisticsScreen(plan, source) }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = TeloTheme.extended.card),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("statistics"),
    ) {
        Column(Modifier.padding(TeloTheme.spacing.large), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Text(stringResource(R.string.statistics_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            if (!open) {
                TextButton(onClick = { open = true }, Modifier.testTag("statistics_open")) { Text(stringResource(R.string.statistics_open)) }
                return@Column
            }
            if (plan == null) { CircularProgressIndicator(Modifier.size(24.dp)); return@Column }
            Block(R.string.statistics_block_title, Plan.PRO, screen.statistics, "statistics_block", onPlans, { attempt++ }) { StatisticsFigures(it) }
            Block(R.string.analytics_block_title, Plan.ASSISTANT, screen.analytics, "analytics_block", onPlans, { attempt++ }) { AnalyticsFigures(it) }
        }
    }
}

@Composable
private fun <T> Block(
    title: Int, needed: Plan, state: BlockState<T>, tag: String, onPlans: () -> Unit, onRetry: () -> Unit,
    content: @Composable (T) -> Unit,
) {
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.extraSmall)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            if (state is BlockState.Locked) Icon(Icons.Default.Lock, contentDescription = stringResource(R.string.statistics_locked),
                modifier = Modifier.size(18.dp).testTag("${tag}_locked"))
            Text(stringResource(title), fontWeight = FontWeight.SemiBold)
        }
        when (state) {
            BlockState.Locked -> {
                repeat(3) {
                    Box(Modifier.fillMaxWidth(if (it == 2) 0.6f else 1f).height(14.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.extraSmall))
                }
                Text(stringResource(R.string.statistics_needs_plan, stringResource(planName(needed))), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onPlans, modifier = Modifier.testTag("${tag}_plans")) { Text(stringResource(R.string.statistics_see_plans)) }
            }
            BlockState.Loading -> CircularProgressIndicator(Modifier.size(24.dp))
            BlockState.Failed -> {
                Text(stringResource(R.string.statistics_load_error), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            is BlockState.Data -> content(state.value)
        }
    }
}

@Composable
private fun Figure(label: String, value: String, tag: String) {
    Row(Modifier.fillMaxWidth().testTag(tag)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatisticsFigures(statistics: Statistics) {
    Text(stringResource(R.string.statistics_month, statistics.month), style = MaterialTheme.typography.bodySmall)
    Figure(stringResource(R.string.statistics_appearances), statistics.searchAppearances.toString(), "statistics_appearances")
    Figure(stringResource(R.string.statistics_conversations), statistics.newConversations.toString(), "statistics_conversations")
    Figure(stringResource(R.string.statistics_appointments), statistics.appointments.toString(), "statistics_appointments")
}

@Composable
private fun AnalyticsFigures(analytics: BusinessAnalytics) {
    Text(stringResource(R.string.analytics_revenue), style = MaterialTheme.typography.labelLarge)
    analytics.months.forEach { month ->
        Figure(month.month, stringResource(R.string.analytics_revenue_month, formatEuros(month.integratedCents), formatEuros(month.directCents)),
            "analytics_month_${month.month}")
    }
    Figure(stringResource(R.string.analytics_average), analytics.averageCents?.let(::formatEuros) ?: "–", "analytics_average")
    Figure(stringResource(R.string.analytics_conversion),
        stringResource(R.string.analytics_conversion_value, analytics.conversion.withAppointment, analytics.conversion.conversations,
            analytics.conversion.ratePercent?.let { "$it %" } ?: "–"), "analytics_conversion")
    Figure(stringResource(R.string.analytics_response_own), responseBandLabel(analytics.response.ownBand)?.let { stringResource(it) } ?: "–",
        "analytics_response_own")
    Figure(stringResource(R.string.analytics_response_zone), responseBandLabel(analytics.response.zoneBand)?.let { stringResource(it) } ?: "–",
        "analytics_response_zone")
    Figure(stringResource(R.string.analytics_top_trades),
        analytics.topTrades.map { stringResource(tradeLabel(it.trade)) + " (${it.count})" }.joinToString(", ").ifEmpty { "–" }, "analytics_top_trades")
    Figure(stringResource(R.string.analytics_top_concejos),
        analytics.topConcejos.joinToString(", ") { "${it.name} (${it.count})" }.ifEmpty { "–" }, "analytics_top_concejos")
}
