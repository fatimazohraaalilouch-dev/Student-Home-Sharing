package ma.shs.app.data

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.PUT
import retrofit2.http.Query

/** Schéma TenantProfile de docs/openapi.yaml (noms identiques, camelCase). */
data class TenantProfileDto(
    val establishmentId: String,
    val budgetMin: Double? = null,
    val budgetMax: Double,
    val maxDistanceKm: Double,
    val preferredTypes: List<String> = emptyList(),
    val requiredAmenities: List<String> = emptyList(),
    val importanceBudget: Int? = null,
    val importanceDistance: Int? = null,
    val importanceAmenities: Int? = null,
    val importanceRating: Int? = null
)

/** Schéma Establishment de docs/openapi.yaml. */
data class EstablishmentDto(
    val id: String,
    val name: String,
    val universityName: String? = null,
    val addressText: String? = null,
    val city: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

/** Schéma UserUpdate : un champ null n'est pas envoyé (Gson ignore les null), donc non modifié côté serveur. */
data class UserUpdateDto(val preferredLanguage: String? = null)

interface TenantApi {
    /** 404 à la première ouverture : le profil n'existe pas encore. */
    @GET("me/tenant-profile")
    suspend fun getProfile(): TenantProfileDto

    @PUT("me/tenant-profile")
    suspend fun saveProfile(@Body body: TenantProfileDto): TenantProfileDto

    /** Le paramètre s'appelle `query` dans docs/openapi.yaml. */
    @GET("establishments")
    suspend fun establishments(@Query("query") query: String?): List<EstablishmentDto>
}

interface UserApi {
    @PATCH("me")
    suspend fun update(@Body body: UserUpdateDto)
}
