package ma.shs.app.ui.listing

import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.search.RiskLevel
import java.time.LocalDate

/**
 * Données de l'écran Détail de l'annonce (sous-ensemble de ListingDetail dans docs/openapi.yaml).
 * [distanceKm] est nul sans établissement dans le profil ; [risk] est nul sans indice de risque calculé.
 */
data class ListingDetailUi(
    val id: String,
    val title: String,
    val priceMonthly: Int,
    val city: String,
    val distanceKm: Double?,
    val surfaceM2: Int?,
    val furnished: Boolean,
    val verified: Boolean,
    val risk: RiskLevel?,
    val compatibilityPercent: Int,
    val description: String?,
    val amenities: List<Amenity>,
    val photoUrls: List<String>,
    val availableFrom: LocalDate?,
    /** Points forts et de vigilance du classement ; vides tant que GET /listings/{id}/match n'a pas répondu. */
    val strengths: List<String> = emptyList(),
    val cautions: List<String> = emptyList()
)
