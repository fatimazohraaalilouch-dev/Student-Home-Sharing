package ma.shs.app.ui.booking

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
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
        // Le nom du propriétaire n'est pas dans l'API Booking : formule neutre.
        binding.tvBody.text = getString(R.string.booking_sent_body, getString(R.string.booking_owner_fallback))
        binding.btnMyBookings.setOnClickListener { findNavController().navigate(R.id.action_sent_to_my_bookings) }
        // « Ouvrir la conversation » : sera branché avec la messagerie (S2-C5), pas encore de destination.
        binding.btnOpenChat.isVisible = false

        collectWhenStarted(viewModel.booking) { render(it) }
        viewModel.loadBooking()
    }

    private fun render(state: UiState<BookingDto>) {
        val locale = resources.configuration.locales[0]
        when (state) {
            is UiState.Content -> {
                val booking = state.data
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