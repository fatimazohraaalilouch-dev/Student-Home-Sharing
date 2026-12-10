package ma.shs.app.data

import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

data class LoginRequest(val email: String, val password: String)
data class RegisterRequest(
    val email: String,
    val password: String,
    val fullName: String,
    val phone: String? = null
)
data class RefreshRequest(val refreshToken: String)
data class PasswordResetRequest(val email: String)

/** Utilisateur renvoyé par l'API (schéma User de docs/openapi.yaml). */
data class UserDto(
    val id: String? = null,
    val email: String? = null,
    val fullName: String? = null,
    val phone: String? = null,
    val avatarUrl: String? = null,
    val preferredLanguage: String? = null,
    /** "TENANT" ou "OWNER". */
    val activeSpace: String? = null,
    val spaces: List<String>? = null
)

data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val user: UserDto? = null
)

interface AuthApi {
    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): AuthTokens

    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): AuthTokens

    /** Appel synchrone, utilisé par l'Authenticator. */
    @POST("auth/refresh")
    fun refresh(@Body body: RefreshRequest): Call<AuthTokens>

    /** Ce client n'a pas d'intercepteur : le jeton est passé à la main par AuthRepository. */
    @POST("auth/logout")
    suspend fun logout(@Header("Authorization") bearer: String)

    @POST("auth/password-reset")
    suspend fun passwordReset(@Body body: PasswordResetRequest)
}