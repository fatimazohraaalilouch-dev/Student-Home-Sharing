package ma.shs.app.ui.profile

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.tenant.TenantProfileRepository
import javax.inject.Inject

/**
 * État des 3 écrans du profil locataire (partagé par le graphe nav_tenant_profile).
 * S1-13 : GET /establishments et PUT /me/tenant-profile (+ PATCH /me pour la langue) via [TenantProfileRepository].
 */
@HiltViewModel
class TenantProfileViewModel @Inject constructor(
    private val repository: TenantProfileRepository
) : BaseViewModel() {

    private val _draft = MutableStateFlow(TenantProfileDraft())
    val draft: StateFlow<TenantProfileDraft> = _draft

    private var catalog: List<EstablishmentUi> = emptyList()
    private var query: String = ""

    private val _results = MutableStateFlow<List<EstablishmentUi>>(emptyList())
    val results: StateFlow<List<EstablishmentUi>> = _results

    /** État du chargement de la liste des établissements (GET /establishments). */
    private val _loadState = stateHolder<List<EstablishmentUi>>()
    val loadState: StateFlow<UiState<List<EstablishmentUi>>> = _loadState

    /** État de l'envoi du profil ; null = rien en cours. */
    private val _saveState = MutableStateFlow<UiState<Unit>?>(null)
    val saveState: StateFlow<UiState<Unit>?> = _saveState

    /** Charge les établissements depuis l'API, puis les range dans le catalogue de recherche. */
    fun loadEstablishments() {
        load(_loadState, isEmpty = { it.isEmpty() }) {
            repository.establishments().also { setCatalog(it) }
        }
    }

    /**
     * Fournit la liste des établissements. Après un changement de langue le ViewModel survit :
     * l'établissement choisi est retrouvé par son id.
     */
    fun setCatalog(list: List<EstablishmentUi>) {
        catalog = list
        val selected = _draft.value.establishment
        if (selected != null) {
            list.firstOrNull { it.id == selected.id }?.let { _draft.value = _draft.value.copy(establishment = it) }
        }
        refreshResults()
    }

    fun search(text: String) {
        query = text
        refreshResults()
    }

    private fun refreshResults() {
        val q = query.trim().foldForSearch()
        _results.value = if (q.isEmpty()) catalog else catalog.filter {
            it.name.foldForSearch().contains(q) || it.description.foldForSearch().contains(q)
        }
    }

    fun selectEstablishment(establishment: EstablishmentUi) {
        _draft.value = _draft.value.copy(establishment = establishment)
    }

    fun setBudgetMax(value: Int) {
        _draft.value = _draft.value.copy(
            budgetMax = value.coerceIn(TenantProfileDraft.BUDGET_MIN, TenantProfileDraft.BUDGET_MAX)
        )
    }

    fun setMaxDistance(km: Float) {
        _draft.value = _draft.value.copy(
            maxDistanceKm = km.coerceIn(TenantProfileDraft.DISTANCE_MIN_KM, TenantProfileDraft.DISTANCE_MAX_KM)
        )
    }

    fun toggleType(type: ListingType) {
        val current = _draft.value.preferredTypes
        _draft.value = _draft.value.copy(preferredTypes = if (type in current) current - type else current + type)
    }

    fun toggleAmenity(amenity: Amenity) {
        val current = _draft.value.requiredAmenities
        _draft.value = _draft.value.copy(requiredAmenities = if (amenity in current) current - amenity else current + amenity)
    }

    fun setImportance(criterion: Criterion, value: Int) {
        val v = value.coerceIn(0, 100)
        val d = _draft.value
        _draft.value = when (criterion) {
            Criterion.BUDGET -> d.copy(importanceBudget = v)
            Criterion.DISTANCE -> d.copy(importanceDistance = v)
            Criterion.AMENITIES -> d.copy(importanceAmenities = v)
            Criterion.RATING -> d.copy(importanceRating = v)
        }
    }

    /** Envoie la langue (PATCH /me) puis le profil (PUT /me/tenant-profile). Ignoré si un envoi est déjà en cours. */
    fun save(language: String) {
        if (_saveState.value is UiState.Loading) return
        viewModelScope.launch {
            _saveState.value = UiState.Loading
            _saveState.value = try {
                repository.save(_draft.value, language)
                UiState.Content(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    /** À appeler une fois le résultat traité (navigation ou message), pour ne pas le rejouer. */
    fun saveConsumed() {
        _saveState.value = null
    }
}