package ma.shs.app.ui.search

import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SearchFiltersTest {

    @Test
    fun `sans modification aucun critere n est actif`() {
        assertEquals(0, SearchFilters().activeCount)
    }

    @Test
    fun `chaque critere modifie compte pour un`() {
        val f = SearchFilters(
            budgetMax = 1500,
            maxDistanceKm = 1f,
            types = setOf(ListingType.STUDIO),
            amenities = setOf(Amenity.WIFI),
            furnished = true,
            availableFrom = LocalDate.of(2026, 9, 1)
        )
        assertEquals(6, f.activeCount)
    }

    @Test
    fun `le budget maximum exclut les annonces plus cheres`() {
        val items = SampleListings.search(SearchFilters(budgetMax = 1000))
        assertTrue(items.isNotEmpty())
        assertTrue(items.all { it.priceMonthly <= 1000 })
    }

    @Test
    fun `un budget trop bas ne donne aucun resultat`() {
        assertTrue(SampleListings.search(SearchFilters(budgetMin = 500, budgetMax = 500)).isEmpty())
    }

    @Test
    fun `les equipements demandes sont tous exiges`() {
        val items = SampleListings.search(
            SearchFilters(budgetMax = 3000, maxDistanceKm = 5f, amenities = setOf(Amenity.WIFI, Amenity.DESK))
        )
        assertEquals(setOf("sample-2", "sample-8"), items.map { it.id }.toSet())
    }

    @Test
    fun `le tri par compatibilite classe du meilleur au moins bon et numerote les rangs`() {
        val items = SampleListings.search(SearchFilters(budgetMax = 3000, maxDistanceKm = 5f))
        assertEquals(items.sortedByDescending { it.compatibilityPercent }, items)
        assertEquals((1..items.size).toList(), items.map { it.rank })
    }

    @Test
    fun `le tri par prix classe du moins cher au plus cher`() {
        val items = SampleListings.search(
            SearchFilters(budgetMax = 3000, maxDistanceKm = 5f, sort = SortOrder.PRICE)
        )
        assertEquals(items.sortedBy { it.priceMonthly }, items)
    }

    @Test
    fun `elargir propose au moins le rayon par defaut puis plus un kilometre`() {
        assertEquals(3f, widenedDistanceKm(1f)!!, 0f)
        assertEquals(3f, widenedDistanceKm(0.5f)!!, 0f)
        assertEquals(4f, widenedDistanceKm(3f)!!, 0f)
        assertEquals(5f, widenedDistanceKm(4.5f)!!, 0f)
    }

    @Test
    fun `elargir n est plus propose quand le rayon est deja au maximum`() {
        assertTrue(widenedDistanceKm(5f) == null)
    }

    @Test
    fun `la date de disponibilite exclut les logements libres plus tard`() {
        val all = SampleListings.search(SearchFilters(budgetMax = 3000, maxDistanceKm = 5f))
        val early = SampleListings.search(
            SearchFilters(budgetMax = 3000, maxDistanceKm = 5f, availableFrom = LocalDate.of(2026, 10, 1))
        )
        assertTrue(early.size < all.size)
    }
}
