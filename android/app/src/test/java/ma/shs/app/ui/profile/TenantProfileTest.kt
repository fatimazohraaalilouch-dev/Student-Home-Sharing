package ma.shs.app.ui.profile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.data.tenant.TenantProfileRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** Faux repository : aucun réseau, on contrôle les réponses. */
private class FakeRepo(
    private val establishments: List<EstablishmentUi> = emptyList(),
    private val fail: Boolean = false
) : TenantProfileRepository {
    var savedLanguage: String? = null
    var savedDraft: TenantProfileDraft? = null

    override suspend fun establishments(): List<EstablishmentUi> {
        if (fail) throw IOException("réseau")
        return establishments
    }

    override suspend fun save(draft: TenantProfileDraft, language: String) {
        if (fail) throw IOException("réseau")
        savedDraft = draft
        savedLanguage = language
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TenantProfileTest {

    private val ensah = EstablishmentUi("1", "ENSA Al Hoceïma", "École Nationale des Sciences Appliquées\nAjdir, Al Hoceïma")
    private val fst = EstablishmentUi("2", "Faculté des Sciences et Techniques", "Al Hoceïma · Université Abdelmalek Essaâdi")
    private val ispits = EstablishmentUi("3", "ISPITS Al Hoceïma", "Al Hoceïma · Ministère de la Santé")

    private fun newVm(repo: TenantProfileRepository = FakeRepo()) = TenantProfileViewModel(repo)

    // viewModelScope utilise Dispatchers.Main : on le remplace par un dispatcher de test.
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun valeursParDefaut_correspondentALaBase() {
        val d = newVm().draft.value
        assertEquals(90, d.importanceBudget)
        assertEquals(75, d.importanceDistance)
        assertEquals(70, d.importanceAmenities)
        assertEquals(40, d.importanceRating)
        assertEquals(2000, d.budgetMax)
        assertEquals(3f, d.maxDistanceKm, 0f)
        assertTrue(d.preferredTypes.isEmpty())
        assertTrue(d.requiredAmenities.isEmpty())
        assertNull(d.establishment)
    }

    @Test
    fun niveauxDImportance_commeSurLaMaquette() {
        assertEquals(ImportanceLevel.VERY_IMPORTANT, importanceLevel(90))
        assertEquals(ImportanceLevel.IMPORTANT, importanceLevel(75))
        assertEquals(ImportanceLevel.IMPORTANT, importanceLevel(70))
        assertEquals(ImportanceLevel.SECONDARY, importanceLevel(40))
    }

    @Test
    fun niveauxDImportance_aux_bornes() {
        assertEquals(ImportanceLevel.VERY_IMPORTANT, importanceLevel(80))
        assertEquals(ImportanceLevel.IMPORTANT, importanceLevel(79))
        assertEquals(ImportanceLevel.IMPORTANT, importanceLevel(50))
        assertEquals(ImportanceLevel.SECONDARY, importanceLevel(49))
        assertEquals(ImportanceLevel.SECONDARY, importanceLevel(0))
    }

    @Test
    fun importance_estLimiteEntre0Et100() {
        val vm = newVm()
        vm.setImportance(Criterion.BUDGET, 150)
        vm.setImportance(Criterion.RATING, -5)
        assertEquals(100, vm.draft.value.importanceBudget)
        assertEquals(0, vm.draft.value.importanceRating)
    }

    @Test
    fun importance_modifieSeulementLeCritereDemande() {
        val vm = newVm()
        vm.setImportance(Criterion.DISTANCE, 20)
        assertEquals(20, vm.draft.value.importanceDistance)
        assertEquals(90, vm.draft.value.importanceBudget)
        assertEquals(70, vm.draft.value.importanceAmenities)
    }

    @Test
    fun budgetEtDistance_sontBornes() {
        val vm = newVm()
        vm.setBudgetMax(100)
        assertEquals(500, vm.draft.value.budgetMax)
        vm.setBudgetMax(9000)
        assertEquals(3000, vm.draft.value.budgetMax)
        vm.setMaxDistance(0f)
        assertEquals(0.5f, vm.draft.value.maxDistanceKm, 0f)
        vm.setMaxDistance(12f)
        assertEquals(5f, vm.draft.value.maxDistanceKm, 0f)
    }

    @Test
    fun typesEtEquipements_sAjoutentEtSeRetirent() {
        val vm = newVm()
        vm.toggleType(ListingType.STUDIO)
        vm.toggleType(ListingType.SHARED_ROOM)
        vm.toggleType(ListingType.STUDIO)
        assertEquals(setOf(ListingType.SHARED_ROOM), vm.draft.value.preferredTypes)
        vm.toggleAmenity(Amenity.WIFI)
        vm.toggleAmenity(Amenity.DESK)
        assertEquals(setOf(Amenity.WIFI, Amenity.DESK), vm.draft.value.requiredAmenities)
        vm.toggleAmenity(Amenity.WIFI)
        assertFalse(Amenity.WIFI in vm.draft.value.requiredAmenities)
    }

    @Test
    fun catalogue_codesCorrespondentALApi() {
        assertEquals(listOf("ROOM", "STUDIO", "APARTMENT", "SHARED_ROOM"), ListingType.values().map { it.code })
        assertEquals(
            listOf("WIFI", "HOT_WATER", "KITCHEN", "WASHER", "DESK", "AIR_CONDITIONING"),
            Amenity.values().map { it.code }
        )
    }

    @Test
    fun recherche_ignoreAccentsEtCasse() {
        val vm = newVm()
        vm.setCatalog(listOf(ensah, fst, ispits))
        vm.search("hoceima")
        assertEquals(listOf(ensah, fst, ispits), vm.results.value)
        vm.search("ENSA")
        assertEquals(listOf(ensah), vm.results.value)
        vm.search("faculte")
        assertEquals(listOf(fst), vm.results.value)
    }

    @Test
    fun recherche_vide_renvoieToutEtSansResultat_renvoieUneListeVide() {
        val vm = newVm()
        vm.setCatalog(listOf(ensah, fst))
        vm.search("   ")
        assertEquals(2, vm.results.value.size)
        vm.search("zzzz")
        assertTrue(vm.results.value.isEmpty())
    }

    @Test
    fun catalogue_rechargeDansUneAutreLangue_gardeLaSelectionParId() {
        val vm = newVm()
        vm.setCatalog(listOf(ensah, fst))
        vm.selectEstablishment(fst)
        val fstEn = EstablishmentUi("2", "Faculty of Science and Technology", "Al Hoceima")
        vm.setCatalog(listOf(ensah.copy(name = "ENSA Al Hoceima"), fstEn))
        assertEquals(fstEn, vm.draft.value.establishment)
        assertEquals("ENSA Al Hoceima", vm.results.value.first().name)
    }

    @Test
    fun selectionDEtablissement_estGardeeDansLeBrouillon() {
        val vm = newVm()
        vm.selectEstablishment(fst)
        assertEquals("2", vm.draft.value.establishment?.id)
    }

    // ---------- S1-13 : appels à l'API (repository simulé) ----------

    @Test
    fun loadEstablishments_remplitLaListeDeResultats() {
        val vm = newVm(FakeRepo(establishments = listOf(ensah, fst)))
        vm.loadEstablishments()
        assertTrue(vm.loadState.value is UiState.Content)
        assertEquals(listOf(ensah, fst), vm.results.value)
    }

    @Test
    fun loadEstablishments_horsLigne_donneUneErreurNetwork() {
        val vm = newVm(FakeRepo(fail = true))
        vm.loadEstablishments()
        val state = vm.loadState.value as UiState.Error
        assertEquals(ApiErrorCode.NETWORK, state.error.code)
    }

    @Test
    fun save_envoieLeBrouillonEtLaLangue_puisPasseEnContent() {
        val repo = FakeRepo()
        val vm = newVm(repo)
        vm.selectEstablishment(fst)
        vm.setBudgetMax(1500)
        vm.save("ar")
        assertEquals("ar", repo.savedLanguage)
        assertEquals(1500, repo.savedDraft?.budgetMax)
        assertEquals("2", repo.savedDraft?.establishment?.id)
        assertTrue(vm.saveState.value is UiState.Content)
    }

    @Test
    fun save_horsLigne_donneUneErreurNetwork() {
        val vm = newVm(FakeRepo(fail = true))
        vm.selectEstablishment(fst)
        vm.save("fr")
        val state = vm.saveState.value as UiState.Error
        assertEquals(ApiErrorCode.NETWORK, state.error.code)
    }

    @Test
    fun saveConsumed_remetLEtatAZero() {
        val vm = newVm()
        vm.selectEstablishment(fst)
        vm.save("fr")
        vm.saveConsumed()
        assertNull(vm.saveState.value)
    }
}