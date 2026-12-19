package ma.shs.app.ui.feedback

import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.coVerify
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
import ma.shs.app.data.feedback.FeedbackRepository
import ma.shs.app.data.feedback.ReviewDto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelTest {
    private val feedback = mockk<FeedbackRepository>()
    private val bookings = mockk<BookingRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = ReviewViewModel(SavedStateHandle(mapOf("bookingId" to "b1")), feedback, bookings)

    private fun booking(canReview: Boolean) = BookingDto(
        id = "b1", reference = "SH-2026-0001", listing = null, startDate = "2026-10-01", endDate = "2026-11-01",
        message = null, status = BookingStatus.COMPLETED, monthlyPrice = 1800.0, serviceFee = 0.0,
        totalEstimated = 1800.0, canReview = canReview, createdAt = null
    )

    private fun review(rating: Int, comment: String?) = ReviewDto("r1", rating, comment, "Salma B.", "2026-11-02T10:00:00Z")

    private fun httpError(status: Int, code: String) = HttpException(
        Response.error<Any>(status, """{"code":"$code","message":"x"}""".toResponseBody("application/json".toMediaType()))
    )

    @Test fun sansNote_publierEstRefuseEtMontreLeMessage() {
        val vm = viewModel()
        vm.submit()
        assertTrue(vm.ratingMissing.value)
        assertNull(vm.result.value)
        coVerify(exactly = 0) { feedback.review(any(), any(), any()) }
    }

    @Test fun choisirUneNote_effaceLeMessage() {
        val vm = viewModel()
        vm.submit()
        vm.setRating(3)
        assertFalse(vm.ratingMissing.value)
        assertEquals(3, vm.rating.value)
    }

    @Test fun laNoteResteEntre1Et5() {
        val vm = viewModel()
        vm.setRating(9)
        assertEquals(5, vm.rating.value)
        vm.setRating(-2)
        assertEquals(1, vm.rating.value)
    }

    @Test fun avecNoteEtCommentaire_publieEtDonneLAvis() {
        coEvery { feedback.review("b1", 4, "Très bien") } returns review(4, "Très bien")
        val vm = viewModel()
        vm.setRating(4)
        vm.setComment("Très bien")
        vm.submit()
        val result = vm.result.value
        assertTrue(result is UiState.Content)
        assertEquals(4, (result as UiState.Content).data.rating)
        coVerify(exactly = 1) { feedback.review("b1", 4, "Très bien") }
    }

    @Test fun commentaireFacultatif_uneNoteSuffit() {
        coEvery { feedback.review("b1", 5, "") } returns review(5, null)
        val vm = viewModel()
        vm.setRating(5)
        vm.submit()
        assertTrue(vm.result.value is UiState.Content)
    }

    @Test fun commentaireTropLong_estCoupeALaLimiteDuContrat() {
        coEvery { feedback.review(any(), any(), any()) } returns review(3, null)
        val vm = viewModel()
        vm.setRating(3)
        vm.setComment("y".repeat(1200))
        vm.submit()
        coVerify { feedback.review("b1", 3, "y".repeat(ReviewViewModel.MAX_COMMENT)) }
    }

    @Test fun avisDejaPublieOuSejourNonTermine422_donneInvalidState() {
        coEvery { feedback.review(any(), any(), any()) } throws httpError(422, "INVALID_STATE")
        val vm = viewModel()
        vm.setRating(4)
        vm.submit()
        val result = vm.result.value
        assertTrue(result is UiState.Error)
        assertEquals(ApiErrorCode.INVALID_STATE, (result as UiState.Error).error.code)
    }

    @Test fun deuxFoisPublier_unSeulEnvoi() {
        coEvery { feedback.review(any(), any(), any()) } returns review(4, null)
        val vm = viewModel()
        vm.setRating(4)
        vm.submit()
        vm.submit()
        coVerify(exactly = 1) { feedback.review(any(), any(), any()) }
    }

    @Test fun chargerLaReservation_remplitLEnTete() {
        coEvery { bookings.detail("b1") } returns booking(canReview = true)
        val vm = viewModel()
        vm.loadBooking()
        val state = vm.booking.value
        assertTrue(state is UiState.Content)
        assertEquals(true, (state as UiState.Content).data.canReview)
    }

    @Test fun reservationIntrouvable404_donneNotFound() {
        coEvery { bookings.detail("b1") } throws httpError(404, "NOT_FOUND")
        val vm = viewModel()
        vm.loadBooking()
        assertEquals(ApiErrorCode.NOT_FOUND, (vm.booking.value as UiState.Error).error.code)
    }
}
