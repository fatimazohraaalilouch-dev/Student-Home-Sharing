package ma.shs.app.ui.messaging

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.copilot.CopilotAdviceDto
import ma.shs.app.data.copilot.CopilotScope
import ma.shs.app.data.messaging.MessageDto
import ma.shs.app.databinding.DialogCopilotConsentBinding
import ma.shs.app.databinding.FragmentConversationBinding
import ma.shs.app.ui.common.collectWhenStarted
import java.util.Locale

@AndroidEntryPoint
class ConversationFragment : Fragment() {
    private var _binding: FragmentConversationBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by viewModels()
    private val adapter = MessageAdapter()
    private var consentDialog: AlertDialog? = null
    private var consentDialogBinding: DialogCopilotConsentBinding? = null
    private var isRestoringDraft = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentConversationBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ViewCompat.setAccessibilityHeading(binding.tvConversationHeading, true)
        ViewCompat.setAccessibilityHeading(binding.tvNoMessagesHeading, true)
        binding.rvMessages.adapter = adapter
        binding.btnRetry.setOnClickListener { viewModel.load() }
        binding.btnLoadOlder.setOnClickListener { viewModel.loadOlder() }
        binding.btnSend.setOnClickListener { viewModel.send(binding.etMessage.text?.toString().orEmpty()) }
        binding.btnPrivateAdvice.setOnClickListener { viewModel.requestAdvice() }
        binding.btnManageCopilotConsents.setOnClickListener { viewModel.manageConsents() }
        binding.btnUseSuggestedReply.setOnClickListener {
            val suggestion = viewModel.useSuggestedReply() ?: return@setOnClickListener
            binding.etMessage.setText(suggestion)
            binding.etMessage.setSelection(suggestion.length)
            binding.etMessage.requestFocus()
        }
        binding.btnSaveSuggestedReply.setOnClickListener {
            viewModel.saveSuggestedReplyAsDraft()
        }
        binding.etMessage.doAfterTextChanged {
            updateSendButton(viewModel.isSending.value)
            if (!isRestoringDraft) viewModel.saveDraftFromEditor(it?.toString().orEmpty())
        }

        collectWhenStarted(viewModel.messages) { renderMessages(it) }
        collectWhenStarted(viewModel.currentUserId) { adapter.setCurrentUserId(it) }
        collectWhenStarted(viewModel.nextCursor) { binding.btnLoadOlder.isVisible = it != null }
        collectWhenStarted(viewModel.isLoadingOlder) {
            binding.btnLoadOlder.isEnabled = !it
            binding.btnLoadOlder.setText(if (it) R.string.messaging_loading_older else R.string.messaging_load_older)
        }
        collectWhenStarted(viewModel.isSending) { updateSendButton(it) }
        collectWhenStarted(viewModel.sendState) { renderSendState(it) }
        collectWhenStarted(viewModel.advice) { renderAdvice(it) }
        collectWhenStarted(viewModel.restoredDraft) { state ->
            if (state is UiState.Content && binding.etMessage.text.isNullOrEmpty()) {
                isRestoringDraft = true
                binding.etMessage.setText(state.data)
                binding.etMessage.setSelection(state.data.length)
                isRestoringDraft = false
            }
        }
        collectWhenStarted(viewModel.activeConsents) { renderConsentDialog(it) }
        collectWhenStarted(viewModel.isUpdatingConsents) { renderConsentDialog(viewModel.activeConsents.value) }
        collectWhenStarted(viewModel.consentDialogRequest) { requested ->
            if (requested) {
                showConsentDialog()
                viewModel.consumeConsentDialogRequest()
            }
        }
        collectWhenStarted(viewModel.consentError) { error ->
            if (error != null) {
                viewModel.consumeConsentError()
                Snackbar.make(binding.root, error.toText(requireContext()), Snackbar.LENGTH_LONG).show()
            }
        }
        collectWhenStarted(viewModel.draftError) { error ->
            if (error != null) {
                viewModel.consumeDraftError()
                Snackbar.make(binding.root, error.toText(requireContext()), Snackbar.LENGTH_LONG).show()
            }
        }
        collectWhenStarted(viewModel.draftSaved) { saved ->
            if (saved) {
                viewModel.consumeDraftSaved()
                Snackbar.make(binding.root, R.string.copilot_suggestion_saved, Snackbar.LENGTH_SHORT).show()
            }
        }
        collectWhenStarted(viewModel.olderError) { error ->
            if (error != null) {
                viewModel.consumeOlderError()
                Snackbar.make(binding.root, error.toText(requireContext()), Snackbar.LENGTH_LONG)
                    .setAction(R.string.common_retry) { viewModel.loadOlder() }
                    .show()
            }
        }
        collectWhenStarted(viewModel.readError) { error ->
            if (error != null) {
                viewModel.consumeReadError()
                Snackbar.make(binding.root, error.toText(requireContext()), Snackbar.LENGTH_LONG)
                    .setAction(R.string.common_retry) { viewModel.markRead() }
                    .show()
            }
        }
        viewModel.load()
        viewModel.restoreDraft()
    }

    private fun renderAdvice(state: UiState<CopilotAdviceDto>?) {
        binding.scrollCopilotAdvice.isVisible = state != null
        binding.progressAdvice.isVisible = state is UiState.Loading
        binding.tvAdviceError.isVisible = state is UiState.Error
        binding.llAdviceContent.isVisible = state is UiState.Content
        binding.btnPrivateAdvice.isEnabled = state !is UiState.Loading
        if (state is UiState.Error) {
            binding.tvAdviceError.text = state.error.toText(requireContext())
        }
        if (state is UiState.Content) {
            val advice = state.data
            binding.tvAdviceSummary.text = advice.summary
            val certainty = when (advice.certainty.uppercase(Locale.ROOT)) {
                "LOW" -> getString(R.string.copilot_certainty_low)
                "MEDIUM" -> getString(R.string.copilot_certainty_medium)
                "HIGH" -> getString(R.string.copilot_certainty_high)
                else -> advice.certainty
            }
            binding.tvAdviceCertainty.text = getString(R.string.copilot_certainty_label, certainty)

            val attentionPoints = advice.attentionPoints.orEmpty().filter(String::isNotBlank)
            binding.tvAdviceAttention.isVisible = attentionPoints.isNotEmpty()
            if (attentionPoints.isNotEmpty()) {
                binding.tvAdviceAttention.text = getString(
                    R.string.copilot_attention_points,
                    attentionPoints.joinToString("\n") { "• $it" }
                )
            }

            val options = advice.options.orEmpty().filter(String::isNotBlank)
            binding.tvAdviceOptions.isVisible = options.isNotEmpty()
            if (options.isNotEmpty()) {
                binding.tvAdviceOptions.text = getString(
                    R.string.copilot_options,
                    options.joinToString("\n") { "• $it" }
                )
            }
            binding.tvAdviceDisclaimer.text = advice.disclaimer
            binding.tvSuggestedReply.text = advice.suggestedReply
        }
    }

    private fun showConsentDialog() {
        if (consentDialog?.isShowing == true) return
        val dialogBinding = DialogCopilotConsentBinding.inflate(layoutInflater)
        ViewCompat.setAccessibilityHeading(dialogBinding.tvAnalysisHeading, true)
        ViewCompat.setAccessibilityHeading(dialogBinding.tvAutoSuggestionsHeading, true)
        consentDialogBinding = dialogBinding
        renderConsentDialog(viewModel.activeConsents.value)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.copilot_consent_dialog_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.copilot_not_now, null)
            .setPositiveButton(R.string.copilot_allow_selected) { _, _ ->
                val selected = buildSet {
                    if (dialogBinding.cbAllowAnalysis.isChecked) add(CopilotScope.CONVERSATION_ANALYSIS)
                    if (dialogBinding.cbAllowAutoSuggestions.isChecked) add(CopilotScope.AUTO_SUGGESTIONS)
                }
                viewModel.grantSelectedConsents(selected)
            }
            .create()
        dialog.setOnDismissListener {
            consentDialog = null
            consentDialogBinding = null
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).minHeight = resources.getDimensionPixelSize(R.dimen.touch_target_min)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).minHeight = resources.getDimensionPixelSize(R.dimen.touch_target_min)
            renderConsentDialog(viewModel.activeConsents.value)
        }
        consentDialog = dialog
        dialog.show()
    }

    private fun renderConsentDialog(active: Set<CopilotScope>) {
        val dialogBinding = consentDialogBinding ?: return
        val updating = viewModel.isUpdatingConsents.value
        val analysisActive = CopilotScope.CONVERSATION_ANALYSIS in active
        val autoSuggestionsActive = CopilotScope.AUTO_SUGGESTIONS in active

        dialogBinding.cbAllowAnalysis.isEnabled = !analysisActive && !updating
        dialogBinding.cbAllowAutoSuggestions.isEnabled = !autoSuggestionsActive && !updating
        dialogBinding.tvAnalysisStatus.setText(
            if (analysisActive) R.string.copilot_consent_active else R.string.copilot_consent_inactive
        )
        dialogBinding.tvAutoSuggestionsStatus.setText(
            if (autoSuggestionsActive) R.string.copilot_consent_active else R.string.copilot_consent_inactive
        )
        dialogBinding.btnRevokeAnalysis.isVisible = analysisActive
        dialogBinding.btnRevokeAutoSuggestions.isVisible = autoSuggestionsActive
        dialogBinding.btnRevokeAnalysis.isEnabled = !updating
        dialogBinding.btnRevokeAutoSuggestions.isEnabled = !updating
        dialogBinding.btnRevokeAnalysis.setOnClickListener {
            viewModel.revokeConsent(CopilotScope.CONVERSATION_ANALYSIS)
        }
        dialogBinding.btnRevokeAutoSuggestions.setOnClickListener {
            viewModel.revokeConsent(CopilotScope.AUTO_SUGGESTIONS)
        }
        consentDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !updating
    }

    private fun renderMessages(state: UiState<List<MessageDto>>) {
        binding.progress.isVisible = state is UiState.Loading
        binding.rvMessages.isVisible = state is UiState.Content
        binding.llEmpty.isVisible = state is UiState.Empty
        binding.llError.isVisible = state is UiState.Error
        when (state) {
            UiState.Loading, UiState.Empty -> Unit
            is UiState.Content -> adapter.submitList(state.data)
            is UiState.Error -> binding.tvError.text = state.error.toText(requireContext())
        }
    }

    private fun renderSendState(state: UiState<MessageDto>?) {
        when (state) {
            is UiState.Content -> {
                if (binding.etMessage.text?.toString() == state.data.content) binding.etMessage.text?.clear()
                binding.rvMessages.scrollToPosition(0)
                viewModel.consumeSendState()
            }
            is UiState.Error -> {
                viewModel.consumeSendState()
                Snackbar.make(binding.root, state.error.toText(requireContext()), Snackbar.LENGTH_LONG).show()
            }
            else -> Unit
        }
    }

    private fun updateSendButton(isSending: Boolean) {
        val content = binding.etMessage.text?.toString().orEmpty()
        val canSend = content.isNotBlank() && content.length <= ConversationViewModel.MAX_MESSAGE_LENGTH && !isSending
        binding.btnSend.isEnabled = canSend
        val label = if (isSending) R.string.messaging_sending else R.string.messaging_send
        binding.btnSend.setText(label)
        binding.btnSend.contentDescription = getString(label)
    }

    override fun onStop() {
        if (_binding != null && !isRestoringDraft) {
            viewModel.flushDraftFromEditor(binding.etMessage.text?.toString().orEmpty())
        }
        super.onStop()
    }

    override fun onDestroyView() {
        consentDialog?.dismiss()
        consentDialog = null
        consentDialogBinding = null
        _binding = null
        super.onDestroyView()
    }
}