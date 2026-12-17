package ma.shs.app.ui.profile

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.ActiveSpaceRequest
import ma.shs.app.data.MeApi
import ma.shs.app.data.UserDto
import javax.inject.Inject

/** Valeurs de l'énumération Space de docs/openapi.yaml. */
object Space { const val TENANT = "TENANT"; const val OWNER = "OWNER" }

sealed interface SwitchResult {
    data class Done(val space: String) : SwitchResult
    /** Première bascule vers l'espace locataire sans profil : décision 10, on passe par Profil 1. */
    object NeedsTenantProfile : SwitchResult
    data class Failed(val error: AppError) : SwitchResult
}

/** Profil minimal + bascule Locataire ↔ Propriétaire (PUT /me/active-space, POST /me/spaces). */
@HiltViewModel
class SpaceViewModel @Inject constructor(private val meApi: MeApi) : BaseViewModel() {

    private val _user = stateHolder<UserDto>()
    val user: StateFlow<UiState<UserDto>> = _user

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _result = MutableStateFlow<SwitchResult?>(null)
    val result: StateFlow<SwitchResult?> = _result

    init { load(_user) { meApi.me() } }

    fun switchTo(target: String) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _result.value = try {
                val known = (_user.value as? UiState.Content)?.data?.spaces.orEmpty()
                if (target == Space.OWNER && Space.OWNER !in known) meApi.enableOwnerSpace()
                meApi.changeActiveSpace(ActiveSpaceRequest(target))
                SwitchResult.Done(target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = ErrorMapper.map(e)
                if (target == Space.TENANT && error.code == ApiErrorCode.FORBIDDEN) SwitchResult.NeedsTenantProfile
                else SwitchResult.Failed(error)
            } finally {
                _busy.value = false
            }
        }
    }

    fun resultConsumed() { _result.value = null }
}
