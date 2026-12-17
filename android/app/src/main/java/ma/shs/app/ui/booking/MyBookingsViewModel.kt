package ma.shs.app.ui.booking

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingRepository
import ma.shs.app.data.booking.BookingScope
import javax.inject.Inject

/** Mes réservations : GET /me/bookings?scope=active|history. Un seul chargement actif à la fois. */
@HiltViewModel
class MyBookingsViewModel @Inject constructor(
    private val repository: BookingRepository
) : BaseViewModel() {

    private val _scope = MutableStateFlow(BookingScope.ACTIVE)
    val scope: StateFlow<BookingScope> = _scope

    private val _state = stateHolder<List<BookingDto>>()
    val state: StateFlow<UiState<List<BookingDto>>> = _state

    /** Nombre affiché sur la puce « En cours · n » (mis à jour à chaque chargement des réservations en cours). */
    private val _activeCount = MutableStateFlow(0)
    val activeCount: StateFlow<Int> = _activeCount

    private var loadJob: Job? = null

    fun select(scope: BookingScope) {
        if (scope == _scope.value) return
        _scope.value = scope
        refresh()
    }

    /** Annule le chargement précédent : une réponse lente ne peut pas écraser l'onglet affiché. */
    fun refresh() {
        loadJob?.cancel()
        val scope = _scope.value
        loadJob = viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val items = repository.mine(scope)
                if (scope == BookingScope.ACTIVE) _activeCount.value = items.size
                if (items.isEmpty()) UiState.Empty else UiState.Content(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
        }
    }
}