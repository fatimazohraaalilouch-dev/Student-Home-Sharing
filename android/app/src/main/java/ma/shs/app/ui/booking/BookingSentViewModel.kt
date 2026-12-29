package ma.shs.app.ui.booking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingRepository
import ma.shs.app.data.messaging.ConversationDto
import ma.shs.app.data.messaging.MessagingRepository
import javax.inject.Inject

/** Écran « Demande envoyée » : relit la réservation créée (GET /bookings/{id}) pour afficher logement et dates. */
@HiltViewModel
class BookingSentViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: BookingRepository,
    private val messagingRepository: MessagingRepository
) : BaseViewModel() {

    private val bookingId: String = checkNotNull(savedState["bookingId"]) { "bookingId manquant" }

    private val _booking = stateHolder<BookingDto>()
    val booking: StateFlow<UiState<BookingDto>> = _booking
    private val _openConversation = MutableStateFlow<UiState<ConversationDto>?>(null)
    val openConversation: StateFlow<UiState<ConversationDto>?> = _openConversation
    private var openingConversation = false

    fun loadBooking(force: Boolean = false) {
        if (!force && _booking.value is UiState.Content) return
        load(_booking) { repository.detail(bookingId) }
    }

    fun openConversation() {
        if (openingConversation) return
        val listingId = (_booking.value as? UiState.Content)?.data?.listing?.id
        if (listingId == null) {
            _openConversation.value = UiState.Error(AppError(ApiErrorCode.UNKNOWN))
            return
        }

        openingConversation = true
        _openConversation.value = UiState.Loading
        viewModelScope.launch {
            try {
                _openConversation.value = UiState.Content(messagingRepository.openConversation(listingId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _openConversation.value = UiState.Error(ErrorMapper.map(e))
            } finally {
                openingConversation = false
            }
        }
    }

    fun openConversationConsumed() {
        _openConversation.value = null
    }
}