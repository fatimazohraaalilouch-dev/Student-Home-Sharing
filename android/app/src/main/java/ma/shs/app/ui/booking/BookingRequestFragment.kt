package ma.shs.app.ui.booking

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import coil.load
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import ma.shs.app.R
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.UiState
import ma.shs.app.common.toText
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingListingDto
import ma.shs.app.databinding.FragmentBookingRequestBinding
import ma.shs.app.ui.common.collectWhenStarted
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Réservation · Demande (et son état « Conflit de dates »). Reçoit listingId par la navigation. */
@AndroidEntryPoint
class BookingRequestFragment : Fragment() {
    private var _binding: FragmentBookingRequestBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BookingRequestViewModel by viewModels()
    private val calendarAdapter = CalendarAdapter { viewModel.onDayTapped(it) }
    private var calendarKey: Any? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentBookingRequestBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.rvCalendar.adapter = calendarAdapter
        binding.btnPrevMonth.setOnClickListener { viewModel.previousMonth() }
        binding.btnNextMonth.setOnClickListener { viewModel.nextMonth() }
        binding.btnChooseDates.setOnClickListener { viewModel.resetDates() }
        binding.btnSend.setOnClickListener { viewModel.send() }
        binding.etMessage.doAfterTextChanged { viewModel.onMessageChanged(it?.toString().orEmpty()) }

        collectWhenStarted(combine(viewModel.listing, viewModel.form) { l, f -> l to f }) { (listing, form) ->
            render(listing, form)
        }
        collectWhenStarted(viewModel.sendState) { onSendState(it) }
        viewModel.loadListing()
    }

    private fun render(listing: UiState<BookingListingDto>, form: BookingForm) {
        val locale = resources.configuration.locales[0]
        (listing as? UiState.Content)?.data?.let { binding.includeListing.showListing(it, locale) }
        if (listing is UiState.Error) {
            binding.tvError.text = listing.error.toText(requireContext())
            binding.tvError.isVisible = true
        }
        renderCalendar(form, locale)

        val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        binding.etStartDate.setText(form.start?.format(dateFormat).orEmpty())
        binding.etEndDate.setText(form.end?.format(dateFormat).orEmpty())
        binding.llConflict.isVisible = form.conflict
        binding.btnSend.isEnabled = form.canSend

        renderSummary((listing as? UiState.Content)?.data?.priceMonthly, form, locale)
    }

    private fun bindListing(listing: BookingListingDto, locale: Locale) {
        val card = binding.includeListing
        card.tvListingTitle.text = listing.title.orEmpty()
        card.tvListingPlace.text = listing.city.orEmpty()
        card.tvListingPrice.text = listing.priceMonthly
            ?.let { getString(R.string.booking_per_month, amount(it, locale)) }
            .orEmpty()
        listing.coverUrl?.let { card.ivCover.load(it) }
    }

    private fun renderCalendar(form: BookingForm, locale: Locale) {
        val key = Triple(form.month, form.start, form.end)
        if (key == calendarKey) return
        calendarKey = key
        binding.tvMonth.text = form.month
            .format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
            .replaceFirstChar { it.titlecase(locale) }
        calendarAdapter.submit(BookingCalendar.cells(form.month, form.start, form.end, today()))
    }

    private fun renderSummary(monthlyPrice: Double?, form: BookingForm, locale: Locale) {
        val start = form.start
        val end = form.end
        if (monthlyPrice == null || start == null || end == null) {
            binding.tvRentLabel.text = ""
            binding.tvRent.text = ""
            binding.tvServiceFee.text = ""
            binding.tvTotal.text = ""
            return
        }
        val summary = BookingPricing.summary(monthlyPrice, start, end)
        val months = resources.getQuantityString(R.plurals.booking_duration_months, summary.months, summary.months)
        binding.tvRentLabel.text = getString(R.string.booking_summary_rent, months)
        binding.tvRent.text = getString(R.string.booking_amount_mad, amount(summary.rent, locale))
        binding.tvServiceFee.text = getString(R.string.booking_amount_mad, amount(summary.serviceFee, locale))
        binding.tvTotal.text = getString(R.string.booking_amount_mad, amount(summary.total, locale))
    }

    private fun onSendState(state: UiState<BookingDto>?) {
        when (state) {
            UiState.Loading -> binding.tvError.isVisible = false
            is UiState.Content -> {
                viewModel.sendConsumed()
                findNavController().navigate(BookingRequestFragmentDirections.actionRequestToSent(state.data.id))
            }
            is UiState.Error -> {
                // Le conflit a sa propre carte (ll_conflict) : pas de texte d'erreur en plus.
                val conflict = state.error.code == ApiErrorCode.BOOKING_DATES_CONFLICT
                binding.tvError.isVisible = !conflict
                if (!conflict) binding.tvError.text = state.error.toText(requireContext())
                viewModel.sendConsumed()
            }
            else -> Unit
        }
    }

    private fun amount(value: Double, locale: Locale): String =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }.format(value)

    private fun today(): LocalDate = LocalDate.now(ZoneOffset.UTC)

    override fun onDestroyView() {
        calendarKey = null
        _binding = null
        super.onDestroyView()
    }
}