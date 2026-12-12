package ma.shs.app.ui.owner.publish

import android.net.Uri
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ma.shs.app.R
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.ErrorMapper
import ma.shs.app.common.UiState
import ma.shs.app.data.owner.OwnerListingRepository
import ma.shs.app.data.owner.PhotoRejected
import javax.inject.Inject

/** État de la publication (graphe nav_owner_publish). Le brouillon vit côté API : créé à l'étape 1, patché ensuite. */
@HiltViewModel
class PublishViewModel @Inject constructor(
    private val repository: OwnerListingRepository
) : BaseViewModel() {

    private val _draft = MutableStateFlow(PublishDraft())
    val draft: StateFlow<PublishDraft> = _draft

    /** Enregistrement d'étape ou soumission ; null = rien en cours. */
    private val _op = MutableStateFlow<UiState<Unit>?>(null)
    val op: StateFlow<UiState<Unit>?> = _op

    private val _uploading = MutableStateFlow(false)
    val uploading: StateFlow<Boolean> = _uploading

    /** Messages ponctuels (ressource de chaîne) pour les photos. */
    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val messages: SharedFlow<Int> = _messages

    fun update(block: (PublishDraft) -> PublishDraft) = _draft.update(block)

    /** Le dépôt suit le loyer (« un mois de loyer ») tant que l'utilisateur ne l'a pas modifié. */
    fun setPrice(text: String) = _draft.update {
        it.copy(price = text, deposit = if (it.depositEdited) it.deposit else text)
    }
    fun setDeposit(text: String) = _draft.update { it.copy(deposit = text, depositEdited = true) }

    fun saveStep(step: Int) = run {
        val saved = repository.save(_draft.value, step)
        _draft.update { it.copy(listingId = saved.id, distanceKm = saved.distanceKm ?: it.distanceKm) }
    }

    fun submit() = run { repository.submit(checkNotNull(_draft.value.listingId) { "annonce non créée" }) }

    fun opConsumed() { _op.value = null }

    private fun run(block: suspend () -> Unit) {
        if (_op.value is UiState.Loading) return
        viewModelScope.launch {
            _op.value = UiState.Loading
            _op.value = try {
                block(); UiState.Content(Unit)
            } catch (e: CancellationException) { throw e
            } catch (e: Throwable) { UiState.Error(ErrorMapper.map(e)) }
        }
    }

    fun addPhotos(uris: List<Uri>) {
        val id = _draft.value.listingId ?: return
        val room = PublishDraft.MAX_PHOTOS - _draft.value.photos.size
        if (uris.size > room) _messages.tryEmit(R.string.publish_photo_max)
        viewModelScope.launch {
            _uploading.value = true
            for (uri in uris.take(room.coerceAtLeast(0))) { // une par une : l'ordre de sélection fixe l'ordre des photos
                try {
                    val photo = repository.addPhoto(id, uri)
                    _draft.update { it.copy(photos = it.photos + photo) }
                } catch (e: CancellationException) { throw e
                } catch (e: PhotoRejected) { _messages.tryEmit(e.messageRes)
                } catch (e: Throwable) { _messages.tryEmit(R.string.publish_error_generic) }
            }
            _uploading.value = false
        }
    }

    fun removePhoto(photoId: String) {
        val id = _draft.value.listingId ?: return
        viewModelScope.launch {
            try {
                repository.deletePhoto(id, photoId)
                _draft.update { d -> d.copy(photos = d.photos.filterNot { it.id == photoId }) }
            } catch (e: CancellationException) { throw e
            } catch (e: Throwable) { _messages.tryEmit(R.string.publish_error_generic) }
        }
    }

    /** Appelé à la fin d'un glisser-déposer : la première photo devient la couverture (décision 36). */
    fun reorder(photoIds: List<String>) {
        val id = _draft.value.listingId ?: return
        _draft.update { d -> d.copy(photos = photoIds.mapNotNull { pid -> d.photos.firstOrNull { it.id == pid } }) }
        viewModelScope.launch {
            try { repository.reorder(id, photoIds) }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) { _messages.tryEmit(R.string.publish_error_generic) }
        }
    }
}