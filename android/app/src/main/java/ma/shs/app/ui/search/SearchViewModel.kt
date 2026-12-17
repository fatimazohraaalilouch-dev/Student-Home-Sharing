package ma.shs.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ma.shs.app.common.AppError
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.listing.ListingRepository
import javax.inject.Inject

/** Résultats déjà chargés. [total] compte toutes les pages ; [items] seulement celles reçues. */
data class SearchContent(
    val items: List<ListingCardUi>,
    val total: Int,
    /** BUDGET ou DISTANCE si le serveur a assoupli ce critère faute de résultat ; nul sinon. */
    val relaxed: String? = null
) {
    val hasMore: Boolean get() = items.size < total
}

/**
 * État partagé par Explorer, Filtres, Chargement, Résultats et Aucun résultat (portée : graphe nav_tenant).
 * Les critères restent modifiables sans réseau ; la recherche ne part que sur [refresh] (écran Chargement,
 * ouverture d'Explorer), ce qui évite un appel à chaque mouvement de curseur.
 */
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: ListingRepository
) : ViewModel() {

    private val _filters = MutableStateFlow(SearchFilters())
    val filters: StateFlow<SearchFilters> = _filters.asStateFlow()

    private val _state = MutableStateFlow<UiState<SearchContent>>(UiState.Loading)
    val state: StateFlow<UiState<SearchContent>> = _state.asStateFlow()

    private val _favoriteErrors = MutableSharedFlow<AppError>(extraBufferCapacity = 1)

    /** Émet quand l'ajout ou le retrait d'un favori a échoué (le cœur est alors remis dans son état d'avant). */
    val favoriteErrors: SharedFlow<AppError> = _favoriteErrors.asSharedFlow()

    private val favoriteIds = MutableStateFlow<Set<String>>(emptySet())
    private var searchJob: Job? = null

    /**
     * Nombre de logements pour les critères en cours d'édition (bouton « Afficher les n logements »).
     * Null tant qu'il n'est pas connu ou si l'appel échoue : le bouton garde alors un libellé sans nombre.
     */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val previewTotal: StateFlow<Int?> = _filters
        .debounce(PREVIEW_DEBOUNCE_MS)
        .mapLatest { f ->
            try {
                repository.search(f, 0, 1).total
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                null
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    init {
        refresh()
        reloadFavorites()
    }

    fun update(transform: (SearchFilters) -> SearchFilters) = _filters.update(transform)

    fun reset() {
        _filters.value = SearchFilters()
    }

    /** Relance la recherche depuis la première page avec les critères actuels. */
    fun refresh() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val page = repository.search(_filters.value, 0)
                if (page.items.isEmpty()) UiState.Empty
                else UiState.Content(SearchContent(withFavorites(page.items), page.total, page.relaxed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    /** Charge la page suivante (défilement infini). Sans effet s'il n'y en a pas ou si un appel est en cours. */
    fun loadMore() {
        val current = (_state.value as? UiState.Content)?.data ?: return
        if (!current.hasMore || searchJob?.isActive == true) return
        val nextPage = current.items.size / ListingRepository.PAGE_SIZE
        searchJob = viewModelScope.launch {
            try {
                val page = repository.search(_filters.value, nextPage)
                _state.update { s ->
                    val latest = (s as? UiState.Content)?.data ?: return@update s
                    UiState.Content(
                        SearchContent(
                            items = (latest.items + withFavorites(page.items)).distinctBy { it.id },
                            total = page.total,
                            relaxed = latest.relaxed
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // La liste déjà affichée reste en place ; le prochain défilement réessaie
            }
        }
    }

    /** Cœur immédiat, puis appel réseau ; en cas d'échec le cœur revient à son état d'avant. */
    fun toggleFavorite(id: String) {
        val wasFavorite = id in favoriteIds.value
        setLocalFavorite(id, !wasFavorite)
        viewModelScope.launch {
            try {
                repository.setFavorite(id, !wasFavorite)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                setLocalFavorite(id, wasFavorite)
                _favoriteErrors.tryEmit(ErrorMapper.map(e))
            }
        }
    }

    /** Relit les favoris du serveur : appelé au retour sur Explorer ou Résultats (le détail a pu en changer). */
    fun reloadFavorites() {
        viewModelScope.launch {
            try {
                favoriteIds.value = repository.favoriteIds()
                _state.update { s -> if (s is UiState.Content) UiState.Content(s.data.copy(items = withFavorites(s.data.items))) else s }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Sans la liste, les cœurs restent vides ; la recherche n'en dépend pas
            }
        }
    }

    private fun setLocalFavorite(id: String, favorite: Boolean) {
        favoriteIds.update { if (favorite) it + id else it - id }
        _state.update { s ->
            if (s is UiState.Content) {
                UiState.Content(s.data.copy(items = s.data.items.map { if (it.id == id) it.copy(favorite = favorite) else it }))
            } else s
        }
    }

    private fun withFavorites(items: List<ListingCardUi>) = items.map { it.copy(favorite = it.id in favoriteIds.value) }

    private companion object {
        const val PREVIEW_DEBOUNCE_MS = 400L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
