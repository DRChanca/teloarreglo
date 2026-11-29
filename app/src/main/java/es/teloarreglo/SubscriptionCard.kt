package es.teloarreglo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import es.teloarreglo.subscription.Subscription
import es.teloarreglo.subscription.SubscriptionException
import es.teloarreglo.subscription.SubscriptionFailure
import es.teloarreglo.subscription.Subscriptions
import es.teloarreglo.subscription.Plan
import es.teloarreglo.subscription.PlanOffer
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Plans Gratis / Pro / Pro Asistente (#33, #92) as a simulated proposal. The professional changes plan at once, but
 * nothing is bought, renewed or invoiced and no payment data is ever requested. The comparison table states what each
 * plan adds and what Gratis keeps, so paying never looks mandatory or like a purchase of verification; «Destacado» is
 * shown labelled and bounded to the approved work zone returned by the server.
 *
 * [openSignal] opens the card when it changes (the padlock of Ajustes › Estadísticas leads here); [onPlanChanged]
 * tells the screen the confirmed plan so the other cards follow it at once.
 */
@Composable
fun SubscriptionCard(
    subscriptions: Subscriptions,
    operationScope: CoroutineScope = rememberCoroutineScope(),
    openSignal: Int = 0,
    onPlanChanged: (Plan) -> Unit = {},
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf<Subscription?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<Plan?>(null) }
    var failure by remember { mutableStateOf<SubscriptionFailure?>(null) }
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(openSignal) {
        if (openSignal > 0) { open = true; inView.bringIntoView() }
    }
    LaunchedEffect(attempt) {
        loading = true; loadFailed = false
        try { current = subscriptions.mine()?.also { onPlanChanged(it.plan) } }
        catch (e: CancellationException) { throw e } catch (_: Exception) { loadFailed = true }
        loading = false
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = TeloTheme.extended.subscriptionContainer, contentColor = TeloTheme.extended.onSubscriptionContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(inView).testTag("subscription"),
    ) {
        Column(Modifier.padding(TeloTheme.spacing.large), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            Text(stringResource(R.string.subscription_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.plans_prices, formatEuros(priceOf(current, Plan.PRO, 500)), formatEuros(priceOf(current, Plan.ASSISTANT, 1500))),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.subscription_proposal), style = MaterialTheme.typography.bodySmall)
            if (!open) {
                TextButton(onClick = { open = true }, Modifier.testTag("subscription_open")) {
                    Text(stringResource(R.string.subscription_open))
                }
                return@Column
            }
            val value = current
            PlanTable(value?.plan, value?.plans.orEmpty())
            HorizontalDivider()
            FeaturedPreview(current)
            HorizontalDivider()
            Section(R.string.subscription_free_title, "subscription_free_keeps", listOf(
                R.string.subscription_free_search, R.string.subscription_free_contact, R.string.subscription_free_chat,
                R.string.subscription_free_agenda, R.string.subscription_free_payments, R.string.subscription_free_reviews))
            Text(stringResource(R.string.plans_announced, stringResource(R.string.subscription_benefit_export),
                stringResource(R.string.subscription_benefit_templates)), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.subscription_no_verification), fontWeight = FontWeight.SemiBold)
            HorizontalDivider()
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(24.dp))
                    loadFailed || value == null -> {
                        Text(stringResource(R.string.subscription_load_error))
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
                    }
                    else -> {
                        Text(stringResource(R.string.plans_current, stringResource(planName(value.plan))),
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("subscription_state"))
                        failure?.let {
                            Text(stringResource(if (it == SubscriptionFailure.ACCESS) R.string.subscription_error_access
                                else R.string.subscription_error_unconfirmed),
                                color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("subscription_error"))
                        }
                        Plan.entries.forEach { plan ->
                            val choose: () -> Unit = {
                                saving = plan; failure = null
                                operationScope.launch {
                                    try { current = subscriptions.setPlan(plan).also { onPlanChanged(it.plan) } }
                                    catch (e: CancellationException) { throw e }
                                    catch (e: SubscriptionException) { failure = e.failure }
                                    catch (_: Exception) { failure = SubscriptionFailure.UNCONFIRMED }
                                    finally { saving = null }
                                }
                            }
                            val label = when {
                                saving == plan -> stringResource(R.string.working)
                                value.plan == plan -> stringResource(R.string.plans_is_current, stringResource(planName(plan)))
                                else -> stringResource(R.string.plans_choose, stringResource(planName(plan)))
                            }
                            val modifier = Modifier.fillMaxWidth().testTag("subscription_plan_${plan.wire}")
                            if (value.plan == plan) OutlinedButton(onClick = {}, enabled = false, modifier = modifier) { Text(label) }
                            else Button(onClick = choose, enabled = saving == null, modifier = modifier) { Text(label) }
                        }
                        Text(stringResource(R.string.subscription_no_charge), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private fun priceOf(subscription: Subscription?, plan: Plan, fallback: Int): Int =
    subscription?.plans?.firstOrNull { it.plan == plan }?.priceCents ?: fallback

internal fun planName(plan: Plan): Int = when (plan) {
    Plan.FREE -> R.string.plan_free
    Plan.PRO -> R.string.plan_pro
    Plan.ASSISTANT -> R.string.plan_assistant
}

/** Benefit keys of the server, in table order, with their row label. */
private val BENEFIT_ROWS = listOf(
    "featured" to R.string.plans_benefit_featured,
    "statistics" to R.string.plans_benefit_statistics,
    "analytics" to R.string.plans_benefit_analytics,
    "assistant" to R.string.plans_benefit_assistant,
    "visit_confirmation" to R.string.plans_benefit_visit_confirmation,
)

/** Comparison table: one column per plan, a check where the plan includes the benefit. */
@Composable
private fun PlanTable(currentPlan: Plan?, offers: List<PlanOffer>) {
    val columns = offers.ifEmpty {
        listOf(PlanOffer(Plan.FREE, 0), PlanOffer(Plan.PRO, 500, listOf("featured", "statistics")),
            PlanOffer(Plan.ASSISTANT, 1500, BENEFIT_ROWS.map { it.first }))
    }
    Column(Modifier.fillMaxWidth().testTag("subscription_plans"), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.extraSmall)) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1.6f))
            columns.forEach { offer ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(planName(offer.plan)), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                        fontWeight = if (offer.plan == currentPlan) FontWeight.Bold else FontWeight.Normal)
                    Text(if (offer.priceCents == 0) stringResource(R.string.plan_price_free) else formatEuros(offer.priceCents),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        BENEFIT_ROWS.forEach { (key, label) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(label), Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall)
                columns.forEach { offer ->
                    val included = key in offer.benefits
                    val description = stringResource(if (included) R.string.plans_included else R.string.plans_not_included)
                    Text(if (included) "✓" else "–", Modifier.weight(1f).semantics { contentDescription = description },
                        textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
                        color = if (included) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Section(title: Int, tag: String, items: List<Int>) {
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.extraSmall)) {
        Text(stringResource(title), fontWeight = FontWeight.SemiBold)
        items.forEach { Text("• " + stringResource(it)) }
    }
}

/** The visible «Destacado» label: same look in the preview, the search results and the public profile. */
@Composable
internal fun FeaturedBadge(modifier: Modifier = Modifier, label: Int = R.string.subscription_featured_badge) {
    Text(stringResource(label),
        color = TeloTheme.extended.onFeaturedBadge, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
        modifier = modifier.background(TeloTheme.extended.featuredBadge, MaterialTheme.shapes.extraSmall).padding(horizontal = TeloTheme.spacing.small, vertical = 2.dp))
}

/** A labelled sample, never a real ranking: zones come from the approved coverage only. */
@Composable
private fun FeaturedPreview(subscription: Subscription?) {
    Column(verticalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TeloTheme.spacing.small)) {
            FeaturedBadge()
            Text(stringResource(R.string.subscription_featured_title), fontWeight = FontWeight.SemiBold)
        }
        val zones = subscription?.featuredZones.orEmpty()
        if (subscription != null && zones.isEmpty()) {
            Text(stringResource(R.string.subscription_no_zones), Modifier.testTag("subscription_no_zones"))
        } else if (zones.isNotEmpty()) {
            Text(stringResource(R.string.subscription_featured_zones, zones.joinToString(", ") { it.name }),
                Modifier.testTag("subscription_featured_zones"))
        }
        Text(stringResource(R.string.subscription_featured_rules), style = MaterialTheme.typography.bodySmall)
    }
}

/** 500 → "5 €" / "€5"; integer cents, no floating point in the amount itself. */
internal fun formatEuros(cents: Int): String {
    val format = NumberFormat.getCurrencyInstance(Locale.getDefault()).apply {
        currency = Currency.getInstance("EUR")
        if (cents % 100 == 0) maximumFractionDigits = 0 else minimumFractionDigits = 2
    }
    return format.format(java.math.BigDecimal(cents).movePointLeft(2))
}
