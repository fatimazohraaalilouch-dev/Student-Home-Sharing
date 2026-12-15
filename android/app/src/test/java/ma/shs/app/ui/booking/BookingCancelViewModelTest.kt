package ma.shs.app.ui.booking

import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingRepository
import ma.shs.app.data.booking.BookingStatus
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class BookingCancelViewModelTest {
    private val repository = mockk<BookingRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = BookingCancelViewModel(SavedStateHandle(mapOf("bookingId" to "b1")), repository)

    private fun booking(status: BookingStatus) = BookingDto(
        id = "b1", reference = "SH-2026-0001", listing = null, startDate = "2026-12-20", endDate = "2026-12-30",
        message = null, status = status, monthlyPrice = 3000.0, serviceFee = 0.0, totalEstimated = 1000.0,
        canReview = false, createdAt = null
    )

    @Test fun confirmer_succes_donneLaReservationAnnulee() {
        coEvery { repository.cancel("b1") } returns booking(BookingStatus.CANCELLED)
        val vm = viewModel()
        vm.confirm()
        val result = vm.result.value
        assertTrue(result is UiState.Content)
        assertEquals(BookingStatus.CANCELLED, (result as UiState.Content).data.status)
    }

    @Test fun confirmer_etatInvalide409_donneBookingInvalidState() {
        val body = """{"code":"BOOKING_INVALID_STATE","message":"x"}""".toResponseBody("application/json".toMediaType())
        coEvery { repository.cancel("b1") } throws HttpException(Response.error<Any>(409, body))
        val vm = viewModel()
        vm.confirm()
        val result = vm.result.value
        assertTrue(result is UiState.Error)
        assertEquals(ApiErrorCode.BOOKING_INVALID_STATE, (result as UiState.Error).error.code)
    }
}