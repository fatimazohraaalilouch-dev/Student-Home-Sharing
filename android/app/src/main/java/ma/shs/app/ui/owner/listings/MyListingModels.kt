package ma.shs.app.ui.owner.listings

import ma.shs.app.ui.search.RiskLevel

/** ListingStatus de docs/openapi.yaml (docs/06-etat-annonce.mmd). */
enum class OwnerListingStatus {
    DRAFT, UNDER_REVIEW, PUBLISHED, ON_HOLD, SUSPENDED;

    companion object {
        fun from(value: String?): OwnerListingStatus = entries.firstOrNull { it.name == value } ?: DRAFT
    }
}

/** ProofState de docs/openapi.yaml (docs/07-etat-justificatif.mmd). */
enum class ProofState {
    PENDING, VERIFIED, TO_COMPLETE, INCONSISTENT;

    companion object {
        fun from(value: String?): ProofState? = entries.firstOrNull { it.name == value }
    }
}

data class MyListingUi(
    val id: String,
    val title: String,
    val priceMonthly: Double,
    val city: String,
    val coverUrl: String?,
    val status: OwnerListingStatus,
    val proof: ProofState?,
    val risk: RiskLevel?
)

/** Filtres de l'écran : null = « Toutes ». Logique pure, testée sans Android. */
object MyListingsFilter {
    /** Ordre des puces, comme la maquette. */
    val ORDER: List<OwnerListingStatus?> = listOf(
        null, OwnerListingStatus.PUBLISHED, OwnerListingStatus.DRAFT,
        OwnerListingStatus.UNDER_REVIEW, OwnerListingStatus.ON_HOLD, OwnerListingStatus.SUSPENDED
    )

    fun apply(items: List<MyListingUi>, filter: OwnerListingStatus?) =
        if (filter == null) items else items.filter { it.status == filter }

    fun count(items: List<MyListingUi>, filter: OwnerListingStatus?) = apply(items, filter).size
}
