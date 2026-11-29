package es.teloarreglo

import es.teloarreglo.avelino.AvelinoRecommended
import es.teloarreglo.avelino.MotiveLine
import es.teloarreglo.avelino.PROBLEM_TYPES
import es.teloarreglo.avelino.motiveLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File

class RecommendationMotiveTest {
    private fun card(
        rating: Double? = 4.8, reviews: Int = 31, experience: Int = 3, band: Int? = 3000, inZone: Boolean = true,
        response: String? = "under_1h",
    ) = AvelinoRecommended("p1", "prof-1", "Fontanería Nalón", rating, reviews, experience, band, inZone, response)

    @Test fun theMotiveSaysExperienceRatingDistanceAndResponseTimeInThatOrder() {
        assertEquals(listOf(
            MotiveLine.Experience(3, "plumbing.leak"),
            MotiveLine.Rating(4.8, 31),
            MotiveLine.Distance(3000),
            MotiveLine.ResponseTime("under_1h"),
        ), motiveLines(card(), "plumbing.leak", "Langreo"))
    }

    @Test fun withoutExperienceOrWithoutATypeThereIsNoExperienceLine() {
        assertEquals(MotiveLine.Rating(4.8, 31), motiveLines(card(experience = 0), "plumbing.leak", "Langreo").first())
        assertEquals(MotiveLine.Rating(4.8, 31), motiveLines(card(experience = 5), null, "Langreo").first())
        // A type this version of the app does not know has no label to show.
        assertEquals(MotiveLine.Rating(4.8, 31), motiveLines(card(experience = 5), "plumbing.unknown", "Langreo").first())
    }

    @Test fun aProfileWithoutReviewsSaysSoInsteadOfARating() {
        assertEquals(listOf(MotiveLine.NoReviews, MotiveLine.Distance(800)),
            motiveLines(card(rating = null, reviews = 0, experience = 0, band = 800, response = null), null, "Langreo"))
        assertEquals(MotiveLine.NoReviews, motiveLines(card(rating = 5.0, reviews = 0, experience = 0), null, null).first())
    }

    @Test fun outsideItsZoneItSaysItDoesNotUsuallyWorkInTheClientsConcejo() {
        assertEquals(listOf(MotiveLine.Rating(4.8, 31), MotiveLine.Distance(12000), MotiveLine.OutOfZone("Langreo")),
            motiveLines(card(experience = 0, band = 12000, inZone = false, response = null), "plumbing.leak", "Langreo"))
        // Without a concejo there is nothing to name.
        assertEquals(listOf(MotiveLine.Rating(4.8, 31)),
            motiveLines(card(experience = 0, band = null, inZone = false, response = null), null, null))
    }

    @Test fun anUnknownResponseBandIsLeftOut() {
        assertEquals(listOf(MotiveLine.Rating(4.8, 31)),
            motiveLines(card(experience = 0, band = null, response = "someday"), null, "Langreo"))
    }

    @Test fun theProblemTypesAreThoseOfTheDatabaseCatalogue() {
        val sql = File("../supabase/migrations/20261129500000_problem_type.sql").readText()
        val body = sql.substringAfter("create function private.problem_types()").substringBefore("]::text[]")
        val codes = Regex("""'([a-z_]+\.[a-z_]+)'""").findAll(body).map { it.groupValues[1] }.toList()
        assertEquals(25, codes.size)
        assertEquals(codes, PROBLEM_TYPES)
    }

    @Test fun everyProblemTypeHasALabelInTheFourLanguages() {
        for (code in PROBLEM_TYPES) assertNotNull(code, es.teloarreglo.avelino.problemTypeLabel(code))
        fun names(folder: String) = Regex("""<string name="(problem_type_[a-z_]+)"""")
            .findAll(File("src/main/res/$folder/problem_types.xml").readText()).map { it.groupValues[1] }.toSet()
        val expected = PROBLEM_TYPES.map { "problem_type_" + it.replace('.', '_') }.toSet()
        for (folder in listOf("values", "values-de", "values-en", "values-fr")) assertEquals(folder, expected, names(folder))
    }
}
