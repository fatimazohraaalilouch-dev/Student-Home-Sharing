package ma.shs.app.ui.listing

import androidx.lifecycle.SavedStateHandle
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
import javax.inject.Inject

/** Détail d'une annonce. L'identifiant vient de l'argument de navigation [ARG_LISTING_ID]. */
@HiltViewModel
class ListingDetailViewModel @Inject constructor(
    private val repository: ListingRepository,
    savedState: SavedStateHandle
) : ViewModel() {

    private val listingId: String = checkNotNull(savedState.get<String>(ARG_LISTING_ID)) { "listingId manquant" }

    private val _state = MutableStateFlow<UiState<ListingDetailUi>>(UiState.Loading)
    val state: StateFlow<UiState<ListingDetailUi>> = _state.asStateFlow()

    private val _favorite = MutableStateFlow(false)
    val favorite: StateFlow<Boolean> = _favorite.asStateFlow()

    private val _favoriteErrors = MutableSharedFlow<AppError>(extraBufferCapacity = 1)
    val favoriteErrors: SharedFlow<AppError> = _favoriteErrors.asSharedFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                UiState.Content(repository.detail(listingId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
            loadMatch()
            loadFavoriteFlag()
        }
    }

    /** Cœur immédiat, puis appel réseau ; en cas d'échec le cœur revient à son état d'avant. */
    fun toggleFavorite() {
        val wasFavorite = _favorite.value
        _favorite.value = !wasFavorite
        viewModelScope.launch {
            try {
                repository.setFavorite(listingId, !wasFavorite)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _favorite.value = wasFavorite
                _favoriteErrors.tryEmit(ErrorMapper.map(e))
            }
        }
    }

    /** Points forts et de vigilance du classement : un échec (service de classement arrêté) ne cache pas l'annonce. */
    private suspend fun loadMatch() {
        val detail = (_state.value as? UiState.Content)?.data ?: return
        try {
            val match = repository.match(listingId)
            _state.value = UiState.Content(detail.copy(strengths = match.strengths, cautions = match.cautions))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Les listes restent vides : l'écran n'affiche alors pas les deux blocs
        }
    }

    private suspend fun loadFavoriteFlag() {
        try {
            _favorite.value = listingId in repository.favoriteIds()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Sans la liste, le cœur reste vide ; l'affichage de l'annonce n'en dépend pas
        }
    }

    companion object {
        const val ARG_LISTING_ID = "listingId"
    }
}
