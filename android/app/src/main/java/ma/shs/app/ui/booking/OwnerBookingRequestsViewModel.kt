package ma.shs.app.ui.booking

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.AppError
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingRepository
import ma.shs.app.data.booking.BookingStatus
import java.time.LocalDate
import javax.inject.Inject

data class OwnerBookingConflict(
    val requested: BookingDto,
    val conflictingAccepted: BookingDto?
)

data class OwnerBookingRequestsUiState(
    val loadState: UiState<Unit> = UiState.Loading,
    val allBookings: List<BookingDto> = emptyList(),
    val selectedCategory: OwnerBookingCategory = OwnerBookingCategory.PENDING,
    val filteredBookings: List<BookingDto> = emptyList(),
    val counts: Map<OwnerBookingCategory, Int> = emptyMap(),
    val conflict: OwnerBookingConflict? = null,
    val actionError: AppError? = null,
    val actionInProgressId: String? = null
)

@HiltViewModel
class OwnerBookingRequestsViewModel @Inject constructor(
    private val repository: BookingRepository
) : BaseViewModel() {

    private val _uiState = MutableStateFlow(OwnerBookingRequestsUiState())
    val uiState: StateFlow<OwnerBookingRequestsUiState> = _uiState

    private var refreshJob: Job? = null

    init {
        refresh()
    }

    fun setFilter(filter: OwnerBookingCategory) {
        updateUi { it.copy(selectedCategory = filter) }
    }

    fun refresh() {
        if (_uiState.value.actionInProgressId != null) return
        refreshJob?.cancel()
        updateUi { it.copy(loadState = UiState.Loading, conflict = null, actionError = null) }
        refreshJob = viewModelScope.launch {
            fetchAndPublish(preserveOnError = false)
        }
    }

    fun accept(id: String) = performAction(id, accept = true)

    fun refuse(id: String) = performAction(id, accept = false)

    private fun performAction(id: String, accept: Boolean) {
        val current = _uiState.value
        if (current.actionInProgressId != null) return
        val request = current.allBookings.firstOrNull { it.id == id } ?: return
        if (request.status != BookingStatus.REQUESTED) return
        if (accept && current.conflict?.requested?.id == id) return

        refreshJob?.cancel()
        updateUi { it.copy(actionInProgressId = id, actionError = null) }
        viewModelScope.launch {
            try {
                try {
                    if (accept) repository.accept(id) else repository.refuse(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val error = ErrorMapper.map(e)
                    when {
                        accept && error.code == ApiErrorCode.BOOKING_DATES_CONFLICT -> {
                            val updated = fetchAndPublish(preserveOnError = true)
                            val currentRequest = updated?.firstOrNull { it.id == id } ?: request
                            updateUi {
                                it.copy(
                                    conflict = OwnerBookingConflict(
                                        requested = currentRequest,
                                        conflictingAccepted = updated?.let { bookings ->
                                            findOverlappingAccepted(request, bookings)
                                        }
                                    )
                                )
                            }
                        }
                        error.code == ApiErrorCode.BOOKING_INVALID_STATE -> {
                            val updated = fetchAndPublish(preserveOnError = true)
                            updateUi { current ->
                                val conflict = current.conflict
                                val currentRequest = updated?.firstOrNull { it.id == id }
                                current.copy(
                                    actionError = error,
                                    conflict = if (conflict?.requested?.id == id && currentRequest != null) {
                                        conflict.copy(requested = currentRequest)
                                    } else {
                                        conflict
                                    }
                                )
                            }
                        }
                        else -> updateUi { it.copy(actionError = error) }
                    }
                    return@launch
                }

                updateUi { it.copy(loadState = UiState.Loading, conflict = null, actionError = null) }
                fetchAndPublish(preserveOnError = false)
            } finally {
                updateUi { it.copy(actionInProgressId = null) }
            }
        }
    }

    private suspend fun fetchAndPublish(preserveOnError: Boolean): List<BookingDto>? {
        return try {
            val bookings = repository.ownerRequests()
            updateUi {
                it.copy(
                    loadState = if (bookings.isEmpty()) UiState.Empty else UiState.Content(Unit),
                    allBookings = bookings
                )
            }
            bookings
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            updateUi {
                if (!preserveOnError || (it.loadState !is UiState.Content && it.loadState !is UiState.Empty)) {
                    it.copy(loadState = UiState.Error(ErrorMapper.map(e)))
                } else {
                    it
                }
            }
            null
        }
    }

    private fun updateUi(transform: (OwnerBookingRequestsUiState) -> OwnerBookingRequestsUiState) {
        val updated = transform(_uiState.value)
        _uiState.value = updated.copy(
            filteredBookings = OwnerBookingRequestsFilter.apply(updated.allBookings, updated.selectedCategory),
            counts = OwnerBookingCategory.ORDER.associateWith { category ->
                OwnerBookingRequestsFilter.count(updated.allBookings, category)
            }
        )
    }

    private fun findOverlappingAccepted(request: BookingDto, bookings: List<BookingDto>): BookingDto? {
        val requestStart = request.startDate.toLocalDateOrNull() ?: return null
        val requestEnd = request.endDate.toLocalDateOrNull() ?: return null
        return bookings.firstOrNull { booking ->
            if (booking.status != BookingStatus.ACCEPTED) return@firstOrNull false
            val acceptedStart = booking.startDate.toLocalDateOrNull() ?: return@firstOrNull false
            val acceptedEnd = booking.endDate.toLocalDateOrNull() ?: return@firstOrNull false
            !acceptedEnd.isBefore(requestStart) && !acceptedStart.isAfter(requestEnd)
        }
    }

    private fun String.toLocalDateOrNull(): LocalDate? = runCatching { LocalDate.parse(this) }.getOrNull()
}