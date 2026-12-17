package ma.shs.app.ui.search

/** Niveau de risque d'une annonce (TrustLevel dans docs/openapi.yaml). */
enum class RiskLevel { LOW, MEDIUM, HIGH }

/**
 * Données affichées par la carte d'annonce (sous-ensemble de ListingCard dans docs/openapi.yaml).
 * [distanceKm] est nul tant que le profil n'a pas d'établissement ; [risk] est nul sans indice de risque calculé.
 * [reason] : phrase d'explication de la maquette, absente du contrat actuel (à proposer pour S3-B1) ; masquée si nulle.
 */
data class ListingCardUi(
    val id: String,
    val title: String,
    val priceMonthly: Int,
    val city: String,
    val distanceKm: Double?,
    val rank: Int,
    val compatibilityPercent: Int,
    val risk: RiskLevel?,
    val verified: Boolean,
    val reason: String? = null,
    val coverUrl: String? = null,
    val favorite: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null
)
