package ma.shs.app.ui.messaging

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.messaging.ConversationDto
import ma.shs.app.databinding.FragmentConversationListBinding
import ma.shs.app.ui.common.collectWhenStarted

@AndroidEntryPoint
class ConversationListFragment : Fragment() {
    private var _binding: FragmentConversationListBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationListViewModel by viewModels()
    private val adapter = ConversationAdapter { conversation ->
        findNavController().navigate(
            ConversationListFragmentDirections.actionConversationListToConversation(conversation.id)
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentConversationListBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ViewCompat.setAccessibilityHeading(binding.tvConversationListHeading, true)
        ViewCompat.setAccessibilityHeading(binding.tvEmptyHeading, true)
        binding.rvConversations.adapter = adapter
        binding.btnRetry.setOnClickListener { viewModel.refresh() }
        collectWhenStarted(viewModel.conversations) { render(it) }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun render(state: UiState<List<ConversationDto>>) {
        binding.progress.isVisible = state is UiState.Loading
        binding.rvConversations.isVisible = state is UiState.Content
        binding.llEmpty.isVisible = state is UiState.Empty
        binding.llError.isVisible = state is UiState.Error
        when (state) {
            UiState.Loading, UiState.Empty -> Unit
            is UiState.Content -> adapter.submitList(state.data)
            is UiState.Error -> binding.tvError.text = state.error.toText(requireContext())
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}