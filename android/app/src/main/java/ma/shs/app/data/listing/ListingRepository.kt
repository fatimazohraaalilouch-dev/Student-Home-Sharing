package ma.shs.app.data.listing

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ma.shs.app.ui.listing.ListingDetailUi
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.search.ListingCardUi
import ma.shs.app.ui.search.RiskLevel
import ma.shs.app.ui.search.SearchFilters
import ma.shs.app.ui.search.SortOrder
import retrofit2.Retrofit
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import javax.inject.Inject

/** Une page de résultats : [total] compte toutes les pages, [page] est numérotée à partir de 0. */
data class SearchPage(
    val items: List<ListingCardUi>,
    val page: Int,
    val total: Int,
    /** BUDGET ou DISTANCE si le serveur a assoupli ce critère ; nul sinon. */
    val relaxed: String? = null
)

/** Points forts et de vigilance d'une annonce pour le profil connecté. */
data class MatchUi(val strengths: List<String>, val cautions: List<String>)

interface ListingRepository {
    suspend fun search(filters: SearchFilters, page: Int, size: Int = PAGE_SIZE): SearchPage

    /**
     * Annonces dans l'emprise visible de la carte ([bbox] = minLng,minLat,maxLng,maxLat), avec les critères de [filters]
     * sauf la distance (l'emprise la remplace). Si le serveur a assoupli un critère, [SearchPage.relaxed] est renseigné.
     */
    suspend fun searchInArea(filters: SearchFilters, bbox: String, size: Int = MAP_LIMIT): SearchPage

    suspend fun detail(id: String): ListingDetailUi

    /** Points forts et de vigilance de l'annonce ; échoue si le service de classement est indisponible. */
    suspend fun match(id: String): MatchUi

    /** Annonces en favori, la plus récente d'abord. Les cartes sont déjà marquées « favori ». */
    suspend fun favorites(): List<ListingCardUi>

    /** Identifiants des annonces en favori de l'utilisateur. */
    suspend fun favoriteIds(): Set<String>

    suspend fun setFavorite(listingId: String, favorite: Boolean)

    companion object {
        const val PAGE_SIZE = 20

        /** Nombre maximum de marqueurs chargés pour une emprise de carte. */
        const val MAP_LIMIT = 50
    }
}

class RemoteListingRepository @Inject constructor(private val api: ListingApi) : ListingRepository {

    override suspend fun search(filters: SearchFilters, page: Int, size: Int): SearchPage {
        val result = api.search(
            budgetMin = filters.budgetMin,
            budgetMax = filters.budgetMax,
            maxDistanceKm = filters.maxDistanceKm.toDouble(),
            types = filters.types.map { it.code }.sorted().ifEmpty { null },
            amenities = filters.amenities.map { it.code }.sorted().ifEmpty { null },
            furnished = if (filters.furnished) true else null,
            availableFrom = filters.availableFrom?.format(DateTimeFormatter.ISO_LOCAL_DATE),
            sort = filters.sort.name,
            page = page,
            size = size
        )
        return SearchPage(
            items = result.items.orEmpty().map { it.toUi() },
            page = result.page,
            total = result.total.toInt(),
            relaxed = result.relaxed
        )
    }

    override suspend fun searchInArea(filters: SearchFilters, bbox: String, size: Int): SearchPage {
        val result = api.searchInArea(
            bbox = bbox,
            budgetMin = filters.budgetMin,
            budgetMax = filters.budgetMax,
            types = filters.types.map { it.code }.sorted().ifEmpty { null },
            amenities = filters.amenities.map { it.code }.sorted().ifEmpty { null },
            furnished = if (filters.furnished) true else null,
            availableFrom = filters.availableFrom?.format(DateTimeFormatter.ISO_LOCAL_DATE),
            sort = SortOrder.COMPATIBILITY.name,
            page = 0,
            size = size
        )
        return SearchPage(
            items = result.items.orEmpty().map { it.toUi() },
            page = result.page,
            total = result.total.toInt(),
            relaxed = result.relaxed
        )
    }

    override suspend fun match(id: String): MatchUi {
        val m = api.match(id)
        return MatchUi(strengths = m.strengths.orEmpty(), cautions = m.cautions.orEmpty())
    }

    override suspend fun detail(id: String): ListingDetailUi = api.detail(id).toUi()

    override suspend fun favorites(): List<ListingCardUi> = api.favorites().map { it.toUi(favorite = true) }

    override suspend fun favoriteIds(): Set<String> = api.favorites().map { it.id }.toSet()

    override suspend fun setFavorite(listingId: String, favorite: Boolean) {
        if (favorite) api.addFavorite(listingId) else api.removeFavorite(listingId)
    }
}

private fun riskOf(raw: String?): RiskLevel? = when (raw) {
    "LOW" -> RiskLevel.LOW
    "MEDIUM" -> RiskLevel.MEDIUM
    "HIGH" -> RiskLevel.HIGH
    else -> null
}

/** Conversion API → écran. Un champ absent donne une valeur neutre, jamais un plantage. */
internal fun ListingCardDto.toUi(favorite: Boolean = false) = ListingCardUi(
    id = id,
    title = title.orEmpty(),
    priceMonthly = (priceMonthly ?: 0.0).toInt(),
    city = city.orEmpty(),
    distanceKm = distanceKm,
    rank = rank ?: 0,
    compatibilityPercent = compatibilityPercent ?: 0,
    risk = riskOf(riskLevel),
    verified = proofStatus == "VERIFIED",
    coverUrl = coverUrl,
    favorite = favorite,
    latitude = latitude,
    longitude = longitude
)

/**
 * Photos dans l'ordre d'affichage : la couverture d'abord, puis par position.
 * Sans photo détaillée, on retombe sur la couverture de la carte.
 */
internal fun ListingDetailDto.toUi() = ListingDetailUi(
    id = id,
    title = title.orEmpty(),
    priceMonthly = (priceMonthly ?: 0.0).toInt(),
    city = city.orEmpty(),
    distanceKm = distanceKm,
    surfaceM2 = surfaceM2?.toInt(),
    furnished = furnished == true,
    verified = proofStatus == "VERIFIED",
    risk = riskOf(riskLevel),
    compatibilityPercent = compatibilityPercent ?: 0,
    description = description?.takeIf { it.isNotBlank() },
    amenities = amenities.orEmpty().mapNotNull { code -> Amenity.values().firstOrNull { it.code == code } },
    photoUrls = photos.orEmpty()
        .filter { !it.url.isNullOrBlank() }
        .sortedWith(compareByDescending<PhotoDto> { it.isCover == true }.thenBy { it.position ?: Int.MAX_VALUE })
        .mapNotNull { it.url }
        .ifEmpty { listOfNotNull(coverUrl) },
    availableFrom = try {
        availableFrom?.let { LocalDate.parse(it) }
    } catch (e: DateTimeParseException) {
        null
    }
)

@Module
@InstallIn(SingletonComponent::class)
abstract class ListingBindings {
    @Binds abstract fun repo(impl: RemoteListingRepository): ListingRepository

    companion object {
        @Provides fun api(retrofit: Retrofit): ListingApi = retrofit.create(ListingApi::class.java)
    }
}
