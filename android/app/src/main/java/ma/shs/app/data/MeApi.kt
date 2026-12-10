package ma.shs.app.data

import retrofit2.http.GET

interface MeApi {
    @GET("me")
    suspend fun me(): UserDto
}