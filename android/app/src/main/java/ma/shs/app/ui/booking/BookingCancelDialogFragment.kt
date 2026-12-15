package ma.shs.app.ui.booking

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.databinding.DialogBookingCancelBinding
import ma.shs.app.ui.common.collectWhenStarted
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Réservation · Confirmer l'annulation. « Oui » et un refus BOOKING_INVALID_STATE demandent à l'écran dessous de se recharger. */
@AndroidEntryPoint
class BookingCancelDialogFragment : DialogFragment() {
    private var _binding: DialogBookingCancelBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BookingCancelViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        DialogBookingCancelBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // Le nom du propriétaire n'est pas dans l'API : formule neutre (« Le propriétaire sera informé… »).
        binding.tvBody.text = getString(R.string.booking_cancel_body, getString(R.string.booking_owner_fallback))
        binding.btnKeep.setOnClickListener { findNavController().popBackStack() }
        binding.btnConfirm.setOnClickListener { viewModel.confirm() }

        collectWhenStarted(viewModel.booking) { state ->
            if (state is UiState.Content) showBooking(state.data)
        }
        collectWhenStarted(viewModel.result) { onResult(it) }
        viewModel.loadBooking()
    }

    private fun showBooking(booking: BookingDto) {
        val locale = resources.configuration.locales[0]
        val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        binding.tvListingTitle.text = booking.listing?.title.orEmpty()
        binding.tvDates.text = getString(
            R.string.booking_dates_range,
            LocalDate.parse(booking.startDate).format(format),
            LocalDate.parse(booking.endDate).format(format)
        )
    }

    private fun onResult(state: UiState<BookingDto>?) {
        binding.btnConfirm.isEnabled = state !is UiState.Loading
        when (state) {
            is UiState.Content -> {
                notifyBelow()
                findNavController().popBackStack()
            }
            is UiState.Error -> {
                val invalidState = state.error.code == ApiErrorCode.BOOKING_INVALID_STATE
                // La réservation a changé de statut entre-temps : l'écran dessous devra se recharger.
                if (invalidState) notifyBelow()
                binding.tvError.text =
                    if (invalidState) getString(R.string.booking_cancel_error_state) else state.error.toText(requireContext())
                binding.tvError.isVisible = true
            }
            else -> binding.tvError.isVisible = false
        }
    }

    private fun notifyBelow() {
        findNavController().previousBackStackEntry?.savedStateHandle?.set(MyBookingsFragment.KEY_CANCELLED, true)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}