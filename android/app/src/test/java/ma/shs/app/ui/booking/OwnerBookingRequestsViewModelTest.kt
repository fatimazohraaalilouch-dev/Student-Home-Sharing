package ma.shs.app.ui.booking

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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class OwnerBookingRequestsViewModelTest {
    private val repository = mockk<BookingRepository>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun booking(
        id: String,
        status: BookingStatus = BookingStatus.REQUESTED,
        start: String = "2026-12-20",
        end: String = "2026-12-30"
    ) = BookingDto(
        id = id,
        reference = "SH-2026-$id",
        listing = null,
        startDate = start,
        endDate = end,
        message = null,
        status = status,
        monthlyPrice = 3000.0,
        serviceFee = 0.0,
        totalEstimated = 1000.0,
        canReview = false,
        createdAt = null
    )

    private fun httpError(code: String) = HttpException(
        Response.error<Any>(
            409,
            """{"code":"$code","message":"conflict"}""".toResponseBody("application/json".toMediaType())
        )
    )

    @Test
    fun `chargement initial publie la liste complète`() {
        val items = listOf(
            booking("a"),
            booking("b", BookingStatus.ACCEPTED),
            booking("c", BookingStatus.COMPLETED)
        )
        coEvery { repository.ownerRequests() } returns items

        val viewModel = OwnerBookingRequestsViewModel(repository)
        val uiState = viewModel.uiState.value

        assertEquals(UiState.Content(Unit), uiState.loadState)
        assertEquals(items, uiState.allBookings)
        assertEquals(OwnerBookingCategory.PENDING, uiState.selectedCategory)
        assertEquals(listOf(items.first()), uiState.filteredBookings)
        assertEquals(1, uiState.counts[OwnerBookingCategory.PENDING])
        assertEquals(1, uiState.counts[OwnerBookingCategory.ACCEPTED])
        assertEquals(1, uiState.counts[OwnerBookingCategory.HISTORY])
    }

    @Test
    fun `liste vide publie Empty`() {
        coEvery { repository.ownerRequests() } returns emptyList()

        val viewModel = OwnerBookingRequestsViewModel(repository)

        assertEquals(UiState.Empty, viewModel.uiState.value.loadState)
    }

    @Test
    fun `erreur de chargement est convertie`() {
        coEvery { repository.ownerRequests() } throws IOException("offline")

        val viewModel = OwnerBookingRequestsViewModel(repository)

        assertTrue(viewModel.uiState.value.loadState is UiState.Error)
        assertEquals(ApiErrorCode.NETWORK, (viewModel.uiState.value.loadState as UiState.Error).error.code)
    }

    @Test
    fun `acceptation recharge la liste et les compteurs tout en conservant le filtre`() {
        val requested = booking("a")
        val accepted = booking("a", BookingStatus.ACCEPTED)
        val initial = listOf(requested, booking("b", BookingStatus.COMPLETED))
        val refreshed = listOf(accepted, booking("b", BookingStatus.COMPLETED))
        coEvery { repository.ownerRequests() } returnsMany listOf(initial, refreshed)
        coEvery { repository.accept("a") } returns accepted

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.setFilter(OwnerBookingCategory.HISTORY)
        viewModel.accept("a")

        val uiState = viewModel.uiState.value
        assertEquals(UiState.Content(Unit), uiState.loadState)
        assertEquals(refreshed, uiState.allBookings)
        assertEquals(OwnerBookingCategory.HISTORY, uiState.selectedCategory)
        assertEquals(listOf(refreshed.last()), uiState.filteredBookings)
        assertEquals(0, uiState.counts[OwnerBookingCategory.PENDING])
        assertEquals(1, uiState.counts[OwnerBookingCategory.ACCEPTED])
        assertEquals(1, uiState.counts[OwnerBookingCategory.HISTORY])
        assertNull(uiState.actionError)
        coVerify(exactly = 2) { repository.ownerRequests() }
    }

    @Test
    fun `refus recharge la liste et actualise la categorie refusée`() {
        val requested = booking("a")
        val refused = booking("a", BookingStatus.REFUSED)
        coEvery { repository.ownerRequests() } returnsMany listOf(listOf(requested), listOf(refused))
        coEvery { repository.refuse("a") } returns refused

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.setFilter(OwnerBookingCategory.REFUSED)
        viewModel.refuse("a")

        val uiState = viewModel.uiState.value
        assertEquals(listOf(refused), uiState.allBookings)
        assertEquals(listOf(refused), uiState.filteredBookings)
        assertEquals(0, uiState.counts[OwnerBookingCategory.PENDING])
        assertEquals(1, uiState.counts[OwnerBookingCategory.REFUSED])
    }

    @Test
    fun `actualisation conserve le filtre même si sa catégorie devient vide`() {
        val items = listOf(booking("a", BookingStatus.REQUESTED))
        coEvery { repository.ownerRequests() } returns items

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.setFilter(OwnerBookingCategory.HISTORY)
        viewModel.refresh()

        val uiState = viewModel.uiState.value
        assertEquals(OwnerBookingCategory.HISTORY, uiState.selectedCategory)
        assertEquals(items, uiState.allBookings)
        assertTrue(uiState.filteredBookings.isEmpty())
        assertEquals(0, uiState.counts[OwnerBookingCategory.HISTORY])
    }

    @Test
    fun `conflit recherche le séjour accepté qui chevauche après actualisation`() {
        val requested = booking("request", start = "2026-12-20", end = "2026-12-30")
        val accepted = booking("stay", BookingStatus.ACCEPTED, start = "2026-12-28", end = "2027-01-05")
        coEvery { repository.ownerRequests() } returnsMany listOf(listOf(requested), listOf(requested, accepted))
        coEvery { repository.accept("request") } coAnswers { throw httpError("BOOKING_DATES_CONFLICT") }

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.accept("request")

        val uiState = viewModel.uiState.value
        assertEquals(listOf(requested, accepted), uiState.allBookings)
        assertEquals(accepted, uiState.conflict?.conflictingAccepted)
        assertNull(uiState.actionError)
    }

    @Test
    fun `conflit sans séjour identifiable conserve une explication générique`() {
        val requested = booking("request")
        val accepted = booking("stay", BookingStatus.ACCEPTED, start = "2027-01-10", end = "2027-01-20")
        coEvery { repository.ownerRequests() } returnsMany listOf(listOf(requested), listOf(requested, accepted))
        coEvery { repository.accept("request") } throws httpError("BOOKING_DATES_CONFLICT")

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.accept("request")

        assertNotNull(viewModel.uiState.value.conflict)
        assertNull(viewModel.uiState.value.conflict?.conflictingAccepted)
    }

    @Test
    fun `une acceptation en conflit est bloquée jusqu'à l'actualisation explicite`() {
        val requested = booking("request")
        val accepted = booking("stay", BookingStatus.ACCEPTED)
        coEvery { repository.ownerRequests() } returnsMany listOf(
            listOf(requested),
            listOf(requested, accepted),
            listOf(requested, accepted),
            listOf(requested, accepted)
        )
        coEvery { repository.accept("request") } coAnswers { throw httpError("BOOKING_DATES_CONFLICT") }

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.accept("request")
        viewModel.accept("request")

        coVerify(exactly = 1) { repository.accept("request") }
        assertNotNull(viewModel.uiState.value.conflict)

        viewModel.refresh()
        assertNull(viewModel.uiState.value.conflict)
        viewModel.accept("request")

        coVerify(exactly = 2) { repository.accept("request") }
        assertNotNull(viewModel.uiState.value.conflict)
    }

    @Test
    fun `le refus reste disponible après un conflit d'acceptation`() {
        val requested = booking("request")
        val refused = booking("request", BookingStatus.REFUSED)
        coEvery { repository.ownerRequests() } returnsMany listOf(listOf(requested), listOf(requested), listOf(refused))
        coEvery { repository.accept("request") } throws httpError("BOOKING_DATES_CONFLICT")
        coEvery { repository.refuse("request") } returns refused

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.accept("request")
        viewModel.refuse("request")

        assertNull(viewModel.uiState.value.conflict)
        assertEquals(listOf(refused), viewModel.uiState.value.allBookings)
        coVerify(exactly = 1) { repository.refuse("request") }
    }

    @Test
    fun `échec du refus ne réactive pas l'acceptation avant actualisation explicite`() {
        val requested = booking("request")
        val accepted = booking("stay", BookingStatus.ACCEPTED)
        coEvery { repository.ownerRequests() } returnsMany listOf(listOf(requested), listOf(requested, accepted))
        coEvery { repository.accept("request") } coAnswers { throw httpError("BOOKING_DATES_CONFLICT") }
        coEvery { repository.refuse("request") } throws IOException("offline")

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.accept("request")
        viewModel.refuse("request")
        viewModel.accept("request")

        coVerify(exactly = 1) { repository.accept("request") }
        assertNotNull(viewModel.uiState.value.conflict)
        assertEquals(ApiErrorCode.NETWORK, viewModel.uiState.value.actionError?.code)
    }

    @Test
    fun `refus devenu invalide utilise le statut canonique après rechargement`() {
        val requested = booking("request")
        val refused = booking("request", BookingStatus.REFUSED)
        val accepted = booking("stay", BookingStatus.ACCEPTED)
        coEvery { repository.ownerRequests() } returnsMany listOf(
            listOf(requested),
            listOf(requested, accepted),
            listOf(refused, accepted)
        )
        coEvery { repository.accept("request") } coAnswers { throw httpError("BOOKING_DATES_CONFLICT") }
        coEvery { repository.refuse("request") } throws httpError("BOOKING_INVALID_STATE")

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.accept("request")
        viewModel.refuse("request")

        val uiState = viewModel.uiState.value
        assertEquals(BookingStatus.REFUSED, uiState.conflict?.requested?.status)
        assertEquals(BookingStatus.REFUSED, uiState.allBookings.first { it.id == "request" }.status)
        assertEquals(ApiErrorCode.BOOKING_INVALID_STATE, uiState.actionError?.code)
    }

    @Test
    fun `état devenu invalide actualise la liste et expose le code erreur`() {
        val requested = booking("a")
        val refused = booking("a", BookingStatus.REFUSED)
        coEvery { repository.ownerRequests() } returnsMany listOf(listOf(requested), listOf(refused))
        coEvery { repository.accept("a") } throws httpError("BOOKING_INVALID_STATE")

        val viewModel = OwnerBookingRequestsViewModel(repository)
        viewModel.accept("a")

        val uiState = viewModel.uiState.value
        assertEquals(listOf(refused), uiState.allBookings)
        assertEquals(ApiErrorCode.BOOKING_INVALID_STATE, uiState.actionError?.code)
        assertEquals(OwnerBookingCategory.PENDING, uiState.selectedCategory)
    }
}