package ma.shs.app.data

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT

/** Corps de PUT /me/active-space : "TENANT" ou "OWNER". */
data class ActiveSpaceRequest(val space: String)

interface MeApi {
    @GET("me")
    suspend fun me(): UserDto

    /** Changer d'espace (docs/openapi.yaml). 403 FORBIDDEN si l'utilisateur n'a pas cet espace. */
    @PUT("me/active-space")
    suspend fun changeActiveSpace(@Body body: ActiveSpaceRequest): UserDto

    /** Active l'espace propriétaire (201 sans corps). */
    @POST("me/spaces")
    suspend fun enableOwnerSpace()
}
