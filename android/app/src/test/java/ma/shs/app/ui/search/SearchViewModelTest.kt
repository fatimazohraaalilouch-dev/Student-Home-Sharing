package ma.shs.app.ui.search

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.data.listing.ListingRepository
import ma.shs.app.data.listing.SearchPage
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val repo = mockk<ListingRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun card(n: Int, favorite: Boolean = false) = ListingCardUi(
        id = "id-$n", title = "Annonce $n", priceMonthly = 1500, city = "Ajdir", distanceKm = 1.0,
        rank = n, compatibilityPercent = 80, risk = RiskLevel.LOW, verified = true, favorite = favorite
    )

    private fun page(range: IntRange, total: Int, page: Int = 0) =
        SearchPage(range.map { card(it) }, page, total)

    private fun viewModel(
        first: SearchPage = page(1..3, 3),
        favorites: Set<String> = emptySet()
    ): SearchViewModel {
        coEvery { repo.search(any(), 0, any()) } returns first
        coEvery { repo.favoriteIds() } returns favorites
        coEvery { repo.setFavorite(any(), any()) } returns Unit
        return SearchViewModel(repo)
    }

    private fun SearchViewModel.content() = (state.value as UiState.Content<SearchContent>).data

    @Test
    fun `au demarrage la premiere page est chargee`() = runTest {
        val vm = viewModel()

        assertEquals(listOf("id-1", "id-2", "id-3"), vm.content().items.map { it.id })
        assertEquals(3, vm.content().total)
    }

    @Test
    fun `une liste vide donne l etat Empty`() = runTest {
        val vm = viewModel(first = SearchPage(emptyList(), 0, 0))

        assertEquals(UiState.Empty, vm.state.value)
    }

    @Test
    fun `refresh envoie les criteres modifies`() = runTest {
        val vm = viewModel()

        vm.update { it.copy(budgetMax = 900) }
        vm.refresh()

        coVerify { repo.search(match { it.budgetMax == 900 }, 0, any()) }
    }

    @Test
    fun `hors ligne donne une erreur NETWORK`() = runTest {
        val vm = viewModel()
        coEvery { repo.search(any(), 0, any()) } throws IOException("no network")

        vm.refresh()

        assertEquals(ApiErrorCode.NETWORK, (vm.state.value as UiState.Error).error.code)
    }

    @Test
    fun `un 400 sur la distance garde ses details pour le message campus`() = runTest {
        val vm = viewModel()
        val body = """{"code":"VALIDATION_ERROR","message":"x","details":{"maxDistanceKm":"Choisis d'abord ton établissement"}}"""
            .toResponseBody("application/json".toMediaType())
        coEvery { repo.search(any(), 0, any()) } throws HttpException(Response.error<Any>(400, body))

        vm.refresh()

        val error = (vm.state.value as UiState.Error).error
        assertEquals(ApiErrorCode.VALIDATION_ERROR, error.code)
        assertEquals(ma.shs.app.R.string.search_error_needs_campus, error.searchMessage())
    }

    @Test
    fun `loadMore ajoute la page suivante sans doublon`() = runTest {
        val vm = viewModel(first = page(1..20, 25))
        coEvery { repo.search(any(), 1, any()) } returns page(20..25, 25, page = 1)

        vm.loadMore()

        assertEquals(25, vm.content().items.size)
        assertEquals((1..25).map { "id-$it" }, vm.content().items.map { it.id })
        assertFalse(vm.content().hasMore)
    }

    @Test
    fun `loadMore ne fait rien quand tout est charge`() = runTest {
        val vm = viewModel(first = page(1..3, 3))

        vm.loadMore()

        coVerify(exactly = 0) { repo.search(any(), 1, any()) }
    }

    @Test
    fun `un echec de loadMore garde la liste affichee`() = runTest {
        val vm = viewModel(first = page(1..20, 40))
        coEvery { repo.search(any(), 1, any()) } throws IOException("coupure")

        vm.loadMore()

        assertEquals(20, vm.content().items.size)
    }

    @Test
    fun `les favoris du serveur marquent les cartes`() = runTest {
        val vm = viewModel(favorites = setOf("id-2"))

        assertEquals(listOf(false, true, false), vm.content().items.map { it.favorite })
    }

    @Test
    fun `toggleFavorite coche tout de suite puis appelle le serveur`() = runTest {
        val vm = viewModel()

        vm.toggleFavorite("id-1")

        assertTrue(vm.content().items.first { it.id == "id-1" }.favorite)
        coVerify { repo.setFavorite("id-1", true) }
    }

    @Test
    fun `un echec de favori remet le coeur comme avant`() = runTest {
        val vm = viewModel()
        coEvery { repo.setFavorite(any(), any()) } throws IOException("coupure")

        vm.toggleFavorite("id-1")

        assertFalse(vm.content().items.first { it.id == "id-1" }.favorite)
    }

    @Test
    fun `reset remet les criteres de depart`() = runTest {
        val vm = viewModel()
        vm.update { it.copy(budgetMax = 900, furnished = true) }

        vm.reset()

        assertEquals(SearchFilters(), vm.filters.value)
    }
}
