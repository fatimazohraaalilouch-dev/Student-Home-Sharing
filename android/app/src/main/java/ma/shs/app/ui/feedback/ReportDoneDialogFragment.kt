package ma.shs.app.ui.feedback

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.navigation.fragment.findNavController
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.data.feedback.ReportReason
import ma.shs.app.databinding.DialogReportDoneBinding

/** Signalement · Confirmation : rappelle le motif envoyé, puis « Revenir à l'annonce ». */
@AndroidEntryPoint
class ReportDoneDialogFragment : BottomSheetDialogFragment() {
    private var _binding: DialogReportDoneBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        DialogReportDoneBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val reason = runCatching {
            ReportReason.valueOf(requireArguments().getString(ReportDialogFragment.ARG_REASON).orEmpty())
        }.getOrDefault(ReportReason.OTHER)

        binding.tvBody.text = getString(R.string.report_done_body, getString(reason.labelRes()))
        // La consigne « Gardez vos paiements… » ne concerne que le motif paiement ; l'autre phrase vaut pour tous.
        binding.tvTipTitle.isVisible = reason == ReportReason.PAYMENT_OUTSIDE_PLATFORM
        binding.btnBack.setOnClickListener { findNavController().popBackStack() }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
