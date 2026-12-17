package ma.shs.app.ui.feedback

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.feedback.FeedbackRepository
import ma.shs.app.data.feedback.ReportReason
import javax.inject.Inject

/**
 * Signalement d'une annonce : un motif obligatoire (ReportReason), des détails facultatifs,
 * puis POST /listings/{id}/reports. Les détails ne sont jamais journalisés.
 */
@HiltViewModel
class ReportViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: FeedbackRepository
) : ViewModel() {

    private val listingId: String = checkNotNull(savedState["listingId"]) { "listingId manquant" }

    private val _reason = MutableStateFlow<ReportReason?>(null)
    val reason: StateFlow<ReportReason?> = _reason

    /** null = rien envoyé ; Loading = en cours ; Content = envoyé (avec le motif) ; Error = refus. */
    private val _result = MutableStateFlow<UiState<ReportReason>?>(null)
    val result: StateFlow<UiState<ReportReason>?> = _result

    private var details: String = ""

    fun select(reason: ReportReason) {
        _reason.value = reason
        // Une erreur affichée concernait l'envoi précédent : on l'efface dès que l'utilisateur change quelque chose.
        if (_result.value is UiState.Error) _result.value = null
    }

    fun setDetails(text: String) {
        details = text.take(MAX_DETAILS)
    }

    fun submit() {
        val chosen = _reason.value ?: return
        if (_result.value is UiState.Loading || _result.value is UiState.Content) return
        viewModelScope.launch {
            _result.value = UiState.Loading
            _result.value = try {
                repository.report(listingId, chosen, details)
                UiState.Content(chosen)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    companion object {
        /** Limite du contrat (ReportRequest.details). */
        const val MAX_DETAILS = 1000
    }
}
