package es.teloarreglo

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import java.io.File
import es.teloarreglo.catalogue.Catalogue
import es.teloarreglo.catalogue.PublicProfile
import es.teloarreglo.catalogue.Coverage
import es.teloarreglo.catalogue.ReferencePrice
import kotlinx.coroutines.CompletableDeferred
import android.content.res.Configuration
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CatalogueUiTest {
    @get:Rule val compose = createComposeRule()
    private val plumber = PublicProfile(
        "profile-14", "Fontanería Nalón", "Reparaciones domésticas", listOf("plumbing"),
        listOf("Fugas"), listOf(Coverage("33044", "Oviedo")), listOf("es", "en"),
        "+34 000 000 014", listOf("plumbing"),
        listOf(
            ReferencePrice("Reparación", "Mano de obra", "hour", 3500, "IVA", "Materiales"),
            ReferencePrice("Visita de valoración", "Se cobra aunque no se repare", "job", 2000, "Valoración e IVA", "Reparación"),
            ReferencePrice("Cambio de grifería", "Montaje de un grifo", "unit", 4500, "IVA", "Grifo"),
        ),
        businessAddress = "Calle Gascona, local ficticio A, Oviedo",
    )

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.cacheDir, "$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun returningFromAProfileKeepsTheListPosition() {
        val rows = (0..29).map { plumber.copy(id = "profile-$it", name = "Negocio $it") }
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?) = rows
            override suspend fun profile(id: String) = rows.first { it.id == id }
        }) }
        compose.onNodeWithTag("catalogue_list").performScrollToNode(hasTestTag("profile_profile-20"))
        compose.onNodeWithTag("profile_profile-20").performClick()
        compose.onNodeWithText("Negocio 20").assertIsDisplayed()
        compose.onNodeWithTag("back_catalogue").performClick()
        compose.onNodeWithTag("profile_profile-20").assertIsDisplayed()
        compose.onNodeWithTag("profile_profile-0").assertDoesNotExist()
    }

    @Test fun aSearchWithoutMatchesOffersAResetInsteadOfATechnicalError() {
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?) = listOf(plumber)
            override suspend fun profile(id: String) = plumber
        }) }
        compose.onNodeWithTag("catalogue_search").performTextInput("No existe")
        compose.onNodeWithTag("catalogue_search").performImeAction()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onNodeWithTag("catalogue_empty").isDisplayed()
        }
        compose.onNodeWithTag("catalogue_empty").assertIsDisplayed()
        compose.onNodeWithTag("catalogue_error").assertDoesNotExist()
        compose.onNodeWithTag("catalogue_reset").performClick()
        // IME dismissal is asynchronous and is not tracked by Compose idling.
        // On CI's small display the keyboard still covers the restored list.
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onNodeWithTag("profile_profile-14").isDisplayed()
        }
        compose.onNodeWithTag("profile_profile-14").assertIsDisplayed()
    }

    @Test fun commercialAddressIsVisibleAndSpanishOnlyDoesNotShowLanguages() {
        val profile = plumber.copy(languages = listOf("es"),
            businessAddress = "Calle Gascona, local ficticio A, Oviedo")
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?) = listOf(profile)
            override suspend fun profile(id: String) = profile
        }, initialProfileId = profile.id) }
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasText("Calle Gascona, local ficticio A, Oviedo"))
        compose.onNodeWithText("Calle Gascona, local ficticio A, Oviedo").assertIsDisplayed()
        compose.onNodeWithTag("profile_languages").assertDoesNotExist()
    }

    @Test fun visitorOpensProfileAndReturnsToTheFilteredList() {
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?) = if (trade == null || trade == "plumbing")
                listOf(plumber, plumber.copy(id = "profile-15", name = "Agua Clara")) else emptyList()
            override suspend fun profile(id: String) = plumber
        }) }
        compose.onNodeWithTag("profile_profile-14").assertIsDisplayed()
        screenshot("catalogue-list")
        compose.onNodeWithTag("trade_plumbing").performClick()
        compose.onNodeWithTag("profile_profile-14").performClick()
        compose.onNodeWithText("Fontanería Nalón").assertIsDisplayed()
        screenshot("catalogue-profile")
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasTestTag("profile_languages"))
        compose.onNodeWithTag("profile_languages").assertIsDisplayed()
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasText("+34 000 00 00 14", substring = true))
        // #87: the public phone is spaced as «+34 XXX XX XX XX».
        compose.onNodeWithText("+34 000 00 00 14", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasTestTag("reference_prices"))
        compose.onNodeWithTag("reference_prices").assertIsDisplayed()
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasText("Visita de valoración"))
        compose.onNodeWithText("Visita de valoración").assertIsDisplayed()
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasText("Cambio de grifería"))
        compose.onNodeWithText("Cambio de grifería").assertIsDisplayed()
        compose.onNodeWithTag("back_catalogue").performClick()
        compose.onNodeWithTag("profile_profile-14").assertIsDisplayed()
    }

    @Test fun failureCanBeRetriedWithoutShowingAnEmptySuccess() {
        var offline = true
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?): List<PublicProfile> {
                if (offline) throw java.io.IOException("offline")
                return emptyList()
            }
            override suspend fun profile(id: String): PublicProfile? = null
        }) }
        compose.onNodeWithTag("catalogue_error").assertIsDisplayed()
        compose.onNodeWithTag("catalogue_empty").assertDoesNotExist()
        offline = false
        compose.onNodeWithTag("catalogue_retry").performClick()
        compose.onNodeWithTag("catalogue_empty").assertIsDisplayed()
    }

    @Test fun loadingDoesNotPretendTheCatalogueIsEmpty() {
        val response = CompletableDeferred<List<PublicProfile>>()
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?) = response.await()
            override suspend fun profile(id: String): PublicProfile? = null
        }) }
        compose.onNodeWithTag("catalogue_loading").assertIsDisplayed()
        compose.onNodeWithTag("catalogue_empty").assertDoesNotExist()
        response.complete(emptyList())
        compose.onNodeWithTag("catalogue_empty").assertIsDisplayed()
    }

    @Test fun sendMessageStaysVisibleWhileReadingTheWholeProfile() {
        var contacted: String? = null
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?) = listOf(plumber)
            override suspend fun profile(id: String) = plumber
        }, initialProfileId = plumber.id, onContact = { contacted = it }) }
        compose.onNodeWithTag("chat_contact").assertIsDisplayed()
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasText("Cambio de grifería"))
        compose.onNodeWithTag("chat_contact").assertIsDisplayed()
        compose.onNodeWithTag("profile_detail").performScrollToNode(hasText("+34 000 00 00 14", substring = true))
        compose.onNodeWithTag("chat_contact").assertIsDisplayed().performClick()
        assertEquals(plumber.id, contacted)
    }

    @Test fun ownProfileHasNoSendMessageBar() {
        compose.setContent { CatalogueScreen(object : Catalogue {
            override suspend fun list(trade: String?) = listOf(plumber)
            override suspend fun profile(id: String) = plumber
        }, initialProfileId = plumber.id, ownedProfileId = plumber.id, onContact = {}) }
        compose.onNodeWithTag("profile_detail").assertIsDisplayed()
        compose.onNodeWithTag("chat_contact").assertDoesNotExist()
    }

    @Test fun oneReviewIsSingularInEveryLanguage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val expected = mapOf(
            "es" to listOf("1 reseña", "3 reseñas"), "en" to listOf("1 review", "3 reviews"),
            "fr" to listOf("1 avis", "3 avis"), "de" to listOf("1 Bewertung", "3 Bewertungen"),
        )
        expected.forEach { (tag, forms) ->
            val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
            val res = context.createConfigurationContext(config).resources
            assertTrue(tag, res.getQuantityString(R.plurals.catalogue_rating, 1, 4.8, 1).endsWith(" " + forms[0]))
            assertTrue(tag, res.getQuantityString(R.plurals.catalogue_rating, 3, 4.8, 3).endsWith(" " + forms[1]))
        }
    }

    private val res get() = InstrumentationRegistry.getInstrumentation().targetContext.resources
    private fun mean(value: Double) = String.format(res.configuration.locales[0], "%.1f", value)
    private fun showProfile(profile: PublicProfile) = compose.setContent { CatalogueScreen(object : Catalogue {
        override suspend fun list(trade: String?) = listOf(profile)
        override suspend fun profile(id: String) = profile
    }, initialProfileId = profile.id) }
    private fun starNodes(kind: String) = compose.onAllNodes(hasTestTag("star_$kind"), useUnmergedTree = true)
    private fun stars(kind: String) = starNodes(kind).fetchSemanticsNodes().size

    @Test fun theProfileShowsItsRatingInHalfStarsWithMeanAndCount() {
        showProfile(plumber.copy(rating = 4.3, reviewCount = 12))
        val rating = compose.onNodeWithTag("profile_rating")
        rating.assert(hasText("${mean(4.3)} (12)", substring = true))
        rating.assert(androidx.compose.ui.test.hasContentDescription(res.getQuantityString(R.plurals.catalogue_rating, 12, 4.3, 12)))
        assertEquals(listOf(4, 1, 0), listOf(stars("full"), stars("half"), stars("empty")))
    }

    @Test fun aLowerRatingLeavesEmptyStars() {
        showProfile(plumber.copy(rating = 2.6, reviewCount = 3))
        compose.onNodeWithTag("profile_rating").assert(hasText("${mean(2.6)} (3)", substring = true))
        assertEquals(listOf(2, 1, 2), listOf(stars("full"), stars("half"), stars("empty")))
    }

    private fun showCard(profile: PublicProfile) = compose.setContent { TeloTheme(dark = false) { CatalogueScreen(object : Catalogue {
        override suspend fun list(trade: String?) = listOf(profile)
        override suspend fun profile(id: String) = profile
    }) } }

    /** #67: the card fills gold stars up to the mean, half a star for 4,5, and keeps mean, count and description. */
    @Test fun theCardFillsGoldStarsUpToTheRating() {
        val profile = plumber.copy(rating = 4.5, reviewCount = 12)
        showCard(profile)
        val rating = compose.onNodeWithTag("rating_${profile.id}")
        rating.assert(hasText("${mean(4.5)} (12)", substring = true))
        rating.assert(androidx.compose.ui.test.hasContentDescription(res.getQuantityString(R.plurals.catalogue_rating, 12, 4.5, 12)))
        assertEquals(listOf(4, 1, 0), listOf(stars("full"), stars("half"), stars("empty")))
    }

    @Test fun theCardLeavesTheRestOfTheStarsEmpty() {
        showCard(plumber.copy(rating = 2.2, reviewCount = 3))
        assertEquals(listOf(2, 0, 3), listOf(stars("full"), stars("half"), stars("empty")))
    }

    /** A full star is painted in the theme's gold, an empty one in its grey. */
    @Test fun theCardStarsArePaintedGoldAndGrey() {
        showCard(plumber.copy(rating = 1.0, reviewCount = 1))
        val colors = teloColors(dark = false).extended
        fun centre(kind: String) = starNodes(kind)[0].captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
        assertEquals(colors.ratingStar, centre("full"))
        assertEquals(colors.ratingStarEmpty, centre("empty"))
    }

    @Test fun aCardWithoutReviewsSaysSoWithoutStars() {
        val profile = plumber.copy(rating = null, reviewCount = 0)
        showCard(profile)
        compose.onNodeWithTag("rating_${profile.id}", useUnmergedTree = true).assert(hasText(res.getString(R.string.catalogue_no_reviews)))
        assertEquals(0, stars("full") + stars("half") + stars("empty"))
    }

    @Test fun aProfileWithoutReviewsSaysSo() {
        showProfile(plumber.copy(rating = null, reviewCount = 0))
        compose.onNodeWithTag("profile_rating").assert(hasText(res.getString(R.string.catalogue_no_reviews)))
        assertEquals(0, stars("full") + stars("half") + stars("empty"))
    }

    @Test fun noReviewsReadsSinResenas() {
        val config = Configuration(res.configuration).apply { setLocale(Locale.forLanguageTag("es")) }
        val spanish = InstrumentationRegistry.getInstrumentation().targetContext.createConfigurationContext(config).resources
        assertEquals("Sin reseñas", spanish.getString(R.string.catalogue_no_reviews))
    }
}
