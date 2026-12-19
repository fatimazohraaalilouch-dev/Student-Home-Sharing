package ma.shs.app.ui.booking

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingStatus
import ma.shs.app.databinding.FragmentBookingDetailBinding
import ma.shs.app.databinding.ItemBookingStepBinding
import ma.shs.app.ui.common.collectWhenStarted
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Réservation · Détail et suivi. Reçoit bookingId par la navigation. */
@AndroidEntryPoint
class BookingDetailFragment : Fragment() {
    private var _binding: FragmentBookingDetailBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BookingDetailViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentBookingDetailBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // « Contacter » : sera branché avec la messagerie (S2-C5) ; le nom du propriétaire n'est pas dans l'API.
        binding.btnContact.isVisible = false

        val handle = findNavController().currentBackStackEntry?.savedStateHandle
        handle?.getLiveData<Boolean>(MyBookingsFragment.KEY_CANCELLED)?.observe(viewLifecycleOwner) { cancelled ->
            if (cancelled == true) {
                handle.remove<Boolean>(MyBookingsFragment.KEY_CANCELLED)
                viewModel.refresh()
            }
        }

        collectWhenStarted(viewModel.booking) { render(it) }
        viewModel.refresh()
    }

    private fun render(state: UiState<BookingDto>) {
        when (state) {
            is UiState.Content -> {
                binding.tvError.isVisible = false
                bind(state.data)
            }
            is UiState.Error -> {
                binding.tvError.text = state.error.toText(requireContext())
                binding.tvError.isVisible = true
            }
            UiState.Loading, UiState.Empty -> Unit
        }
    }

    private fun bind(booking: BookingDto) {
        val context = requireContext()
        val locale = resources.configuration.locales[0]
        val status = booking.status
        val start = LocalDate.parse(booking.startDate)
        val end = LocalDate.parse(booking.endDate)
        val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)

        binding.tvReference.text = getString(R.string.booking_detail_reference, booking.reference)
        booking.listing?.let { binding.includeListing.showListing(it, locale) }

        val statusLabel = getString(BookingStatusUi.label(status))
        binding.tvStatus.text = if (status == BookingStatus.REQUESTED) {
            getString(R.string.booking_detail_status, statusLabel, getString(R.string.booking_reply_pending))
        } else {
            statusLabel
        }
        binding.tvStatus.setTextColor(ContextCompat.getColor(context, BookingStatusUi.text(status)))
        binding.tvDates.text = getString(R.string.booking_dates_range, start.format(dateFormat), end.format(dateFormat))

        val months = BookingPricing.months(start, end)
        val duration = resources.getQuantityString(R.plurals.booking_duration_months, months, months)
        binding.tvSummary.text = booking.totalEstimated
            ?.let { getString(R.string.booking_detail_summary, duration, getString(R.string.booking_amount_mad, BookingFormat.amount(it, locale))) }
            ?: duration

        val timeline = BookingTimeline.of(status)
        bindStep(binding.stepSent, R.string.booking_step_sent, timeline.sent, booking, locale)
        bindStep(binding.stepOwner, R.string.booking_step_owner, timeline.owner, booking, locale)
        bindStep(binding.stepStay, R.string.booking_step_stay, timeline.stay, booking, locale)
        bindStep(binding.stepDone, R.string.booking_step_done, timeline.done, booking, locale)

        val canReview = booking.canReview == true
        binding.btnReview.isEnabled = canReview
        binding.btnReview.setOnClickListener {
            findNavController().navigate(BookingDetailFragmentDirections.actionDetailToReview(booking.id))
        }
        binding.tvReviewHint.isVisible = !canReview

        binding.btnCancel.isVisible = status == BookingStatus.REQUESTED
        binding.btnCancel.setOnClickListener {
            findNavController().navigate(BookingDetailFragmentDirections.actionDetailToCancel(booking.id))
        }
    }

    private fun bindStep(
        step: ItemBookingStepBinding,
        @StringRes title: Int,
        state: TimelineStep,
        booking: BookingDto,
        locale: Locale
    ) {
        val context = requireContext()
        val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        step.tvStepTitle.setText(title)
        step.tvStepTitle.setTextColor(
            ContextCompat.getColor(context, if (state.reached) R.color.shs_teal_accent else R.color.shs_on_surface_variant)
        )
        step.vStepDot.setBackgroundResource(
            if (state.reached) R.drawable.bg_timeline_dot_active else R.drawable.bg_timeline_dot_inactive
        )
        val text: String? = when (val t = state.text) {
            StepText.None -> null
            StepText.SentDate -> booking.createdAt
                ?.let { runCatching { OffsetDateTime.parse(it).toLocalDate() }.getOrNull() }
                ?.format(dateFormat)
            StepText.StayDates -> getString(
                R.string.booking_dates_range,
                LocalDate.parse(booking.startDate).format(dateFormat),
                LocalDate.parse(booking.endDate).format(dateFormat)
            )
            is StepText.Res -> getString(t.id)
        }
        step.tvStepSubtitle.isVisible = text != null
        step.tvStepSubtitle.text = text.orEmpty()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}