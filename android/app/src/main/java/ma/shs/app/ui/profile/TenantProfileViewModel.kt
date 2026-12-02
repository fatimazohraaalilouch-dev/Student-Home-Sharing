package ma.shs.app.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.TenantProfileRepository
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** Résultat de l'envoi du profil (PUT /me/tenant-profile), à la fin de l'étape 3. */
sealed interface SaveState {
    object Idle : SaveState
    object Saving : SaveState
    object Saved : SaveState
    data class Failed(val error: AppError) : SaveState
}

/**
 * État des 3 écrans du profil locataire (partagé par le graphe nav_tenant_profile : un retour arrière
 * garde les valeurs, un changement de langue ou une rotation aussi).
 * [context] et [debounceMs] existent pour les tests ; en production : contexte par défaut et 300 ms.
 */
class TenantProfileViewModel(
    private val repository: TenantProfileRepository,
    private val context: CoroutineContext = EmptyCoroutineContext,
    private val debounceMs: Long = SEARCH_DEBOUNCE_MS
) : BaseViewModel() {

    private val _draft = MutableStateFlow(TenantProfileDraft())
    val draft: StateFlow<TenantProfileDraft> = _draft

    private val _establishments = MutableStateFlow<UiState<List<EstablishmentUi>>>(UiState.Loading)
    val establishments: StateFlow<UiState<List<EstablishmentUi>>> = _establishments

    private val _saveState = MutableStateFlow<SaveState>(SaveState.Idle)
    val saveState: StateFlow<SaveState> = _saveState

    private var query = ""
    private var searchJob: Job? = null
    private var saveJob: Job? = null

    /** Vrai dès que l'étudiant modifie une valeur : le profil reçu du serveur ne l'écrase plus. */
    private var edited = false

    init {
        loadSavedProfile()
        runSearch(immediate = true)
    }

    /** GET /me/tenant-profile. 404 : première ouverture, on garde les valeurs par défaut. Autre erreur : idem, sans bloquer. */
    private fun loadSavedProfile() {
        viewModelScope.launch(context) {
            val saved = try {
                repository.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                null
            }
            if (saved != null && !edited) {
                _draft.value = saved
                resolveSelection()
            }
        }
    }

    /** Saisie dans le champ de recherche : appel différé de 300 ms (GET /establishments?query=). */
    fun search(text: String) {
        query = text
        runSearch(immediate = false)
    }

    /** « Réessayer » après une erreur de la liste. */
    fun retrySearch() = runSearch(immediate = true)

    private fun runSearch(immediate: Boolean) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch(context) {
            if (!immediate) delay(debounceMs)
            _establishments.value = UiState.Loading
            _establishments.value = try {
                val list = repository.searchEstablishments(query)
                if (list.isEmpty()) UiState.Empty else UiState.Content(list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                UiState.Error(ErrorMapper.map(e))
            }
            resolveSelection()
        }
    }

    /** Le profil enregistré ne contient que l'identifiant : on retrouve le nom dans la liste reçue. */
    private fun resolveSelection() {
        val selected = _draft.value.establishment ?: return
        val list = (_establishments.value as? UiState.Content)?.data ?: return
        val match = list.firstOrNull { it.id == selected.id } ?: return
        if (match != selected) _draft.value = _draft.value.copy(establishment = match)
    }

    fun selectEstablishment(establishment: EstablishmentUi) = edit { it.copy(establishment = establishment) }

    fun setBudgetMax(value: Int) = edit {
        it.copy(budgetMax = value.coerceIn(TenantProfileDraft.BUDGET_MIN, TenantProfileDraft.BUDGET_MAX))
    }

    fun setMaxDistance(km: Float) = edit {
        it.copy(maxDistanceKm = km.coerceIn(TenantProfileDraft.DISTANCE_MIN_KM, TenantProfileDraft.DISTANCE_MAX_KM))
    }

    fun toggleType(type: ListingType) = edit {
        it.copy(preferredTypes = if (type in it.preferredTypes) it.preferredTypes - type else it.preferredTypes + type)
    }

    fun toggleAmenity(amenity: Amenity) = edit {
        it.copy(
            requiredAmenities = if (amenity in it.requiredAmenities) it.requiredAmenities - amenity
            else it.requiredAmenities + amenity
        )
    }

    fun setImportance(criterion: Criterion, value: Int) {
        val v = value.coerceIn(0, 100)
        edit {
            when (criterion) {
                Criterion.BUDGET -> it.copy(importanceBudget = v)
                Criterion.DISTANCE -> it.copy(importanceDistance = v)
                Criterion.AMENITIES -> it.copy(importanceAmenities = v)
                Criterion.RATING -> it.copy(importanceRating = v)
            }
        }
    }

    private fun edit(change: (TenantProfileDraft) -> TenantProfileDraft) {
        edited = true
        _draft.value = change(_draft.value)
    }

    /** PUT /me/tenant-profile, appelé une seule fois, à la fin de l'étape 3. */
    fun save() {
        if (_saveState.value == SaveState.Saving) return
        if (_draft.value.establishment == null) {
            _saveState.value = SaveState.Failed(AppError(ApiErrorCode.VALIDATION_ERROR))
            return
        }
        _saveState.value = SaveState.Saving
        saveJob = viewModelScope.launch(context) {
            _saveState.value = try {
                repository.save(_draft.value)
                SaveState.Saved
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                SaveState.Failed(ErrorMapper.map(e))
            }
        }
    }

    /** L'écran a réagi (navigation ou message) : on revient à Idle pour ne pas rejouer l'événement. */
    fun acknowledgeSave() {
        _saveState.value = SaveState.Idle
    }
}

const val SEARCH_DEBOUNCE_MS = 300L

class TenantProfileViewModelFactory(private val repository: TenantProfileRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = TenantProfileViewModel(repository) as T
}
