package ma.shs.app.data

import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import javax.inject.Inject
import javax.inject.Provider

/** Seules ces routes d'authentification se passent de jeton. */
private val PUBLIC_AUTH_PATHS = listOf(
    "/auth/login", "/auth/register", "/auth/refresh", "/auth/password-reset"
)

class BearerInterceptor @Inject constructor(private val tokens: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val token = tokens.accessToken
        val path = req.url.encodedPath
        val isPublic = PUBLIC_AUTH_PATHS.any { path.endsWith(it) }
        val withAuth = if (token != null && !isPublic && req.header("Authorization") == null)
            req.newBuilder().header("Authorization", "Bearer $token").build() else req
        return chain.proceed(withAuth)
    }
}

/**
 * Sur 401, tente un refresh. Si le serveur refuse le refresh, vide les jetons et prévient
 * SessionManager : MainActivity affiche « Session expirée ».
 * Un problème réseau ne déconnecte pas l'utilisateur.
 */
class TokenAuthenticator @Inject constructor(
    private val tokens: TokenStore,
    private val authApi: Provider<AuthApi>,
    private val sessionManager: SessionManager
) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.url.encodedPath.contains("/auth/")) return null
        val refresh = tokens.refreshToken ?: return null
        val result = try {
            authApi.get().refresh(RefreshRequest(refresh)).execute()
        } catch (e: IOException) {
            return null
        }
        val body = result.body()
        if (!result.isSuccessful || body == null) {
            tokens.clear()
            sessionManager.notifyExpired()
            return null
        }
        tokens.accessToken = body.accessToken
        tokens.refreshToken = body.refreshToken
        return response.request.newBuilder().header("Authorization", "Bearer ${body.accessToken}").build()
    }
}