package ma.shs.app.ui.search

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.UiState
import ma.shs.app.data.listing.ListingRepository
import ma.shs.app.data.listing.SearchPage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlternativesTest {

    private val repo = mockk<ListingRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun card(n: Int) = ListingCardUi(
        id = "id-$n", title = "Annonce $n", priceMonthly = 2200, city = "Ajdir", distanceKm = 0.8,
        rank = n, compatibilityPercent = 87, risk = RiskLevel.LOW, verified = true
    )

    private fun viewModel(relaxed: String?): SearchViewModel {
        coEvery { repo.search(any(), 0, any()) } returns SearchPage(listOf(card(1)), 0, 1, relaxed)
        coEvery { repo.favoriteIds() } returns emptySet()
        return SearchViewModel(repo)
    }

    @Test
    fun `le budget assoupli par le serveur est le budget demande plus 10 pour cent`() {
        assertEquals(2200, relaxedBudget(2000))
        assertEquals(1650, relaxedBudget(1500))
        assertEquals(550, relaxedBudget(500))
    }

    @Test
    fun `la distance assouplie est le rayon demande plus 50 pour cent`() {
        assertEquals(4.5f, relaxedDistanceKm(3f), 0.0f)
        assertEquals(0.75f, relaxedDistanceKm(0.5f), 0.0f)
    }

    @Test
    fun `le critere assoupli arrive jusqu a l ecran`() = runTest {
        val vm = viewModel("BUDGET")

        assertEquals("BUDGET", (vm.state.value as UiState.Content<SearchContent>).data.relaxed)
    }

    @Test
    fun `sans assouplissement relaxed reste nul`() = runTest {
        val vm = viewModel(null)

        assertNull((vm.state.value as UiState.Content<SearchContent>).data.relaxed)
    }

    @Test
    fun `les criteres demandes ne sont jamais modifies par l assouplissement`() = runTest {
        val vm = viewModel("DISTANCE")

        assertEquals(SearchFilters(), vm.filters.value)
    }
}
