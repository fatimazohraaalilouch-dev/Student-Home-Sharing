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
}
