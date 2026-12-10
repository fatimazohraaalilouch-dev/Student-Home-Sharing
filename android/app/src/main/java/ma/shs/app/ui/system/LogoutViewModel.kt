package ma.shs.app.ui.system

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import ma.shs.app.common.BaseViewModel
import ma.shs.app.data.AuthRepository
import javax.inject.Inject

@HiltViewModel
class LogoutViewModel @Inject constructor(
    private val auth: AuthRepository
) : BaseViewModel() {

    /** Révoque la session côté serveur (si possible), efface les jetons, puis appelle [onDone]. */
    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            auth.logout()
            onDone()
        }
    }
}