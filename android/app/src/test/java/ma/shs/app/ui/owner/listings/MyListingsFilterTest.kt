package ma.shs.app.ui.owner.listings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MyListingsFilterTest {

    private fun item(id: String, status: OwnerListingStatus) = MyListingUi(
        id = id, title = id, priceMonthly = 1000.0, city = "Al Hoceïma", coverUrl = null,
        status = status, proof = null, risk = null
    )

    private val items = listOf(
        item("a", OwnerListingStatus.PUBLISHED),
        item("b", OwnerListingStatus.DRAFT),
        item("c", OwnerListingStatus.DRAFT)
    )

    @Test fun `toutes renvoie tout`() = assertEquals(3, MyListingsFilter.count(items, null))

    @Test fun `filtre par statut`() {
        assertEquals(1, MyListingsFilter.count(items, OwnerListingStatus.PUBLISHED))
        assertEquals(2, MyListingsFilter.count(items, OwnerListingStatus.DRAFT))
        assertEquals(0, MyListingsFilter.count(items, OwnerListingStatus.SUSPENDED))
    }

    @Test fun `statut inconnu devient brouillon`() = assertEquals(OwnerListingStatus.DRAFT, OwnerListingStatus.from("???"))

    @Test fun `justificatif absent`() = assertNull(ProofState.from(null))
}
