package ma.shs.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import ma.shs.app.common.AppError
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.listing.ListingRepository
import ma.shs.app.data.tenant.CampusPoint
import ma.shs.app.data.tenant.TenantProfileRepository
import java.util.Locale
import javax.inject.Inject

/** Emprise visible de la carte, en degrés. */
data class MapBox(val minLng: Double, val minLat: Double, val maxLng: Double, val maxLat: Double) {
    /** Format du paramètre `bbox` de l'API : minLng,minLat,maxLng,maxLat (le point comme séparateur décimal). */
    fun toQuery(): String =
        String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", minLng, minLat, maxLng, maxLat)
}

/** Annonces placées sur la carte ; [selectedId] est celle dont l'aperçu est affiché. */
data class MapContent(val items: List<ListingCardUi>, val selectedId: String?) {
    val selected: ListingCardUi? get() = items.firstOrNull { it.id == selectedId }

    /** Position (à partir de 1) de la sélection dans la liste, pour « 1 / 12 ». */
    val selectedPosition: Int get() = items.indexOfFirst { it.id == selectedId } + 1
}

/**
 * Carte des annonces. Les annonces sont rechargées [DEBOUNCE_MS] après la fin du déplacement de la carte
 * (un seul appel quand l'utilisateur fait glisser la carte en continu ; l'appel précédent est annulé).
 * État : Loading avant la première emprise, Empty sans annonce dans l'emprise, Content sinon.
 */
@HiltViewModel
class MapViewModel @Inject constructor(
    private val repository: ListingRepository,
    private val profile: TenantProfileRepository
) : ViewModel() {

    private class Viewport(val box: MapBox, val filters: SearchFilters)

    private val _state = MutableStateFlow<UiState<MapContent>>(UiState.Loading)
    val state: StateFlow<UiState<MapContent>> = _state.asStateFlow()

    private val _campus = MutableStateFlow<CampusPoint?>(null)

    /** Établissement du profil (centre de départ et repère sur la carte) ; nul tant qu'il n'est pas connu. */
    val campus: StateFlow<CampusPoint?> = _campus.asStateFlow()

    private val _errors = MutableSharedFlow<AppError>(extraBufferCapacity = 1)

    /** Émet quand un chargement échoue ; les marqueurs déjà affichés restent en place. */
    val errors: SharedFlow<AppError> = _errors.asSharedFlow()

    // replay = 1 : une emprise envoyée avant que l'observation ne démarre n'est pas perdue
    private val viewport = MutableSharedFlow<Viewport>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    init {
        viewModelScope.launch { loadCampus() }
        viewModelScope.launch { observeViewport() }
    }

    /** À appeler à chaque déplacement ou zoom de la carte : seul le dernier appel d'une rafale est exécuté. */
    fun onViewportChanged(box: MapBox, filters: SearchFilters) {
        viewport.tryEmit(Viewport(box, filters))
    }

    fun select(id: String) {
        _state.value = (_state.value as? UiState.Content)?.let { UiState.Content(it.data.copy(selectedId = id)) }
            ?: return
    }

    @OptIn(FlowPreview::class)
    private suspend fun observeViewport() {
        viewport.debounce(DEBOUNCE_MS).collectLatest { load(it) }
    }

    private suspend fun load(v: Viewport) {
        try {
            val page = repository.searchInArea(v.filters, v.box.toQuery())
            // Si le serveur a assoupli un critère (aucun résultat dans le budget), ces annonces ne correspondent pas
            // à la recherche : sur la carte on ne les montre pas, pour ne pas afficher de logement hors budget.
            val items = if (page.relaxed != null) emptyList()
            else page.items.filter { it.latitude != null && it.longitude != null }
            _state.value = if (items.isEmpty()) UiState.Empty else UiState.Content(MapContent(items, keepSelection(items)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _errors.tryEmit(ErrorMapper.map(e))
            if (_state.value is UiState.Loading) _state.value = UiState.Empty
        }
    }

    /** La sélection reste si l'annonce est toujours dans l'emprise ; sinon on retombe sur la mieux classée. */
    private fun keepSelection(items: List<ListingCardUi>): String? {
        val current = (_state.value as? UiState.Content)?.data?.selectedId
        return if (items.any { it.id == current }) current else items.firstOrNull()?.id
    }

    private suspend fun loadCampus() {
        try {
            _campus.value = profile.campusPoint()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Sans l'établissement, la carte s'ouvre sur sa position par défaut
        }
    }

    companion object {
        const val DEBOUNCE_MS = 400L
    }
}
