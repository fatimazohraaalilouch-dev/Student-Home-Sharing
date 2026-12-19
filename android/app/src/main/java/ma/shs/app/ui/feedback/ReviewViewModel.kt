package ma.shs.app.ui.feedback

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
import ma.shs.app.data.feedback.FeedbackRepository
import ma.shs.app.data.feedback.ReviewDto
import javax.inject.Inject

/**
 * Avis vérifié : relit la réservation pour l'en-tête, la note (1 à 5) est obligatoire, le commentaire facultatif,
 * puis POST /bookings/{id}/review. Le serveur reste juge de l'éligibilité (séjour terminé, un seul avis).
 */
@HiltViewModel
class ReviewViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val feedback: FeedbackRepository,
    private val bookings: BookingRepository
) : BaseViewModel() {

    private val bookingId: String = checkNotNull(savedState["bookingId"]) { "bookingId manquant" }

    private val _booking = stateHolder<BookingDto>()
    val booking: StateFlow<UiState<BookingDto>> = _booking

    /** 0 = pas encore choisie. */
    private val _rating = MutableStateFlow(0)
    val rating: StateFlow<Int> = _rating

    /** Vrai après un essai de publication sans note : l'écran affiche le message sous les étoiles. */
    private val _ratingMissing = MutableStateFlow(false)
    val ratingMissing: StateFlow<Boolean> = _ratingMissing

    /** null = rien envoyé ; Loading = en cours ; Content = publié ; Error = refus du serveur. */
    private val _result = MutableStateFlow<UiState<ReviewDto>?>(null)
    val result: StateFlow<UiState<ReviewDto>?> = _result

    private var comment: String = ""

    fun loadBooking() {
        if (_booking.value is UiState.Content) return
        load(_booking) { bookings.detail(bookingId) }
    }

    fun setRating(value: Int) {
        _rating.value = value.coerceIn(MIN_RATING, MAX_RATING)
        _ratingMissing.value = false
        if (_result.value is UiState.Error) _result.value = null
    }

    fun setComment(text: String) {
        comment = text.take(MAX_COMMENT)
    }

    fun submit() {
        val stars = _rating.value
        if (stars < MIN_RATING) {
            _ratingMissing.value = true
            return
        }
        if (_result.value is UiState.Loading || _result.value is UiState.Content) return
        viewModelScope.launch {
            _result.value = UiState.Loading
            _result.value = try {
                UiState.Content(feedback.review(bookingId, stars, comment))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    companion object {
        const val MIN_RATING = 1
        const val MAX_RATING = 5

        /** Limite du contrat (ReviewRequest.comment). */
        const val MAX_COMMENT = 1000
    }
}
