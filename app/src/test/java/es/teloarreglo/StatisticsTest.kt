package es.teloarreglo

import es.teloarreglo.statistics.BlockState
import es.teloarreglo.statistics.BusinessAnalytics
import es.teloarreglo.statistics.Statistics
import es.teloarreglo.statistics.StatisticsSource
import es.teloarreglo.statistics.SupabaseStatistics
import es.teloarreglo.statistics.loadStatisticsScreen
import es.teloarreglo.subscription.Plan
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class StatisticsTest {
    private val statistics = Statistics("2026-11", searchAppearances = 4, newConversations = 3, appointments = 2)
    private val analyticsJson = """{"months":[{"month":"2026-10","integrated_cents":10000,"direct_cents":0},
        {"month":"2026-11","integrated_cents":8500,"direct_cents":6000}],"average_cents":8167,
        "conversion":{"conversations":4,"with_appointment":3,"rate_percent":75},
        "response":{"own_band":"under_30m","zone_band":"instant"},
        "top_trades":[{"trade":"plumbing","count":2}],"top_concejos":[{"code":"33044","name":"Oviedo","count":5}]}"""

    private class Recording(val failing: Boolean = false) : StatisticsSource {
        val calls = mutableListOf<String>()
        override suspend fun statistics(): Statistics {
            calls += "statistics"; if (failing) error("offline")
            return Statistics("2026-11", 4, 3, 2)
        }
        override suspend fun analytics(): BusinessAnalytics {
            calls += "analytics"; if (failing) error("offline")
            return BusinessAnalytics(averageCents = 8167)
        }
    }

    @Test fun gratisSeesBothBlocksAsSkeletonsWithoutAskingTheServer() = runTest {
        val source = Recording()
        val screen = loadStatisticsScreen(Plan.FREE, source)
        assertEquals(BlockState.Locked, screen.statistics)
        assertEquals(BlockState.Locked, screen.analytics)
        assertTrue(source.calls.isEmpty())
    }

    @Test fun proSeesItsStatisticsAndTheAnalyticsSkeleton() = runTest {
        val source = Recording()
        val screen = loadStatisticsScreen(Plan.PRO, source)
        assertEquals(BlockState.Data(statistics), screen.statistics)
        assertEquals(BlockState.Locked, screen.analytics)
        assertEquals(listOf("statistics"), source.calls)
    }

    @Test fun proAsistenteSeesBothBlocks() = runTest {
        val screen = loadStatisticsScreen(Plan.ASSISTANT, Recording())
        assertTrue(screen.statistics is BlockState.Data)
        assertEquals(8167, (screen.analytics as BlockState.Data).value.averageCents)
    }

    @Test fun aFailureIsShownAsFailedNotAsASkeleton() = runTest {
        val screen = loadStatisticsScreen(Plan.ASSISTANT, Recording(failing = true))
        assertEquals(BlockState.Failed, screen.statistics)
        assertEquals(BlockState.Failed, screen.analytics)
    }

    @Test fun theServerFiguresAreReadAsTheyCome() = runTest {
        val client = createSupabaseClient("https://statistics.example.org", "public-key") {
            defaultLogLevel = LogLevel.NONE
            install(Postgrest)
            httpEngine = MockEngine { request ->
                val body = if (request.url.encodedPath.endsWith("my_statistics"))
                    """{"month":"2026-11","search_appearances":4,"new_conversations":3,"appointments":2}""" else analyticsJson
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        try {
            val source = SupabaseStatistics(client)
            assertEquals(statistics, source.statistics())
            val analytics = source.analytics()
            assertEquals(listOf(10000, 8500), analytics.months.map { it.integratedCents })
            assertEquals(6000, analytics.months.last().directCents)
            assertEquals(75, analytics.conversion.ratePercent)
            assertEquals("instant", analytics.response.zoneBand)
            assertEquals("Oviedo", analytics.topConcejos.single().name)
            assertEquals("plumbing", analytics.topTrades.single().trade)
        } finally { client.close() }
    }
}
