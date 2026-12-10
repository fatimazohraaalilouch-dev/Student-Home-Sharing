package ma.shs.app.data

import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

interface AuthRepository {
    suspend fun login(email: String, password: String): UserDto?
    suspend fun register(fullName: String, email: String, password: String, phone: String?): UserDto?

    /** Révoque côté serveur si possible, puis efface toujours les jetons locaux. */
    suspend fun logout()
}

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val api: AuthApi,
    private val tokens: TokenStore
) : AuthRepository {

    override suspend fun login(email: String, password: String): UserDto? {
        val result = api.login(LoginRequest(email.trim(), password))
        save(result)
        return result.user
    }

    override suspend fun register(
        fullName: String, email: String, password: String, phone: String?
    ): UserDto? {
        val result = api.register(RegisterRequest(email.trim(), password, fullName.trim(), phone))
        save(result)
        return result.user
    }

    override suspend fun logout() {
        val access = tokens.accessToken
        try {
            if (access != null) api.logout("Bearer $access")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Pas de réseau ou jeton déjà invalide : on se déconnecte quand même en local.
        } finally {
            tokens.clear()
        }
    }

    private fun save(result: AuthTokens) {
        tokens.accessToken = result.accessToken
        tokens.refreshToken = result.refreshToken
    }
}