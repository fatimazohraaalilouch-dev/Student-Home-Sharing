package ma.shs.app.ui.auth

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import ma.shs.app.data.TokenStore
import javax.inject.Inject

/**
 * Décide où aller après le Splash (docs/05-navigation.mmd) :
 * session présente -> accueil, sinon -> Découverte.
 * La validité réelle du jeton est vérifiée par l'Authenticator au premier appel réseau.
 */
@HiltViewModel
class SplashViewModel @Inject constructor(
    private val tokens: TokenStore
) : ViewModel() {

    fun hasSession(): Boolean = !tokens.refreshToken.isNullOrBlank()
}
