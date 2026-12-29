package ma.shs.app.ui.messaging

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import ma.shs.app.common.BaseViewModel
import ma.shs.app.common.UiState
import ma.shs.app.data.messaging.ConversationDto
import ma.shs.app.data.messaging.MessagingRepository
import javax.inject.Inject

@HiltViewModel
class ConversationListViewModel @Inject constructor(
    private val repository: MessagingRepository
) : BaseViewModel() {

    private val _conversations = stateHolder<List<ConversationDto>>()
    val conversations: StateFlow<UiState<List<ConversationDto>>> = _conversations

    fun refresh() {
        load(_conversations, isEmpty = { it.isEmpty() }) { repository.conversations() }
    }
}