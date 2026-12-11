package ma.shs.app.ui.search

import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.profile.ListingType
import ma.shs.app.ui.profile.TenantProfileDraft
import java.time.LocalDate

/**
 * Rayon proposé par « Élargir » : au moins le rayon par défaut, sinon +1 km, plafonné au maximum du curseur.
 * Renvoie null quand le rayon est déjà au maximum (le bouton disparaît).
 */
fun widenedDistanceKm(current: Float): Float? {
    if (current >= TenantProfileDraft.DISTANCE_MAX_KM) return null
    return minOf(TenantProfileDraft.DISTANCE_MAX_KM, maxOf(TenantProfileDraft.DEFAULT_DISTANCE_KM, current + 1f))
}

/** Tri de la recherche (paramètre `sort` de GET /listings/search). */
enum class SortOrder { COMPATIBILITY, PRICE, DISTANCE }

/**
 * Critères de la recherche. Les valeurs de départ sont celles du profil par défaut.
 * TODO(S2-B4) : partir des valeurs du tenant-profile renvoyées par l'API.
 */
data class SearchFilters(
    val budgetMin: Int = TenantProfileDraft.BUDGET_MIN,
    val budgetMax: Int = TenantProfileDraft.DEFAULT_BUDGET_MAX,
    val maxDistanceKm: Float = TenantProfileDraft.DEFAULT_DISTANCE_KM,
    val types: Set<ListingType> = emptySet(),
    val amenities: Set<Amenity> = emptySet(),
    val furnished: Boolean = false,
    val availableFrom: LocalDate? = null,
    val sort: SortOrder = SortOrder.COMPATIBILITY
) {
    /** Nombre de critères modifiés par rapport au départ : affiché dans la pastille « Filtres · n ». */
    val activeCount: Int
        get() {
            val base = SearchFilters()
            return listOf(
                budgetMin != base.budgetMin || budgetMax != base.budgetMax,
                maxDistanceKm != base.maxDistanceKm,
                types.isNotEmpty(),
                amenities.isNotEmpty(),
                furnished,
                availableFrom != null
            ).count { it }
        }
}
