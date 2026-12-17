package ma.shs.app.ui.listing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.AppError
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.listing.ListingRepository
import ma.shs.app.ui.search.ListingCardUi
import javax.inject.Inject

/** Liste des favoris : Loading, Content, Empty (état vide de la maquette) ou Error. */
@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val repository: ListingRepository
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<List<ListingCardUi>>>(UiState.Loading)
    val state: StateFlow<UiState<List<ListingCardUi>>> = _state.asStateFlow()

    private val _errors = MutableSharedFlow<AppError>(extraBufferCapacity = 1)
    val errors: SharedFlow<AppError> = _errors.asSharedFlow()

    private var job: Job? = null

    init {
        refresh()
    }

    /**
     * Recharge la liste. Les cartes déjà affichées restent visibles pendant le rechargement :
     * l'écran se met à jour à chaque retour (un favori a pu être ajouté ailleurs).
     */
    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            if (_state.value !is UiState.Content) _state.value = UiState.Loading
            _state.value = try {
                val items = repository.favorites()
                if (items.isEmpty()) UiState.Empty else UiState.Content(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Une liste déjà affichée vaut mieux qu'une erreur pour un simple rafraîchissement
                (_state.value as? UiState.Content<List<ListingCardUi>>) ?: UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    /** Retire un favori : la carte disparaît tout de suite ; si le serveur refuse, la liste est rechargée. */
    fun remove(id: String) {
        val current = (_state.value as? UiState.Content<List<ListingCardUi>>)?.data ?: return
        job?.cancel()
        val remaining = current.filter { it.id != id }
        _state.value = if (remaining.isEmpty()) UiState.Empty else UiState.Content(remaining)
        viewModelScope.launch {
            try {
                repository.setFavorite(id, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _errors.tryEmit(ErrorMapper.map(e))
                refresh()
            }
        }
    }
}
