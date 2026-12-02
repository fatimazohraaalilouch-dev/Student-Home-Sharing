package ma.shs.app.ui.profile

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.data.TenantProfileRepository
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

private val ensah = EstablishmentUi("1", "ENSAH", "Al Hoceima · Université Abdelmalek Essaâdi")
private val fst = EstablishmentUi("2", "FST Al Hoceima", "Al Hoceima · Université Abdelmalek Essaâdi")

private class FakeRepository(
    var profile: CompletableDeferred<TenantProfileDraft?> = CompletableDeferred(null),
    var establishments: List<EstablishmentUi> = listOf(ensah, fst),
    var searchFailure: Throwable? = null,
    var saveFailure: Throwable? = null,
    var saveGate: CompletableDeferred<Unit>? = null
) : TenantProfileRepository {
    val queries = mutableListOf<String>()
    var saveCalls = 0
    var saved: TenantProfileDraft? = null

    override suspend fun load(): TenantProfileDraft? = profile.await()

    override suspend fun save(draft: TenantProfileDraft) {
        saveCalls++
        saveGate?.await()
        saveFailure?.let { throw it }
        saved = draft
    }

    override suspend fun searchEstablishments(query: String): List<EstablishmentUi> {
        queries += query
        searchFailure?.let { throw it }
        return establishments.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    }
}

private fun viewModel(repo: FakeRepository) = TenantProfileViewModel(repo, Dispatchers.Unconfined, debounceMs = 0)

private fun httpError(code: Int, body: String) =
    HttpException(Response.error<Any>(code, body.toResponseBody("application/json".toMediaType())))

class TenantProfileTest {

    @Test
    fun valeursParDefaut_correspondentALaBase() {
        val d = viewModel(FakeRepository()).draft.value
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
        assertEquals(ImportanceLevel.VERY_IMPORTANT, importanceLevel(80))
        assertEquals(ImportanceLevel.IMPORTANT, importanceLevel(79))
        assertEquals(ImportanceLevel.IMPORTANT, importanceLevel(50))
        assertEquals(ImportanceLevel.SECONDARY, importanceLevel(49))
    }

    @Test
    fun importance_estLimiteEntre0Et100_etNeModifieQueLeCritereDemande() {
        val vm = viewModel(FakeRepository())
        vm.setImportance(Criterion.BUDGET, 150)
        vm.setImportance(Criterion.RATING, -5)
        vm.setImportance(Criterion.DISTANCE, 20)
        val d = vm.draft.value
        assertEquals(100, d.importanceBudget)
        assertEquals(0, d.importanceRating)
        assertEquals(20, d.importanceDistance)
        assertEquals(70, d.importanceAmenities)
    }

    @Test
    fun budgetEtDistance_sontBornes() {
        val vm = viewModel(FakeRepository())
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
    fun valeursDuServeur_sontRamenneesSurLaGrilleDesCurseurs() {
        assertEquals(1800, snapBudget(1750.0))
        assertEquals(500, snapBudget(120.0))
        assertEquals(3000, snapBudget(99999.0))
        assertEquals(2.5f, snapDistance(2.7), 0f)
        assertEquals(0.5f, snapDistance(0.1), 0f)
        assertEquals(5f, snapDistance(40.0), 0f)
    }

    @Test
    fun typesEtEquipements_sAjoutentEtSeRetirent() {
        val vm = viewModel(FakeRepository())
        vm.toggleType(ListingType.STUDIO)
        vm.toggleType(ListingType.SHARED_ROOM)
        vm.toggleType(ListingType.STUDIO)
        assertEquals(setOf(ListingType.SHARED_ROOM), vm.draft.value.preferredTypes)
        vm.toggleAmenity(Amenity.WIFI)
        vm.toggleAmenity(Amenity.DESK)
        vm.toggleAmenity(Amenity.WIFI)
        assertEquals(setOf(Amenity.DESK), vm.draft.value.requiredAmenities)
    }

    @Test
    fun codesDuCatalogue_correspondentALApi() {
        assertEquals(listOf("ROOM", "STUDIO", "APARTMENT", "SHARED_ROOM"), ListingType.values().map { it.code })
        assertEquals(
            listOf("WIFI", "HOT_WATER", "KITCHEN", "WASHER", "DESK", "AIR_CONDITIONING"),
            Amenity.values().map { it.code }
        )
    }

    @Test
    fun ouverture_chargeLaListeDesEtablissements() {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        assertEquals(listOf(""), repo.queries)
        assertEquals(UiState.Content(listOf(ensah, fst)), vm.establishments.value)
    }

    @Test
    fun recherche_transmetLeTexteAuServeur_etAucunResultatDonneVide() {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        vm.search("fst")
        assertEquals("fst", repo.queries.last())
        assertEquals(UiState.Content(listOf(fst)), vm.establishments.value)
        vm.search("zzzz")
        assertEquals(UiState.Empty, vm.establishments.value)
    }

    @Test
    fun recherche_horsLigne_donneUneErreurReseau_puisReessayerFonctionne() {
        val repo = FakeRepository(searchFailure = IOException("hors ligne"))
        val vm = viewModel(repo)
        val state = vm.establishments.value as UiState.Error
        assertEquals(ApiErrorCode.NETWORK, state.error.code)
        repo.searchFailure = null
        vm.retrySearch()
        assertEquals(UiState.Content(listOf(ensah, fst)), vm.establishments.value)
    }

    @Test
    fun premiereOuverture_profilAbsent_gardeLesValeursParDefaut() {
        val vm = viewModel(FakeRepository(profile = CompletableDeferred(null)))
        assertEquals(TenantProfileDraft(), vm.draft.value)
    }

    @Test
    fun profilEnregistre_remplitLeBrouillon_etRetrouveLeNomDeLEtablissement() {
        val saved = TenantProfileDraft(
            establishment = EstablishmentUi("2", "", ""),
            budgetMax = 1500,
            preferredTypes = setOf(ListingType.STUDIO),
            importanceRating = 10
        )
        val vm = viewModel(FakeRepository(profile = CompletableDeferred(saved)))
        val d = vm.draft.value
        assertEquals(fst, d.establishment)
        assertEquals(1500, d.budgetMax)
        assertEquals(setOf(ListingType.STUDIO), d.preferredTypes)
        assertEquals(10, d.importanceRating)
    }

    @Test
    fun profilArrivantEnRetard_neRemplacePasUneSaisieEnCours() {
        val gate = CompletableDeferred<TenantProfileDraft?>()
        val vm = viewModel(FakeRepository(profile = gate))
        vm.setBudgetMax(900)
        gate.complete(TenantProfileDraft(establishment = EstablishmentUi("2", "", ""), budgetMax = 2500))
        assertEquals(900, vm.draft.value.budgetMax)
        assertNull(vm.draft.value.establishment)
    }

    @Test
    fun envoi_reussi_publieSavedEtEnvoieLeBrouillon() {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        vm.selectEstablishment(ensah)
        vm.setBudgetMax(1200)
        vm.save()
        assertEquals(SaveState.Saved, vm.saveState.value)
        assertEquals(1200, repo.saved?.budgetMax)
        assertEquals("1", repo.saved?.establishment?.id)
        vm.acknowledgeSave()
        assertEquals(SaveState.Idle, vm.saveState.value)
    }

    @Test
    fun envoi_sansEtablissement_estRefuseLocalement() {
        val repo = FakeRepository()
        val vm = viewModel(repo)
        vm.save()
        val failed = vm.saveState.value as SaveState.Failed
        assertEquals(ApiErrorCode.VALIDATION_ERROR, failed.error.code)
        assertEquals(0, repo.saveCalls)
    }

    @Test
    fun envoi_erreur400_conserveLesDetailsParChamp() {
        val body = """{"code":"VALIDATION_ERROR","message":"x","details":{"budgetMax":"obligatoire"}}"""
        val repo = FakeRepository(saveFailure = httpError(400, body))
        val vm = viewModel(repo)
        vm.selectEstablishment(ensah)
        vm.save()
        val failed = vm.saveState.value as SaveState.Failed
        assertEquals(ApiErrorCode.VALIDATION_ERROR, failed.error.code)
        assertEquals("obligatoire", failed.error.fieldErrors["budgetMax"])
        assertEquals(ensah, vm.draft.value.establishment)
    }

    @Test
    fun envoi_horsLigne_donneUneErreurReseau_etLesValeursRestent() {
        val repo = FakeRepository(saveFailure = IOException("hors ligne"))
        val vm = viewModel(repo)
        vm.selectEstablishment(ensah)
        vm.setBudgetMax(800)
        vm.save()
        assertEquals(ApiErrorCode.NETWORK, (vm.saveState.value as SaveState.Failed).error.code)
        assertEquals(800, vm.draft.value.budgetMax)
    }

    @Test
    fun envoi_pendantUnEnvoi_unDeuxiemeClicEstIgnore() {
        val gate = CompletableDeferred<Unit>()
        val repo = FakeRepository(saveGate = gate)
        val vm = viewModel(repo)
        vm.selectEstablishment(ensah)
        vm.save()
        assertEquals(SaveState.Saving, vm.saveState.value)
        vm.save()
        assertEquals(1, repo.saveCalls)
        gate.complete(Unit)
        assertEquals(SaveState.Saved, vm.saveState.value)
        assertFalse(vm.saveState.value is SaveState.Failed)
    }
}
