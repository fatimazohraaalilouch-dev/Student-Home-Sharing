package ma.shs.app.data.owner

import okhttp3.MultipartBody
import retrofit2.http.*

/** Champs nuls omis à l'envoi : PATCH partiel (décision 34). */
data class ListingDraftDto(
    val title: String? = null, val description: String? = null, val type: String? = null,
    val priceMonthly: Double? = null, val chargesIncluded: Boolean? = null, val depositAmount: Double? = null,
    val availableFrom: String? = null, val surfaceM2: Double? = null, val bedrooms: Int? = null,
    val furnished: Boolean? = null, val amenities: List<String>? = null,
    val addressText: String? = null, val city: String? = null,
    val latitude: Double? = null, val longitude: Double? = null, val draftStep: Int? = null
)
data class PhotoDto(val id: String, val url: String, val position: Int, val isCover: Boolean)
data class ListingDetailDto(val id: String, val status: String?, val distanceKm: Double?, val photos: List<PhotoDto>?)
data class PhotoOrderDto(val photoIds: List<String>)

/** Schéma ListingCard de docs/openapi.yaml, limité aux champs de « Mes annonces ». */
data class MyListingDto(
    val id: String,
    val title: String? = null,
    val type: String? = null,
    val priceMonthly: Double? = null,
    val city: String? = null,
    val coverUrl: String? = null,
    val status: String? = null,
    val proofStatus: String? = null,
    val riskLevel: String? = null
)

interface OwnerApi {
    @GET("me/listings") suspend fun list(): List<MyListingDto>
    @POST("me/listings") suspend fun create(@Body body: ListingDraftDto): ListingDetailDto
    @PATCH("me/listings/{id}") suspend fun update(@Path("id") id: String, @Body body: ListingDraftDto): ListingDetailDto
    @Multipart @POST("me/listings/{id}/photos")
    suspend fun addPhoto(@Path("id") id: String, @Part file: MultipartBody.Part): PhotoDto
    @DELETE("me/listings/{id}/photos") suspend fun deletePhoto(@Path("id") id: String, @Query("photoId") photoId: String)
    @PUT("me/listings/{id}/photos/order") suspend fun order(@Path("id") id: String, @Body body: PhotoOrderDto)
    @POST("me/listings/{id}/submit") suspend fun submit(@Path("id") id: String): ListingDetailDto
}
