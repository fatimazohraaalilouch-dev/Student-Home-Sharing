package ma.shs.app.ui.signup

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.data.AuthRepository
import javax.inject.Inject

/** Le mot de passe n'est jamais gardé dans l'état. */
data class RegisterUiState(
    val loading: Boolean = false,
    /** Messages du serveur par champ (VALIDATION_ERROR) : clés email, password, fullName. */
    val fieldErrors: Map<String, String> = emptyMap()
)

sealed interface RegisterEvent {
    object Registered : RegisterEvent
    data class ShowError(val error: AppError) : RegisterEvent
}

/** Inscription : POST /auth/register. La validation locale reste dans SignupViewModel. */
@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val auth: AuthRepository
) : BaseViewModel() {

    private val _state = MutableStateFlow(RegisterUiState())
    val state: StateFlow<RegisterUiState> = _state

    private val _events = Channel<RegisterEvent>(Channel.BUFFERED)
    val events: Flow<RegisterEvent> = _events.receiveAsFlow()

    fun register(form: RegisterForm) {
        if (_state.value.loading) return
        _state.value = RegisterUiState(loading = true)
        viewModelScope.launch {
            try {
                auth.register(form.fullName, form.email, form.password, form.phone.ifBlank { null })
                _state.value = RegisterUiState()
                _events.send(RegisterEvent.Registered)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = ErrorMapper.map(e)
                val fields = if (error.code == ApiErrorCode.VALIDATION_ERROR) error.fieldErrors else emptyMap()
                _state.value = RegisterUiState(fieldErrors = fields)
                if (fields.isEmpty()) _events.send(RegisterEvent.ShowError(error))
            }
        }
    }
}