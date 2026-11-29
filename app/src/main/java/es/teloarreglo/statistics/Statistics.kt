package es.teloarreglo.statistics

import es.teloarreglo.subscription.Plan
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Estadísticas of the plan Pro (#92): figures of the current month for the own profile. */
@Serializable
data class Statistics(
    val month: String,
    @SerialName("search_appearances") val searchAppearances: Int,
    @SerialName("new_conversations") val newConversations: Int,
    val appointments: Int,
)

@Serializable
data class MonthRevenue(
    val month: String,
    @SerialName("integrated_cents") val integratedCents: Int,
    @SerialName("direct_cents") val directCents: Int,
)

@Serializable
data class Conversion(
    val conversations: Int = 0,
    @SerialName("with_appointment") val withAppointment: Int = 0,
    @SerialName("rate_percent") val ratePercent: Int? = null,
)

/** Own «Tiempo de respuesta» band against the median band of the profiles of the same zone; never exact. */
@Serializable
data class ResponseComparison(
    @SerialName("own_band") val ownBand: String? = null,
    @SerialName("zone_band") val zoneBand: String? = null,
)

@Serializable
data class TradeCount(val trade: String, val count: Int)

@Serializable
data class ConcejoCount(val code: String, val name: String, val count: Int)

/** Analíticas del negocio of the plan Pro Asistente (#92): six months ending with the current one. */
@Serializable
data class BusinessAnalytics(
    val months: List<MonthRevenue> = emptyList(),
    @SerialName("average_cents") val averageCents: Int? = null,
    val conversion: Conversion = Conversion(),
    val response: ResponseComparison = ResponseComparison(),
    @SerialName("top_trades") val topTrades: List<TradeCount> = emptyList(),
    @SerialName("top_concejos") val topConcejos: List<ConcejoCount> = emptyList(),
)

interface StatisticsSource {
    suspend fun statistics(): Statistics
    suspend fun analytics(): BusinessAnalytics
}

class SupabaseStatistics(private val client: SupabaseClient) : StatisticsSource {
    override suspend fun statistics(): Statistics = client.postgrest.rpc("my_statistics").decodeAs()
    override suspend fun analytics(): BusinessAnalytics = client.postgrest.rpc("my_business_analytics").decodeAs()
}

/** What one block of Ajustes › Estadísticas shows. Locked: skeleton with a padlock and the way to the plans. */
sealed interface BlockState<out T> {
    data object Locked : BlockState<Nothing>
    data object Loading : BlockState<Nothing>
    data object Failed : BlockState<Nothing>
    data class Data<T>(val value: T) : BlockState<T>
}

data class StatisticsScreen(
    val statistics: BlockState<Statistics> = BlockState.Loading,
    val analytics: BlockState<BusinessAnalytics> = BlockState.Loading,
)

/**
 * The skeleton follows the plan, never a server error: a block the plan does not include is not even asked for,
 * so no figure that does not belong to the plan reaches the phone.
 */
suspend fun loadStatisticsScreen(plan: Plan, source: StatisticsSource): StatisticsScreen {
    suspend fun <T> block(needed: Plan, read: suspend () -> T): BlockState<T> =
        if (!plan.includes(needed)) BlockState.Locked
        else try { BlockState.Data(read()) } catch (e: CancellationException) { throw e } catch (_: Exception) { BlockState.Failed }
    return StatisticsScreen(block(Plan.PRO) { source.statistics() }, block(Plan.ASSISTANT) { source.analytics() })
}
