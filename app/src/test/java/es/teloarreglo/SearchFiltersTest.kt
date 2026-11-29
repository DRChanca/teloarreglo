package es.teloarreglo

import es.teloarreglo.catalogue.PublicProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Filters of the search on the device (#52), with «Tiempo de respuesta» (#87). */
class SearchFiltersTest {
    private fun row(id: String, band: String? = null, searchBand: String? = null, rating: Double? = null, reviews: Int = 0,
                    bandM: Int? = 1000) = SearchRow(
        PublicProfile(id, id, "d", listOf("plumbing"), emptyList(), emptyList(), listOf("es"), "600000000", emptyList(),
            emptyList(), rating = rating, reviewCount = reviews, responseBand = band),
        bandM, inZone = true, searchBand = searchBand)

    @Test fun aResponseLimitKeepsTheBandsAsFastOrFasterInTheirOrder() {
        val rows = listOf(row("a", "under_3h"), row("b", "instant"), row("c", "same_day"), row("d", "under_30m"),
            row("e", "over_day"), row("f", "under_1h"))
        fun ids(limit: String?) = rows.filteredBy(SearchFilters(maxResponseBand = limit), hasPoint = true).map { it.profile.id }
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), ids(null))
        assertEquals(listOf("b"), ids("instant"))
        assertEquals(listOf("b", "d"), ids("under_30m"))
        assertEquals(listOf("b", "d", "f"), ids("under_1h"))
        assertEquals(listOf("a", "b", "d", "f"), ids("under_3h"))
        assertEquals("order of the server kept", listOf("a", "b", "c", "d", "f"), ids("same_day"))
    }

    @Test fun withoutDataOrWithAnUnknownBandAProfileDoesNotPassAnActiveLimit() {
        assertTrue(respondsWithin(null, null))
        assertFalse(respondsWithin(null, "same_day"))
        assertFalse(respondsWithin("under_10s", "same_day"))
        assertTrue(respondsWithin("under_10s", null))
    }

    @Test fun theBandOfTheSearchResultWinsOverTheProfileOne() {
        val rows = listOf(row("a", band = "same_day", searchBand = "instant"), row("b", band = "instant", searchBand = null))
        assertEquals(listOf("a", "b"), rows.filteredBy(SearchFilters(maxResponseBand = "instant"), hasPoint = true).map { it.profile.id })
    }

    @Test fun theResponseLimitCombinesWithTheOthersAndCountsAsActive() {
        val rows = listOf(row("a", "instant", rating = 4.5, reviews = 3), row("b", "instant", rating = 2.0, reviews = 1),
            row("c", "instant", rating = 5.0, reviews = 2, bandM = 9000))
        val filters = SearchFilters(maxDistanceKm = 5, minRating = 4, maxResponseBand = "under_1h")
        assertEquals(listOf("a"), rows.filteredBy(filters, hasPoint = true).map { it.profile.id })
        assertEquals(1, SearchFilters(maxResponseBand = "instant").activeCount(null, hasPoint = false))
        assertEquals(4, filters.activeCount("plumbing", hasPoint = true))
        assertEquals("never «more than a day» as a limit", listOf(null, "instant", "under_30m", "under_1h", "under_3h", "same_day"), responseSteps)
    }

    @Test fun everyOptionHasItsChipLabel() {
        assertEquals(R.string.filters_response_any, responseStepLabel(null))
        assertEquals(R.string.filters_response_instant, responseStepLabel("instant"))
        assertEquals(R.string.filters_response_under_30m, responseStepLabel("under_30m"))
        assertEquals(R.string.filters_response_under_1h, responseStepLabel("under_1h"))
        assertEquals(R.string.filters_response_under_3h, responseStepLabel("under_3h"))
        assertEquals(R.string.filters_response_same_day, responseStepLabel("same_day"))
    }
}
