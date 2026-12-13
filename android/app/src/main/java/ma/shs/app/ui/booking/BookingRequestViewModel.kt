package ma.shs.app.ui.booking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingListingDto
import ma.shs.app.data.booking.BookingRepository
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import javax.inject.Inject

/** Écran « Demander une réservation » : POST /listings/{id}/bookings, avec l'état « Conflit de dates » (409). */
@HiltViewModel
class BookingRequestViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: BookingRepository
) : BaseViewModel() {

    private val listingId: String = checkNotNull(savedState["listingId"]) { "listingId manquant" }

    private val _listing = stateHolder<BookingListingDto>()
    val listing: StateFlow<UiState<BookingListingDto>> = _listing

    private val _form = MutableStateFlow(BookingForm(month = YearMonth.from(today())))
    val form: StateFlow<BookingForm> = _form

    /** null = rien en cours ; Content = demande créée ; Error = échec (le 409 de conflit aussi). */
    private val _sendState = MutableStateFlow<UiState<BookingDto>?>(null)
    val sendState: StateFlow<UiState<BookingDto>?> = _sendState

    fun loadListing(force: Boolean = false) {
        if (!force && _listing.value is UiState.Content) return
        load(_listing) { repository.listing(listingId) }
    }

    fun onDayTapped(day: LocalDate) {
        if (!BookingForm.isSelectable(day, today())) return
        _form.value = _form.value.tap(day)
    }

    fun onMessageChanged(text: String) {
        _form.value = _form.value.copy(message = text)
    }

    fun previousMonth() {
        val previous = _form.value.month.minusMonths(1)
        if (!previous.isBefore(YearMonth.from(today()))) _form.value = _form.value.copy(month = previous)
    }

    fun nextMonth() {
        _form.value = _form.value.copy(month = _form.value.month.plusMonths(1))
    }

    /** Bouton « Choisir d'autres dates » : on efface la sélection et le conflit. */
    fun resetDates() {
        _form.value = _form.value.copy(start = null, end = null, conflict = false)
    }

    fun send() {
        val form = _form.value
        val start = form.start
        val end = form.end
        if (start == null || end == null || !form.canSend) return
        _form.value = form.copy(sending = true)
        viewModelScope.launch {
            _sendState.value = UiState.Loading
            _sendState.value = try {
                val booking = repository.request(listingId, start.toString(), end.toString(), form.message)
                _form.value = _form.value.copy(sending = false)
                UiState.Content(booking)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = ErrorMapper.map(e)
                _form.value = _form.value.copy(
                    sending = false,
                    conflict = error.code == ApiErrorCode.BOOKING_DATES_CONFLICT
                )
                UiState.Error(error)
            }
        }
    }

    /** À appeler une fois le résultat traité (navigation ou message), pour ne pas le rejouer. */
    fun sendConsumed() {
        _sendState.value = null
    }

    private fun today(): LocalDate = LocalDate.now(ZoneOffset.UTC)
}