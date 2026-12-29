package ma.shs.app.ui.booking

import androidx.lifecycle.SavedStateHandle
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.UiState
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingListingDto
import ma.shs.app.data.booking.BookingRepository
import ma.shs.app.data.booking.BookingStatus
import ma.shs.app.data.listing.ListingCardDto
import ma.shs.app.data.messaging.ConversationDto
import ma.shs.app.data.messaging.MessagingRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookingSentViewModelTest {
    private val bookingRepository = mockk<BookingRepository>()
    private val messagingRepository = mockk<MessagingRepository>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun ouvrirDepuisLaReservationUtiliseLAnnonceEtIgnoreLeDoubleClic() = runTest {
        val response = CompletableDeferred<ConversationDto>()
        coEvery { bookingRepository.detail("booking-fictif") } returns booking()
        coEvery { messagingRepository.openConversation("listing-fictif") } coAnswers { response.await() }
        val viewModel = BookingSentViewModel(
            SavedStateHandle(mapOf("bookingId" to "booking-fictif")),
            bookingRepository,
            messagingRepository
        )
        val conversation = conversation()

        viewModel.loadBooking()
        viewModel.openConversation()
        viewModel.openConversation()
        coVerify(exactly = 1) { messagingRepository.openConversation("listing-fictif") }
        coVerify(exactly = 0) { messagingRepository.sendMessage(any(), any()) }
        response.complete(conversation)

        assertEquals(conversation, (viewModel.openConversation.value as UiState.Content).data)
    }

    private fun booking() = BookingDto(
        id = "booking-fictif",
        reference = "reference-fictive",
        listing = BookingListingDto("listing-fictif", "Studio fictif", "Rabat", null, 3000.0),
        startDate = "2026-01-10",
        endDate = "2026-01-12",
        message = null,
        status = BookingStatus.REQUESTED,
        monthlyPrice = 3000.0,
        serviceFee = 0.0,
        totalEstimated = 0.0,
        canReview = false,
        createdAt = null
    )

    private fun conversation() = ConversationDto(
        id = "conversation-fictive",
        listing = ListingCardDto(
            id = "listing-fictif",
            title = "Studio fictif",
            type = "STUDIO",
            priceMonthly = 3000.0,
            city = "Rabat",
            distanceKm = null,
            coverUrl = null,
            status = "PUBLISHED",
            proofStatus = null,
            riskLevel = null,
            compatibilityPercent = null,
            rank = null,
            ratingAvg = null,
            reviewCount = null
        ),
        lastMessageAt = "2026-01-02T10:15:30Z",
        unreadCount = 0,
        typicalReplyHours = null
    )
}