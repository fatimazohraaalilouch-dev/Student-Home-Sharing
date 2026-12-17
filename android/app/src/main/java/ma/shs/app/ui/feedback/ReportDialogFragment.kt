package ma.shs.app.ui.feedback

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.feedback.ReportReason
import ma.shs.app.databinding.DialogReportBinding
import ma.shs.app.ui.common.collectWhenStarted

/** Signalement d'une annonce : feuille par-dessus le détail. Reçoit listingId par la navigation. */
@AndroidEntryPoint
class ReportDialogFragment : BottomSheetDialogFragment() {
    private var _binding: DialogReportBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ReportViewModel by viewModels()

    private val reasonByViewId = mapOf(
        R.id.reason_duplicate to ReportReason.DUPLICATE,
        R.id.reason_suspicious_price to ReportReason.SUSPICIOUS_PRICE,
        R.id.reason_fake_photos to ReportReason.FAKE_PHOTOS,
        R.id.reason_payment_outside to ReportReason.PAYMENT_OUTSIDE_PLATFORM,
        R.id.reason_other to ReportReason.OTHER
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        DialogReportBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onStart() {
        super.onStart()
        // Le clavier ne doit pas cacher le champ « Détails » : la feuille se redimensionne et défile.
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.btnClose.setOnClickListener { dismiss() }
        binding.rgReasons.setOnCheckedChangeListener { _, id -> reasonByViewId[id]?.let { viewModel.select(it) } }
        binding.etDetails.doAfterTextChanged { viewModel.setDetails(it?.toString().orEmpty()) }
        binding.btnSubmit.setOnClickListener { viewModel.submit() }

        collectWhenStarted(viewModel.reason) { reason ->
            // L'envoi reste grisé tant qu'aucun motif n'est choisi
            binding.btnSubmit.isEnabled = reason != null && viewModel.result.value !is UiState.Loading
        }
        collectWhenStarted(viewModel.result) { render(it) }
    }

    private fun render(state: UiState<ReportReason>?) {
        binding.btnSubmit.isEnabled = viewModel.reason.value != null && state !is UiState.Loading
        binding.tvError.isVisible = state is UiState.Error
        when (state) {
            is UiState.Content -> {
                // La confirmation prend la place du formulaire : Retour ramène à l'annonce, pas au formulaire.
                findNavController().navigate(R.id.action_report_to_done, bundleOf(ARG_REASON to state.data.name))
            }
            is UiState.Error -> binding.tvError.text = when (state.error.code) {
                // « Déjà signalé » : message clair ; 403 = sa propre annonce (le serveur le refuse)
                ApiErrorCode.ALREADY_REPORTED -> getString(R.string.error_already_reported)
                ApiErrorCode.FORBIDDEN -> getString(R.string.report_error_own_listing)
                else -> state.error.toText(requireContext())
            }
            else -> Unit
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_REASON = "reason"
    }
}
