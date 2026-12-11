package ma.shs.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/**
 * État partagé par Explorer, Filtres, Chargement, Résultats et Aucun résultat (portée : graphe nav_tenant).
 * Données d'exemple pour l'instant ; S2-B4 le branche à l'API (page, erreurs, pagination).
 */
@HiltViewModel
class SearchFiltersViewModel @Inject constructor() : ViewModel() {

    private val _filters = MutableStateFlow(SearchFilters())
    val filters: StateFlow<SearchFilters> = _filters.asStateFlow()

    /** Favoris posés localement. TODO(S2-B4) : PUT/DELETE /favorites/{id}, optimiste. */
    private val favorites = MutableStateFlow<Set<String>>(emptySet())

    val results: StateFlow<List<ListingCardUi>> = combine(_filters, favorites) { f, fav ->
        SampleListings.search(f).map { it.copy(favorite = it.id in fav) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SampleListings.search(SearchFilters()))

    fun update(transform: (SearchFilters) -> SearchFilters) = _filters.update(transform)

    fun reset() {
        _filters.value = SearchFilters()
    }

    fun toggleFavorite(id: String) = favorites.update { if (id in it) it - id else it + id }
}
