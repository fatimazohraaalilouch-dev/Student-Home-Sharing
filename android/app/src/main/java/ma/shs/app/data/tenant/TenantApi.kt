package ma.shs.app.data.tenant

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.PUT
import retrofit2.http.Query

data class EstablishmentDto(
    val id: String, val name: String, val universityName: String?,
    val addressText: String?, val city: String?, val latitude: Double, val longitude: Double
)

data class TenantProfileDto(
    val establishmentId: String, val budgetMin: Double?, val budgetMax: Double,
    val maxDistanceKm: Double, val preferredTypes: List<String>, val requiredAmenities: List<String>,
    val importanceBudget: Int, val importanceDistance: Int,
    val importanceAmenities: Int, val importanceRating: Int
)

data class UserUpdateDto(val preferredLanguage: String)

interface TenantApi {
    @GET("establishments") suspend fun establishments(@Query("query") query: String? = null): List<EstablishmentDto>
    @GET("me/tenant-profile") suspend fun profile(): TenantProfileDto
    @PUT("me/tenant-profile") suspend fun saveProfile(@Body body: TenantProfileDto): TenantProfileDto
    @PATCH("me") suspend fun updateMe(@Body body: UserUpdateDto)
}