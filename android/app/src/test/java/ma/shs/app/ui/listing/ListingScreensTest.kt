package ma.shs.app.ui.listing

import androidx.lifecycle.SavedStateHandle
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
import ma.shs.app.ui.profile.Amenity
import ma.shs.app.ui.search.ListingCardUi
import ma.shs.app.ui.search.RiskLevel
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
class ListingScreensTest {

    private val repo = mockk<ListingRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun detail() = ListingDetailUi(
        id = "abc", title = "Studio", priceMonthly = 1800, city = "Ajdir", distanceKm = 1.2, surfaceM2 = 18,
        furnished = true, verified = true, risk = RiskLevel.LOW, compatibilityPercent = 80,
        description = "Calme", amenities = listOf(Amenity.WIFI), photoUrls = listOf("https://x/1.jpg"),
        availableFrom = null
    )

    private fun card(n: Int) = ListingCardUi(
        id = "id-$n", title = "Annonce $n", priceMonthly = 1500, city = "Ajdir", distanceKm = null,
        rank = 0, compatibilityPercent = 80, risk = null, verified = false, favorite = true
    )

    private fun detailVm(favorites: Set<String> = emptySet()): ListingDetailViewModel {
        coEvery { repo.detail("abc") } returns detail()
        coEvery { repo.favoriteIds() } returns favorites
        coEvery { repo.setFavorite(any(), any()) } returns Unit
        return ListingDetailViewModel(repo, SavedStateHandle(mapOf(ListingDetailViewModel.ARG_LISTING_ID to "abc")))
    }

    @Test
    fun `le detail charge l annonce demandee`() = runTest {
        val vm = detailVm()

        assertEquals("Studio", (vm.state.value as UiState.Content<ListingDetailUi>).data.title)
    }

    @Test
    fun `une annonce supprimee donne NOT_FOUND`() = runTest {
        val vm = detailVm()
        val body = """{"code":"NOT_FOUND","message":"x"}""".toResponseBody("application/json".toMediaType())
        coEvery { repo.detail("abc") } throws HttpException(Response.error<Any>(404, body))

        vm.load()

        assertEquals(ApiErrorCode.NOT_FOUND, (vm.state.value as UiState.Error).error.code)
    }

    @Test
    fun `le coeur du detail reflete les favoris du serveur`() = runTest {
        assertTrue(detailVm(favorites = setOf("abc")).favorite.value)
        assertFalse(detailVm(favorites = setOf("autre")).favorite.value)
    }

    @Test
    fun `toggle du detail coche tout de suite puis appelle le serveur`() = runTest {
        val vm = detailVm()

        vm.toggleFavorite()

        assertTrue(vm.favorite.value)
        coVerify { repo.setFavorite("abc", true) }
    }

    @Test
    fun `un echec de favori dans le detail remet le coeur comme avant`() = runTest {
        val vm = detailVm()
        coEvery { repo.setFavorite(any(), any()) } throws IOException("coupure")

        vm.toggleFavorite()

        assertFalse(vm.favorite.value)
    }

    @Test
    fun `sans favori l etat est Empty`() = runTest {
        coEvery { repo.favorites() } returns emptyList()

        val vm = FavoritesViewModel(repo)

        assertEquals(UiState.Empty, vm.state.value)
    }

    @Test
    fun `la liste des favoris est affichee dans l ordre du serveur`() = runTest {
        coEvery { repo.favorites() } returns listOf(card(2), card(1))

        val vm = FavoritesViewModel(repo)

        assertEquals(listOf("id-2", "id-1"), (vm.state.value as UiState.Content<List<ListingCardUi>>).data.map { it.id })
    }

    @Test
    fun `retirer le dernier favori donne l etat vide`() = runTest {
        coEvery { repo.favorites() } returns listOf(card(1))
        coEvery { repo.setFavorite(any(), any()) } returns Unit
        val vm = FavoritesViewModel(repo)

        vm.remove("id-1")

        assertEquals(UiState.Empty, vm.state.value)
        coVerify { repo.setFavorite("id-1", false) }
    }

    @Test
    fun `un echec de retrait recharge la liste`() = runTest {
        coEvery { repo.favorites() } returns listOf(card(1), card(2))
        coEvery { repo.setFavorite(any(), any()) } throws IOException("coupure")
        val vm = FavoritesViewModel(repo)

        vm.remove("id-1")

        assertEquals(2, (vm.state.value as UiState.Content<List<ListingCardUi>>).data.size)
    }

    @Test
    fun `une erreur reseau au premier chargement donne l etat Error`() = runTest {
        coEvery { repo.favorites() } throws IOException("coupure")

        val vm = FavoritesViewModel(repo)

        assertEquals(ApiErrorCode.NETWORK, (vm.state.value as UiState.Error).error.code)
    }

    @Test
    fun `un echec de rafraichissement garde la liste deja affichee`() = runTest {
        coEvery { repo.favorites() } returns listOf(card(1))
        val vm = FavoritesViewModel(repo)
        coEvery { repo.favorites() } throws IOException("coupure")

        vm.refresh()

        assertTrue(vm.state.value is UiState.Content<*>)
    }
}
