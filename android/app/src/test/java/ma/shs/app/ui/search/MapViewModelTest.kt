package ma.shs.app.ui.search

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.UiState
import ma.shs.app.data.listing.ListingRepository
import ma.shs.app.data.listing.SearchPage
import ma.shs.app.data.tenant.CampusPoint
import ma.shs.app.data.tenant.TenantProfileRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelTest {

    private val repo = mockk<ListingRepository>()
    private val profile = mockk<TenantProfileRepository>()
    private val box = MapBox(minLng = -3.95, minLat = 35.20, maxLng = -3.80, maxLat = 35.30)
    private val filters = SearchFilters()

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun card(n: Int, lat: Double? = 35.2 + n / 1000.0, lng: Double? = -3.9) = ListingCardUi(
        id = "id-$n", title = "Annonce $n", priceMonthly = 1500 + n, city = "Ajdir", distanceKm = 1.0,
        rank = n, compatibilityPercent = 80, risk = RiskLevel.LOW, verified = true, latitude = lat, longitude = lng
    )

    private fun viewModel(page: SearchPage = SearchPage(listOf(card(1), card(2)), 0, 2)): MapViewModel {
        coEvery { repo.searchInArea(any(), any(), any()) } returns page
        coEvery { profile.campusPoint() } returns CampusPoint("ENSA Al Hoceïma", 35.17, -3.86)
        return MapViewModel(repo, profile)
    }

    private fun MapViewModel.content() = (state.value as UiState.Content<MapContent>).data

    @Test
    fun `la requete bbox suit le format de l API avec le point decimal`() {
        assertEquals("-3.95000,35.20000,-3.80000,35.30000", box.toQuery())
    }

    @Test
    fun `avant la premiere emprise l etat est Loading`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(UiState.Loading, vm.state.value)
        coVerify(exactly = 0) { repo.searchInArea(any(), any(), any()) }
    }

    @Test
    fun `un deplacement en continu ne declenche qu un seul appel apres 400 ms`() = runTest {
        val vm = viewModel()
        vm.onViewportChanged(box, filters)
        runCurrent()
        advanceTimeBy(300)
        vm.onViewportChanged(box.copy(minLng = -3.96), filters)
        runCurrent()
        advanceTimeBy(300) // 600 ms depuis le premier mouvement, mais seulement 300 depuis le dernier
        runCurrent()
        coVerify(exactly = 0) { repo.searchInArea(any(), any(), any()) }

        advanceTimeBy(150)
        runCurrent()

        coVerify(exactly = 1) { repo.searchInArea(filters, box.copy(minLng = -3.96).toQuery(), any()) }
        assertEquals(2, vm.content().items.size)
    }

    @Test
    fun `la premiere annonce est selectionnee`() = runTest {
        val vm = viewModel()
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()

        assertEquals("id-1", vm.content().selectedId)
        assertEquals(1, vm.content().selectedPosition)
    }

    @Test
    fun `select change l annonce affichee dans l apercu`() = runTest {
        val vm = viewModel()
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()

        vm.select("id-2")

        assertEquals("id-2", vm.content().selected?.id)
        assertEquals(2, vm.content().selectedPosition)
    }

    @Test
    fun `la selection est gardee si l annonce est encore dans la nouvelle emprise`() = runTest {
        val vm = viewModel()
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()
        vm.select("id-2")

        vm.onViewportChanged(box.copy(maxLat = 35.31), filters)
        advanceUntilIdle()

        assertEquals("id-2", vm.content().selectedId)
    }

    @Test
    fun `la selection retombe sur la premiere annonce si elle a quitte l emprise`() = runTest {
        val vm = viewModel()
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()
        vm.select("id-2")
        coEvery { repo.searchInArea(any(), any(), any()) } returns SearchPage(listOf(card(3), card(4)), 0, 2)

        vm.onViewportChanged(box.copy(maxLat = 35.31), filters)
        advanceUntilIdle()

        assertEquals("id-3", vm.content().selectedId)
    }

    @Test
    fun `les annonces sans position ne sont pas placees sur la carte`() = runTest {
        val vm = viewModel(SearchPage(listOf(card(1), card(2, lat = null, lng = null)), 0, 2))
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()

        assertEquals(listOf("id-1"), vm.content().items.map { it.id })
    }

    @Test
    fun `une zone sans annonce donne Empty`() = runTest {
        val vm = viewModel(SearchPage(emptyList(), 0, 0))
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()

        assertEquals(UiState.Empty, vm.state.value)
    }

    @Test
    fun `des annonces hors budget assouplies par le serveur ne sont pas montrees`() = runTest {
        val vm = viewModel(SearchPage(listOf(card(1)), 0, 1, relaxed = "BUDGET"))
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()

        assertEquals(UiState.Empty, vm.state.value)
    }

    @Test
    fun `un echec reseau garde les marqueurs deja affiches`() = runTest {
        val vm = viewModel()
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()
        coEvery { repo.searchInArea(any(), any(), any()) } throws IOException("coupure")

        vm.onViewportChanged(box.copy(maxLat = 35.31), filters)
        advanceUntilIdle()

        assertEquals(2, vm.content().items.size)
    }

    @Test
    fun `l etablissement du profil sert de centre`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals("ENSA Al Hoceïma", vm.campus.value?.name)
    }

    @Test
    fun `sans profil le centre reste inconnu et la carte fonctionne`() = runTest {
        coEvery { repo.searchInArea(any(), any(), any()) } returns SearchPage(listOf(card(1)), 0, 1)
        coEvery { profile.campusPoint() } throws IOException("coupure")
        val vm = MapViewModel(repo, profile)
        vm.onViewportChanged(box, filters)
        advanceUntilIdle()

        assertNull(vm.campus.value)
        assertNotNull((vm.state.value as UiState.Content<MapContent>).data.selected)
        assertTrue(vm.state.value is UiState.Content<*>)
    }
}
