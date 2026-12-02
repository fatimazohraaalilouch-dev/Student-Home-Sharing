package ma.shs.app.ui.signup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.BaseViewModel
import ma.shs.app.data.UserRepository
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * État commun des écrans Inscription, Rôle et Langue (partagé par le graphe nav_signup).
 * Seule la langue part au serveur (PATCH /me, S1-13). L'envoi du formulaire (POST /auth/register) relève de S1-12.
 */
class SignupViewModel(
    private val users: UserRepository,
    private val context: CoroutineContext = EmptyCoroutineContext
) : BaseViewModel() {

    private val _errors = MutableStateFlow(RegisterErrors())
    val errors: StateFlow<RegisterErrors> = _errors

    private val _space = MutableStateFlow(AccountSpace.TENANT)
    val space: StateFlow<AccountSpace> = _space

    private val _language = MutableStateFlow(AppLanguage.FR)
    val language: StateFlow<AppLanguage> = _language

    /** Formulaire validé, gardé pour l'envoi en S1-13. */
    var validForm: RegisterForm? = null
        private set

    /** Vérifie le formulaire ; renvoie true s'il est valide. */
    fun submit(form: RegisterForm): Boolean {
        val result = SignupValidator.validate(form)
        _errors.value = result
        validForm = if (result.hasAny) null else form
        return !result.hasAny
    }

    fun selectSpace(space: AccountSpace) {
        _space.value = space
    }

    fun selectLanguage(language: AppLanguage) {
        _language.value = language
    }

    /**
     * Enregistre la langue choisie côté serveur. Sans effet bloquant : la langue est déjà appliquée à l'app,
     * et un échec (hors-ligne, session absente) ne doit pas empêcher de continuer l'inscription.
     */
    fun saveLanguage() {
        val code = _language.value.code
        viewModelScope.launch(context) {
            try {
                users.saveLanguage(code)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Volontairement ignoré (voir ci-dessus).
            }
        }
    }
}

class SignupViewModelFactory(private val users: UserRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SignupViewModel(users) as T
}
