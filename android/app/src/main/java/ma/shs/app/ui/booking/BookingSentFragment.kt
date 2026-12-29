package ma.shs.app.ui.booking

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.core.os.bundleOf
import com.google.android.material.snackbar.Snackbar
import dagger.hilt.android.AndroidEntryPoint
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.databinding.FragmentBookingSentBinding
import ma.shs.app.ui.common.collectWhenStarted
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Réservation · Demande envoyée. Reçoit bookingId par la navigation. */
@AndroidEntryPoint
class BookingSentFragment : Fragment() {
    private var _binding: FragmentBookingSentBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BookingSentViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentBookingSentBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ViewCompat.setAccessibilityHeading(binding.tvBookingSentTitle, true)
        // Le nom du propriétaire n'est pas dans l'API Booking : formule neutre.
        binding.tvBody.text = getString(R.string.booking_sent_body, getString(R.string.booking_owner_fallback))
        binding.btnMyBookings.setOnClickListener { findNavController().navigate(R.id.action_sent_to_my_bookings) }
        binding.btnOpenChat.isEnabled = false
        binding.btnOpenChat.setOnClickListener { viewModel.openConversation() }

        collectWhenStarted(viewModel.booking) { render(it) }
        collectWhenStarted(viewModel.openConversation) { state ->
            when (state) {
                UiState.Loading -> binding.btnOpenChat.isEnabled = false
                is UiState.Content -> {
                    viewModel.openConversationConsumed()
                    findNavController().navigate(
                        R.id.action_global_conversation,
                        bundleOf("conversationId" to state.data.id)
                    )
                }
                is UiState.Error -> {
                    binding.btnOpenChat.isEnabled = true
                    Snackbar.make(binding.root, state.error.toText(requireContext()), Snackbar.LENGTH_LONG).show()
                }
                UiState.Empty -> binding.btnOpenChat.isEnabled = true
                null -> Unit
            }
        }
        viewModel.loadBooking()
    }

    private fun render(state: UiState<BookingDto>) {
        val locale = resources.configuration.locales[0]
        when (state) {
            is UiState.Content -> {
                val booking = state.data
                binding.btnOpenChat.isVisible = booking.listing?.id != null
                binding.btnOpenChat.isEnabled = true
                booking.listing?.let { binding.includeListing.showListing(it, locale) }
                val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
                binding.etDates.setText(
                    getString(
                        R.string.booking_dates_range,
                        LocalDate.parse(booking.startDate).format(format),
                        LocalDate.parse(booking.endDate).format(format)
                    )
                )
            }
            is UiState.Error ->
                Snackbar.make(binding.root, state.error.toText(requireContext()), Snackbar.LENGTH_LONG).show()
            else -> Unit
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}