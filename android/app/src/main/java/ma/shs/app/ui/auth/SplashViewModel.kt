package ma.shs.app.ui.auth

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.ErrorMapper
import ma.shs.app.data.MeApi
import ma.shs.app.data.TokenStore
import javax.inject.Inject

enum class SplashDestination { ONBOARDING, TENANT_HOME, OWNER_HOME, LOGIN_EXPIRED }

/**
 * Pas de jeton -> Découverte. Sinon GET /me : accueil de l'espace actif,
 * 401 -> Connexion. Hors-ligne : on garde la session et on ouvre l'accueil étudiant.
 */
@HiltViewModel
class SplashViewModel @Inject constructor(
    private val tokens: TokenStore,
    private val meApi: MeApi
) : ViewModel() {

    suspend fun resolveDestination(): SplashDestination {
        if (tokens.refreshToken.isNullOrBlank()) return SplashDestination.ONBOARDING
        return try {
            if (meApi.me().activeSpace == "OWNER") SplashDestination.OWNER_HOME
            else SplashDestination.TENANT_HOME
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val error = ErrorMapper.map(e)
            if (error.httpStatus == 401 || error.code == ApiErrorCode.SESSION_EXPIRED)
                SplashDestination.LOGIN_EXPIRED
            else SplashDestination.TENANT_HOME
        }
    }
}