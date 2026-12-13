package ma.shs.app.ui.owner.listings

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.owner.OwnerListingRepository
import javax.inject.Inject

/** « Mes annonces » : GET /me/listings, 4 états (chargement, contenu, vide, erreur) + filtre par statut. */
@HiltViewModel
class MyListingsViewModel @Inject constructor(
    private val repository: OwnerListingRepository
) : BaseViewModel() {

    private val _state = stateHolder<List<MyListingUi>>()
    val state: StateFlow<UiState<List<MyListingUi>>> = _state

    private val _filter = MutableStateFlow<OwnerListingStatus?>(null)
    val filter: StateFlow<OwnerListingStatus?> = _filter

    init { refresh() }

    fun refresh() = load(_state, isEmpty = { it.isEmpty() }) { repository.myListings() }

    /** Au retour d'un autre écran (publication) : met la liste à jour sans écran de chargement. */
    fun refreshQuietly() {
        if (_state.value is UiState.Loading) return
        viewModelScope.launch {
            try {
                val items = repository.myListings()
                _state.value = if (items.isEmpty()) UiState.Empty else UiState.Content(items)
            } catch (e: CancellationException) { throw e
            } catch (e: Throwable) {
                // On garde la liste affichée ; une erreur n'est montrée qu'au chargement initial
                if (_state.value !is UiState.Content) _state.value = UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    fun setFilter(status: OwnerListingStatus?) { _filter.value = status }
}
