package ma.shs.app.ui.auth

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.data.AuthApi
import ma.shs.app.data.LoginRequest
import ma.shs.app.data.TokenStore
import javax.inject.Inject

/** Bandeau affiché au-dessus du formulaire. */
enum class LoginBanner { NONE, SESSION_EXPIRED, INVALID_CREDENTIALS, OTHER_ERROR }

/** Le mot de passe n'est jamais gardé dans l'état. */
data class LoginUiState(
    val loading: Boolean = false,
    /** Variante « Session expirée » : titres et bouton de reconnexion. */
    val reconnect: Boolean = false,
    val banner: LoginBanner = LoginBanner.NONE,
    val error: AppError? = null,
    val emailError: Boolean = false,
    val passwordError: Boolean = false
)

sealed interface LoginEvent {
    object LoggedIn : LoginEvent
}

/** Connexion : POST /auth/login (docs/openapi.yaml), jetons gardés dans TokenStore. */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authApi: AuthApi,
    private val tokens: TokenStore
) : BaseViewModel() {

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state

    private val _events = Channel<LoginEvent>(Channel.BUFFERED)
    val events: Flow<LoginEvent> = _events.receiveAsFlow()

    private var started = false

    /** À appeler une fois à l'ouverture de l'écran (sans effet après une rotation). */
    fun start(sessionExpired: Boolean) {
        if (started) return
        started = true
        if (sessionExpired) {
            _state.update { it.copy(reconnect = true, banner = LoginBanner.SESSION_EXPIRED) }
        }
    }

    fun onFieldEdited() {
        _state.update { it.copy(emailError = false, passwordError = false) }
    }

    fun submit(email: String, password: String) {
        if (_state.value.loading) return

        val errors = LoginValidator.validate(email, password)
        if (errors.hasAny) {
            _state.update { it.copy(emailError = errors.email, passwordError = errors.password) }
            return
        }

        _state.update {
            it.copy(loading = true, emailError = false, passwordError = false)
        }
        viewModelScope.launch {
            try {
                val result = authApi.login(LoginRequest(email.trim(), password))
                tokens.accessToken = result.accessToken
                tokens.refreshToken = result.refreshToken
                _state.update { it.copy(loading = false, banner = LoginBanner.NONE, error = null) }
                _events.send(LoginEvent.LoggedIn)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = ErrorMapper.map(e)
                // Sur /auth/login, un 401 veut dire « identifiants invalides », même sans code dans le corps.
                val invalid = error.code == ApiErrorCode.INVALID_CREDENTIALS || error.httpStatus == 401
                _state.update {
                    it.copy(
                        loading = false,
                        banner = if (invalid) LoginBanner.INVALID_CREDENTIALS else LoginBanner.OTHER_ERROR,
                        error = error
                    )
                }
            }
        }
    }
}
