package ma.shs.app.data.listing

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import ma.shs.app.ui.search.RiskLevel
import ma.shs.app.ui.search.SearchFilters
import ma.shs.app.ui.search.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ListingMappingTest {

    private fun dto(
        proofStatus: String? = "VERIFIED", riskLevel: String? = "LOW",
        distanceKm: Double? = 1.2, price: Double? = 1800.0
    ) = ListingCardDto(
        id = "abc", title = "Studio", type = "STUDIO", priceMonthly = price, city = "Ajdir",
        distanceKm = distanceKm, coverUrl = "https://x/y.jpg", status = "PUBLISHED",
        proofStatus = proofStatus, riskLevel = riskLevel, compatibilityPercent = 80, rank = 3,
        ratingAvg = null, reviewCount = null
    )

    @Test
    fun `une annonce complete garde ses valeurs`() {
        val ui = dto().toUi()
        assertEquals("abc", ui.id)
        assertEquals(1800, ui.priceMonthly)
        assertEquals(1.2, ui.distanceKm!!, 0.0)
        assertEquals(3, ui.rank)
        assertEquals(RiskLevel.LOW, ui.risk)
        assertTrue(ui.verified)
    }

    @Test
    fun `sans etablissement la distance reste nulle`() {
        assertNull(dto(distanceKm = null).toUi().distanceKm)
    }

    @Test
    fun `seul le statut VERIFIED donne la pastille verifie`() {
        assertFalse(dto(proofStatus = "PENDING").toUi().verified)
        assertFalse(dto(proofStatus = null).toUi().verified)
    }

    @Test
    fun `un risque absent ou inconnu n affiche pas de pastille`() {
        assertNull(dto(riskLevel = null).toUi().risk)
        assertNull(dto(riskLevel = "???").toUi().risk)
        assertEquals(RiskLevel.HIGH, dto(riskLevel = "HIGH").toUi().risk)
    }

    @Test
    fun `la recherche envoie les criteres au format de l API`() = runTest {
        val api = mockk<ListingApi>()
        coEvery { api.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            SearchResultDto(listOf(dto()), 0, 20, 1)
        val filters = SearchFilters(
            budgetMin = 500, budgetMax = 1500, maxDistanceKm = 2f,
            types = setOf(ListingType.STUDIO, ListingType.ROOM),
            amenities = setOf(Amenity.WIFI), furnished = true,
            availableFrom = LocalDate.of(2026, 9, 1), sort = SortOrder.PRICE
        )

        val page = RemoteListingRepository(api).search(filters, page = 2, size = 20)

        coVerify {
            api.search(500, 1500, 2.0, listOf("ROOM", "STUDIO"), listOf("WIFI"), true, "2026-09-01", "PRICE", 2, 20)
        }
        assertEquals(1, page.total)
        assertEquals(1, page.items.size)
    }

    @Test
    fun `les criteres vides sont omis de la requete`() = runTest {
        val api = mockk<ListingApi>()
        coEvery { api.search(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            SearchResultDto(null, 0, 20, 0)

        val page = RemoteListingRepository(api).search(SearchFilters(), page = 0, size = 20)

        coVerify { api.search(500, 2000, 3.0, null, null, null, null, "COMPATIBILITY", 0, 20) }
        assertTrue(page.items.isEmpty())
    }
}

class ListingDetailMappingTest {

    private fun dto(photos: List<PhotoDto>? = null, amenities: List<String>? = null) = ListingDetailDto(
        id = "abc", title = "Studio", type = "STUDIO", priceMonthly = 1800.0, city = "Ajdir", distanceKm = null,
        coverUrl = "https://x/cover.jpg", proofStatus = "VERIFIED", riskLevel = "MEDIUM", compatibilityPercent = 80,
        description = "  ", chargesIncluded = null, depositAmount = null, availableFrom = "2026-09-01",
        surfaceM2 = 18.0, bedrooms = null, furnished = true, amenities = amenities, photos = photos
    )

    @Test
    fun `la couverture passe devant puis les photos suivent par position`() {
        val ui = dto(
            photos = listOf(
                PhotoDto("1", "https://x/b.jpg", 2, false),
                PhotoDto("2", "https://x/a.jpg", 1, false),
                PhotoDto("3", "https://x/c.jpg", 3, true)
            )
        ).toUi()

        assertEquals(listOf("https://x/c.jpg", "https://x/a.jpg", "https://x/b.jpg"), ui.photoUrls)
    }

    @Test
    fun `sans photo detaillee on garde la couverture de la carte`() {
        assertEquals(listOf("https://x/cover.jpg"), dto(photos = null).toUi().photoUrls)
    }

    @Test
    fun `les equipements inconnus sont ignores`() {
        val ui = dto(amenities = listOf("WIFI", "JACUZZI", "DESK")).toUi()

        assertEquals(listOf(Amenity.WIFI, Amenity.DESK), ui.amenities)
    }

    @Test
    fun `une description blanche devient nulle et la date est lue`() {
        val ui = dto().toUi()

        assertNull(ui.description)
        assertEquals(LocalDate.of(2026, 9, 1), ui.availableFrom)
        assertEquals(18, ui.surfaceM2)
        assertEquals(RiskLevel.MEDIUM, ui.risk)
        assertTrue(ui.furnished)
    }

    @Test
    fun `une date illisible ne plante pas`() {
        assertNull(dto().copy(availableFrom = "bientôt").toUi().availableFrom)
    }
}
