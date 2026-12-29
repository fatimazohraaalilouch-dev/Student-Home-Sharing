package ma.shs.app.ui.messaging

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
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
import ma.shs.app.data.MeApi
import ma.shs.app.data.copilot.CopilotAdviceDto
import ma.shs.app.data.copilot.CopilotConsentDto
import ma.shs.app.data.copilot.CopilotRepository
import ma.shs.app.data.copilot.CopilotScope
import ma.shs.app.data.messaging.MessageDto
import ma.shs.app.data.messaging.MessagingRepository
import javax.inject.Inject

@HiltViewModel
class ConversationViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: MessagingRepository,
    private val copilotRepository: CopilotRepository,
    private val meApi: MeApi
) : BaseViewModel() {

    private val conversationId: String = checkNotNull(savedState[ARG_CONVERSATION_ID])

    private val _messages = MutableStateFlow<UiState<List<MessageDto>>>(UiState.Loading)
    val messages: StateFlow<UiState<List<MessageDto>>> = _messages

    private val _currentUserId = MutableStateFlow<String?>(null)
    val currentUserId: StateFlow<String?> = _currentUserId

    private val _nextCursor = MutableStateFlow<String?>(null)
    val nextCursor: StateFlow<String?> = _nextCursor

    private val _isLoadingOlder = MutableStateFlow(false)
    val isLoadingOlder: StateFlow<Boolean> = _isLoadingOlder

    private val _olderError = MutableStateFlow<AppError?>(null)
    val olderError: StateFlow<AppError?> = _olderError

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending

    private val _sendState = MutableStateFlow<UiState<MessageDto>?>(null)
    val sendState: StateFlow<UiState<MessageDto>?> = _sendState

    private val _readError = MutableStateFlow<AppError?>(null)
    val readError: StateFlow<AppError?> = _readError

    private val _advice = MutableStateFlow<UiState<CopilotAdviceDto>?>(null)
    val advice: StateFlow<UiState<CopilotAdviceDto>?> = _advice

    private val _activeConsents = MutableStateFlow<Set<CopilotScope>>(emptySet())
    val activeConsents: StateFlow<Set<CopilotScope>> = _activeConsents

    private val _consentDialogRequest = MutableStateFlow(false)
    val consentDialogRequest: StateFlow<Boolean> = _consentDialogRequest

    private val _consentError = MutableStateFlow<AppError?>(null)
    val consentError: StateFlow<AppError?> = _consentError

    private val _isUpdatingConsents = MutableStateFlow(false)
    val isUpdatingConsents: StateFlow<Boolean> = _isUpdatingConsents

    private val _restoredDraft = MutableStateFlow<UiState<String>?>(null)
    val restoredDraft: StateFlow<UiState<String>?> = _restoredDraft

    private val _draftError = MutableStateFlow<AppError?>(null)
    val draftError: StateFlow<AppError?> = _draftError

    private val _draftSaved = MutableStateFlow(false)
    val draftSaved: StateFlow<Boolean> = _draftSaved

    private var initialLoadStarted = false
    private var loadingOlder = false
    private var sending = false
    private var markingRead = false
    private var requestingAdvice = false
    private var updatingConsents = false
    private var draftRestoreStarted = false
    private var draftWriteJob: Job? = null
    private var currentUserIdResolved = false
    private var loadingCurrentUserId = false

    fun load() {
        loadCurrentUserId()
        if (initialLoadStarted && _messages.value !is UiState.Error) return
        initialLoadStarted = true
        _messages.value = UiState.Loading
        viewModelScope.launch {
            try {
                val page = repository.messages(conversationId)
                _nextCursor.value = page.nextCursor
                _messages.value = page.items.toUiState()
                markRead()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _messages.value = UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    private fun loadCurrentUserId() {
        if (currentUserIdResolved || loadingCurrentUserId) return
        loadingCurrentUserId = true
        viewModelScope.launch {
            try {
                _currentUserId.value = meApi.me().id?.takeIf(String::isNotBlank)
                currentUserIdResolved = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _currentUserId.value = null
            } finally {
                loadingCurrentUserId = false
            }
        }
    }

    fun restoreDraft() {
        if (draftRestoreStarted) return
        draftRestoreStarted = true
        _restoredDraft.value = UiState.Loading
        viewModelScope.launch {
            try {
                val content = repository.draft(conversationId)
                _restoredDraft.value = if (content.isNullOrBlank()) UiState.Empty else UiState.Content(content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _restoredDraft.value = UiState.Error(ErrorMapper.map(e))
            }
        }
    }

    fun saveDraftFromEditor(content: String) {
        draftWriteJob?.cancel()
        draftWriteJob = viewModelScope.launch {
            delay(DRAFT_SAVE_DEBOUNCE_MS)
            persistDraft(content)
        }
    }

    fun flushDraftFromEditor(content: String) {
        draftWriteJob?.cancel()
        draftWriteJob = viewModelScope.launch { persistDraft(content) }
    }

    fun useSuggestedReply(): String? {
        val suggestion = (_advice.value as? UiState.Content)?.data?.suggestedReply ?: return null
        draftWriteJob?.cancel()
        viewModelScope.launch { persistDraft(suggestion) }
        return suggestion
    }

    fun saveSuggestedReplyAsDraft() {
        val suggestion = (_advice.value as? UiState.Content)?.data?.suggestedReply ?: return
        draftWriteJob?.cancel()
        viewModelScope.launch { persistDraft(suggestion, notifySaved = true) }
    }

    private suspend fun persistDraft(content: String, notifySaved: Boolean = false) {
        try {
            repository.saveDraft(conversationId, content)
            if (notifySaved) _draftSaved.value = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _draftError.value = ErrorMapper.map(e)
        }
    }

    fun requestAdvice() {
        if (requestingAdvice) return
        requestingAdvice = true
        _advice.value = UiState.Loading
        viewModelScope.launch {
            try {
                val active = copilotRepository.consents()
                    .filter { it.revokedAt == null }
                    .mapTo(mutableSetOf(), CopilotConsentDto::scope)
                _activeConsents.value = active
                if (CopilotScope.CONVERSATION_ANALYSIS !in active) {
                    _advice.value = UiState.Error(AppError(ApiErrorCode.CONSENT_REQUIRED, httpStatus = 422))
                    _consentDialogRequest.value = true
                    return@launch
                }
                _advice.value = UiState.Content(copilotRepository.advice(conversationId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val error = ErrorMapper.map(e)
                _advice.value = UiState.Error(error)
                if (error.code == ApiErrorCode.CONSENT_REQUIRED) {
                    try {
                        refreshActiveConsents()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        // Keep the last known consent state; the request can still be retried from the dialog.
                    }
                    _consentDialogRequest.value = true
                }
            } finally {
                requestingAdvice = false
            }
        }
    }

    fun manageConsents() {
        if (updatingConsents) return
        updatingConsents = true
        _isUpdatingConsents.value = true
        _consentError.value = null
        viewModelScope.launch {
            try {
                refreshActiveConsents()
                _consentDialogRequest.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _consentError.value = ErrorMapper.map(e)
            } finally {
                updatingConsents = false
                _isUpdatingConsents.value = false
            }
        }
    }

    fun grantSelectedConsents(scopes: Set<CopilotScope>) {
        if (scopes.isEmpty() || updatingConsents) return
        updatingConsents = true
        _isUpdatingConsents.value = true
        _consentError.value = null
        viewModelScope.launch {
            try {
                scopes.filterNot { it in _activeConsents.value }.forEach { copilotRepository.grant(it) }
                refreshActiveConsents()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _consentError.value = ErrorMapper.map(e)
            } finally {
                updatingConsents = false
                _isUpdatingConsents.value = false
            }
        }
    }

    fun revokeConsent(scope: CopilotScope) {
        if (updatingConsents || scope !in _activeConsents.value) return
        updatingConsents = true
        _isUpdatingConsents.value = true
        _consentError.value = null
        viewModelScope.launch {
            try {
                copilotRepository.revoke(scope)
                _activeConsents.value = _activeConsents.value - scope
                if (scope == CopilotScope.CONVERSATION_ANALYSIS) _advice.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _consentError.value = ErrorMapper.map(e)
            } finally {
                updatingConsents = false
                _isUpdatingConsents.value = false
            }
        }
    }

    private suspend fun refreshActiveConsents() {
        _activeConsents.value = copilotRepository.consents()
            .filter { it.revokedAt == null }
            .mapTo(mutableSetOf(), CopilotConsentDto::scope)
    }

    fun consumeConsentDialogRequest() {
        _consentDialogRequest.value = false
    }

    fun consumeConsentError() {
        _consentError.value = null
    }

    fun consumeDraftError() {
        _draftError.value = null
    }

    fun consumeDraftSaved() {
        _draftSaved.value = false
    }

    fun loadOlder() {
        val cursor = _nextCursor.value ?: return
        if (loadingOlder) return
        loadingOlder = true
        _isLoadingOlder.value = true
        _olderError.value = null
        viewModelScope.launch {
            try {
                val page = repository.messages(conversationId, cursor)
                val current = (_messages.value as? UiState.Content)?.data.orEmpty()
                _messages.value = (current + page.items).toUiState()
                _nextCursor.value = page.nextCursor
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _olderError.value = ErrorMapper.map(e)
            } finally {
                loadingOlder = false
                _isLoadingOlder.value = false
            }
        }
    }

    fun send(content: String) {
        if (content.isBlank() || content.length > MAX_MESSAGE_LENGTH || sending) return
        sending = true
        _isSending.value = true
        _sendState.value = UiState.Loading
        viewModelScope.launch {
            try {
                val message = repository.sendMessage(conversationId, content)
                val current = (_messages.value as? UiState.Content)?.data.orEmpty()
                _messages.value = (listOf(message) + current.filterNot { it.id == message.id }).toUiState()
                draftWriteJob?.cancel()
                try {
                    repository.deleteDraft(conversationId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    _draftError.value = ErrorMapper.map(e)
                }
                _sendState.value = UiState.Content(message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _sendState.value = UiState.Error(ErrorMapper.map(e))
            } finally {
                sending = false
                _isSending.value = false
            }
        }
    }

    fun markRead() {
        if (markingRead) return
        markingRead = true
        _readError.value = null
        viewModelScope.launch {
            try {
                repository.markRead(conversationId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _readError.value = ErrorMapper.map(e)
            } finally {
                markingRead = false
            }
        }
    }

    fun consumeSendState() {
        _sendState.value = null
    }

    fun consumeOlderError() {
        _olderError.value = null
    }

    fun consumeReadError() {
        _readError.value = null
    }

    private fun List<MessageDto>.toUiState(): UiState<List<MessageDto>> =
        if (isEmpty()) UiState.Empty else UiState.Content(this)

    companion object {
        const val ARG_CONVERSATION_ID = "conversationId"
        const val MAX_MESSAGE_LENGTH = 2_000
        const val DRAFT_SAVE_DEBOUNCE_MS = 300L
    }
}