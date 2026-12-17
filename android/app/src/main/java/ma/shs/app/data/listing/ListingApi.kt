package ma.shs.app.data.listing

import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Routes d'annonces et de favoris (docs/openapi.yaml, tag Listings). Le préfixe /api/v1 vient de la base Retrofit. */
interface ListingApi {

    /** Les paramètres nuls sont omis de l'URL ; [types] et [amenities] sont répétés (type=A&type=B). */
    @GET("listings/search")
    suspend fun search(
        @Query("budgetMin") budgetMin: Int?,
        @Query("budgetMax") budgetMax: Int?,
        @Query("maxDistanceKm") maxDistanceKm: Double?,
        @Query("type") types: List<String>?,
        @Query("amenities") amenities: List<String>?,
        @Query("furnished") furnished: Boolean?,
        @Query("availableFrom") availableFrom: String?,
        @Query("sort") sort: String,
        @Query("page") page: Int,
        @Query("size") size: Int
    ): SearchResultDto

    @GET("listings/{id}")
    suspend fun detail(@Path("id") id: String): ListingDetailDto

    @GET("favorites")
    suspend fun favorites(): List<ListingCardDto>

    /** Idempotent : 204 même si l'annonce est déjà en favori. */
    @PUT("favorites/{listingId}")
    suspend fun addFavorite(@Path("listingId") listingId: String)

    /** Idempotent : 204 même si l'annonce n'était pas en favori. */
    @DELETE("favorites/{listingId}")
    suspend fun removeFavorite(@Path("listingId") listingId: String)
}

/** ListingCard de l'API. Gson ignore la nullabilité Kotlin : tout champ facultatif est déclaré nullable. */
data class ListingCardDto(
    val id: String,
    val title: String?,
    val type: String?,
    val priceMonthly: Double?,
    val city: String?,
    val distanceKm: Double?,
    val coverUrl: String?,
    val status: String?,
    val proofStatus: String?,
    val riskLevel: String?,
    val compatibilityPercent: Int?,
    val rank: Int?,
    val ratingAvg: Double?,
    val reviewCount: Int?
)

/** SearchResult de l'API : [total] est le nombre de résultats toutes pages confondues. */
data class SearchResultDto(
    val items: List<ListingCardDto>?,
    val page: Int,
    val size: Int,
    val total: Long
)

/** ListingDetail de l'API : les champs d'une carte, plus la description, les équipements et les photos. */
data class ListingDetailDto(
    val id: String,
    val title: String?,
    val type: String?,
    val priceMonthly: Double?,
    val city: String?,
    val distanceKm: Double?,
    val coverUrl: String?,
    val proofStatus: String?,
    val riskLevel: String?,
    val compatibilityPercent: Int?,
    val description: String?,
    val chargesIncluded: Boolean?,
    val depositAmount: Double?,
    val availableFrom: String?,
    val surfaceM2: Double?,
    val bedrooms: Int?,
    val furnished: Boolean?,
    val amenities: List<String>?,
    val photos: List<PhotoDto>?
)

data class PhotoDto(val id: String?, val url: String?, val position: Int?, val isCover: Boolean?)
