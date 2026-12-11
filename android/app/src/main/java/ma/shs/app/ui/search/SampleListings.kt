package ma.shs.app.ui.search

import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import java.time.LocalDate

/**
 * Annonces d'exemple, filtrées en mémoire comme le fera le serveur : aucun appel réseau dans S2-B3.
 * TODO(S2-B4) : supprimer au profit de GET /listings/search.
 */
object SampleListings {

    private class Sample(
        val card: ListingCardUi,
        val type: ListingType,
        val amenities: Set<Amenity>,
        val furnished: Boolean,
        val availableFrom: LocalDate
    )

    private val sept = LocalDate.of(2026, 9, 1)
    private val jan = LocalDate.of(2027, 1, 15)

    private fun card(
        n: Int, title: String, city: String, km: Double, price: Int, percent: Int,
        risk: RiskLevel = RiskLevel.LOW, verified: Boolean = true, reason: String? = null
    ) = ListingCardUi("sample-$n", title, price, city, km, 0, percent, risk, verified, reason)

    private val all = listOf(
        Sample(
            card(1, "Chambre lumineuse en colocation", "Mirador", 1.2, 1800, 94,
                reason = "Dans votre budget, à 1,2 km du campus, wifi inclus"),
            ListingType.SHARED_ROOM, setOf(Amenity.WIFI, Amenity.KITCHEN), true, sept
        ),
        Sample(
            card(2, "Studio proche du campus", "Ajdir", 0.8, 1950, 87,
                reason = "Dans votre budget, à 0,8 km du campus"),
            ListingType.STUDIO, setOf(Amenity.WIFI, Amenity.KITCHEN, Amenity.DESK), true, sept
        ),
        Sample(
            card(3, "Chambre calme près de la médina", "Al Hoceïma", 2.1, 1200, 81),
            ListingType.ROOM, setOf(Amenity.WIFI, Amenity.HOT_WATER), false, sept
        ),
        Sample(
            card(4, "Appartement deux chambres", "Sidi Abid", 2.8, 2800, 72, RiskLevel.MEDIUM, false),
            ListingType.APARTMENT,
            setOf(Amenity.WIFI, Amenity.KITCHEN, Amenity.WASHER, Amenity.AIR_CONDITIONING), true, jan
        ),
        Sample(
            card(5, "Colocation vue sur mer", "Quemado", 2.4, 1500, 79),
            ListingType.SHARED_ROOM, setOf(Amenity.WIFI, Amenity.KITCHEN, Amenity.WASHER), true, sept
        ),
        Sample(
            card(6, "Studio meublé en centre-ville", "Centre", 3.6, 2300, 66, RiskLevel.MEDIUM),
            ListingType.STUDIO, setOf(Amenity.WIFI, Amenity.HOT_WATER, Amenity.AIR_CONDITIONING), true, jan
        ),
        Sample(
            card(7, "Chambre économique", "Ajdir", 0.5, 900, 70, RiskLevel.HIGH, false),
            ListingType.ROOM, setOf(Amenity.WIFI), false, sept
        ),
        Sample(
            card(8, "Studio avec bureau", "Mirador", 1.6, 1700, 85),
            ListingType.STUDIO, setOf(Amenity.WIFI, Amenity.DESK, Amenity.HOT_WATER), false, sept
        )
    )

    /** Annonces qui respectent tous les critères obligatoires, triées, avec leur rang (1 = meilleur). */
    fun search(filters: SearchFilters): List<ListingCardUi> {
        val kept = all.filter { s ->
            s.card.priceMonthly in filters.budgetMin..filters.budgetMax &&
                s.card.distanceKm <= filters.maxDistanceKm &&
                (filters.types.isEmpty() || s.type in filters.types) &&
                s.amenities.containsAll(filters.amenities) &&
                (!filters.furnished || s.furnished) &&
                (filters.availableFrom == null || !s.availableFrom.isAfter(filters.availableFrom))
        }.map { it.card }
        val sorted = when (filters.sort) {
            SortOrder.COMPATIBILITY -> kept.sortedByDescending { it.compatibilityPercent }
            SortOrder.PRICE -> kept.sortedBy { it.priceMonthly }
            SortOrder.DISTANCE -> kept.sortedBy { it.distanceKm }
        }
        return sorted.mapIndexed { index, card -> card.copy(rank = index + 1) }
    }
}
