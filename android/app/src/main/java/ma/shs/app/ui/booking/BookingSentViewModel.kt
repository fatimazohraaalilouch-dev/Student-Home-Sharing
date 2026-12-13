package ma.shs.app.ui.booking

import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingRepository
import javax.inject.Inject

/** Écran « Demande envoyée » : relit la réservation créée (GET /bookings/{id}) pour afficher logement et dates. */
@HiltViewModel
class BookingSentViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: BookingRepository
) : BaseViewModel() {

    private val bookingId: String = checkNotNull(savedState["bookingId"]) { "bookingId manquant" }

    private val _booking = stateHolder<BookingDto>()
    val booking: StateFlow<UiState<BookingDto>> = _booking

    fun loadBooking(force: Boolean = false) {
        if (!force && _booking.value is UiState.Content) return
        load(_booking) { repository.detail(bookingId) }
    }
}