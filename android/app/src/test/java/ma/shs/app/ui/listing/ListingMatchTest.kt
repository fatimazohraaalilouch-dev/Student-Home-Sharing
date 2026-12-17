package ma.shs.app.ui.listing

import androidx.lifecycle.SavedStateHandle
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
import ma.shs.app.data.listing.MatchUi
import ma.shs.app.ui.search.RiskLevel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ListingMatchTest {

    private val repo = mockk<ListingRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun detail() = ListingDetailUi(
        id = "abc", title = "Studio", priceMonthly = 1800, city = "Ajdir", distanceKm = 1.2, surfaceM2 = 18,
        furnished = true, verified = true, risk = RiskLevel.LOW, compatibilityPercent = 80,
        description = null, amenities = emptyList(), photoUrls = emptyList(), availableFrom = null
    )

    private fun viewModel(): ListingDetailViewModel {
        coEvery { repo.detail("abc") } returns detail()
        coEvery { repo.favoriteIds() } returns emptySet()
        return ListingDetailViewModel(repo, SavedStateHandle(mapOf(ListingDetailViewModel.ARG_LISTING_ID to "abc")))
    }

    private fun ListingDetailViewModel.content() = (state.value as UiState.Content<ListingDetailUi>).data

    @Test
    fun `les points forts et de vigilance s ajoutent au detail`() = runTest {
        coEvery { repo.match("abc") } returns MatchUi(listOf("Dans votre budget"), listOf("Il manque : Bureau"))

        val vm = viewModel()

        assertEquals(listOf("Dans votre budget"), vm.content().strengths)
        assertEquals(listOf("Il manque : Bureau"), vm.content().cautions)
        assertEquals("Studio", vm.content().title)
    }

    @Test
    fun `si le classement est indisponible le detail s affiche quand meme`() = runTest {
        coEvery { repo.match("abc") } throws IOException("service arrêté")

        val vm = viewModel()

        assertEquals("Studio", vm.content().title)
        assertEquals(emptyList<String>(), vm.content().strengths)
    }
}
