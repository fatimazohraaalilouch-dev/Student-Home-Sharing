package ma.shs.app.ui.booking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingRepository
import javax.inject.Inject

/** Confirmer l'annulation : relit la réservation pour l'afficher, puis POST /bookings/{id}/cancel (sans corps). */
@HiltViewModel
class BookingCancelViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: BookingRepository
) : BaseViewModel() {

    private val bookingId: String = checkNotNull(savedState["bookingId"]) { "bookingId manquant" }

    private val _booking = stateHolder<BookingDto>()
    val booking: StateFlow<UiState<BookingDto>> = _booking

    /** null = rien envoyé ; Loading = en cours ; Content = annulée ; Error = refus du serveur. */
    private val _result = MutableStateFlow<UiState<BookingDto>?>(null)
    val result: StateFlow<UiState<BookingDto>?> = _result

    fun loadBooking() {
        if (_booking.value is UiState.Content) return
        load(_booking) { repository.detail(bookingId) }
    }

    fun confirm() {
        if (_result.value is UiState.Loading) return
        viewModelScope.launch {
            _result.value = UiState.Loading
            _result.value = try {
                UiState.Content(repository.cancel(bookingId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
        }
    }
}