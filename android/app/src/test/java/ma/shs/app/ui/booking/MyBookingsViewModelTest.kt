package ma.shs.app.ui.booking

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
import ma.shs.app.data.booking.BookingScope
import ma.shs.app.data.booking.BookingStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MyBookingsViewModelTest {
    private val repository = mockk<BookingRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun booking(id: String, status: BookingStatus = BookingStatus.REQUESTED) = BookingDto(
        id = id, reference = "SH-2026-0001", listing = null, startDate = "2026-12-20", endDate = "2026-12-30",
        message = null, status = status, monthlyPrice = 3000.0, serviceFee = 0.0, totalEstimated = 1000.0,
        canReview = false, createdAt = null
    )

    @Test fun enCours_liste_metAJourLeCompteur() {
        coEvery { repository.mine(BookingScope.ACTIVE) } returns listOf(booking("a"), booking("b"))
        val vm = MyBookingsViewModel(repository)
        vm.refresh()
        assertEquals(2, (vm.state.value as UiState.Content).data.size)
        assertEquals(2, vm.activeCount.value)
    }

    @Test fun enCours_vide_donneEmpty() {
        coEvery { repository.mine(BookingScope.ACTIVE) } returns emptyList()
        val vm = MyBookingsViewModel(repository)
        vm.refresh()
        assertEquals(UiState.Empty, vm.state.value)
        assertEquals(0, vm.activeCount.value)
    }

    @Test fun historique_neChangePasLeCompteurDesReservationsEnCours() {
        coEvery { repository.mine(BookingScope.ACTIVE) } returns listOf(booking("a"))
        coEvery { repository.mine(BookingScope.HISTORY) } returns listOf(booking("h1", BookingStatus.COMPLETED), booking("h2", BookingStatus.REFUSED))
        val vm = MyBookingsViewModel(repository)
        vm.refresh()
        vm.select(BookingScope.HISTORY)
        assertEquals(BookingScope.HISTORY, vm.scope.value)
        assertEquals(2, (vm.state.value as UiState.Content).data.size)
        assertEquals(1, vm.activeCount.value)
    }

    @Test fun erreurReseau_donneError() {
        coEvery { repository.mine(BookingScope.ACTIVE) } throws IOException("hors ligne")
        val vm = MyBookingsViewModel(repository)
        vm.refresh()
        val state = vm.state.value
        assertTrue(state is UiState.Error)
        assertEquals(ApiErrorCode.NETWORK, (state as UiState.Error).error.code)
    }
}