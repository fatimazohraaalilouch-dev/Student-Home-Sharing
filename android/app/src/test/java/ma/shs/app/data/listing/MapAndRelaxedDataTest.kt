package ma.shs.app.data.listing

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import ma.shs.app.ui.search.SearchFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapAndRelaxedDataTest {

    private fun dto(lat: Double? = 35.172, lng: Double? = -3.862) = ListingCardDto(
        id = "abc", title = "Studio", type = "STUDIO", priceMonthly = 1800.0, city = "Ajdir", distanceKm = 1.2,
        coverUrl = null, status = "PUBLISHED", proofStatus = "VERIFIED", riskLevel = "LOW",
        compatibilityPercent = 80, rank = 1, ratingAvg = null, reviewCount = null,
        latitude = lat, longitude = lng
    )

    @Test
    fun `la position de l API est gardee sur la carte`() {
        val ui = dto().toUi()
        assertEquals(35.172, ui.latitude!!, 0.0)
        assertEquals(-3.862, ui.longitude!!, 0.0)
    }

    @Test
    fun `sans position la carte n invente rien`() {
        val ui = dto(lat = null, lng = null).toUi()
        assertNull(ui.latitude)
        assertNull(ui.longitude)
    }

    @Test
    fun `la recherche par emprise envoie bbox et les criteres sans la distance`() = runTest {
        val api = mockk<ListingApi>()
        coEvery { api.searchInArea(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            SearchResultDto(listOf(dto()), 0, 50, 1)

        val page = RemoteListingRepository(api).searchInArea(SearchFilters(), "-3.95,35.2,-3.8,35.3", size = 50)

        coVerify {
            api.searchInArea("-3.95,35.2,-3.8,35.3", 500, 2000, null, null, null, null, "COMPATIBILITY", 0, 50)
        }
        assertEquals(1, page.items.size)
        assertNull(page.relaxed)
    }

    @Test
    fun `le critere assoupli par le serveur est transmis`() = runTest {
        val api = mockk<ListingApi>()
        coEvery { api.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            SearchResultDto(listOf(dto()), 0, 20, 1, relaxed = "BUDGET")

        val page = RemoteListingRepository(api).search(SearchFilters(), page = 0, size = 20)

        assertEquals("BUDGET", page.relaxed)
    }

    @Test
    fun `les points forts et de vigilance absents donnent des listes vides`() = runTest {
        val api = mockk<ListingApi>()
        coEvery { api.match("abc") } returns MatchDto(compatibilityPercent = 72, strengths = null, cautions = listOf("Il manque : Bureau"))

        val match = RemoteListingRepository(api).match("abc")

        assertEquals(emptyList<String>(), match.strengths)
        assertEquals(listOf("Il manque : Bureau"), match.cautions)
    }
}
