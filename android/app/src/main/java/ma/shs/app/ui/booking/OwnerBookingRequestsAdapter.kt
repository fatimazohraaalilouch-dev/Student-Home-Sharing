package ma.shs.app.ui.booking

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import ma.shs.app.R
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingStatus
import ma.shs.app.databinding.ItemOwnerBookingRequestBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class OwnerBookingRequestsAdapter(
    private val onAccept: (BookingDto) -> Unit,
    private val onRefuse: (BookingDto) -> Unit,
    private val onRefresh: () -> Unit
) : ListAdapter<BookingDto, OwnerBookingRequestsAdapter.Holder>(Diff) {

    private var actionInProgressId: String? = null
    private var conflict: OwnerBookingConflict? = null

    class Holder(val binding: ItemOwnerBookingRequestBinding) : RecyclerView.ViewHolder(binding.root)

    private object Diff : DiffUtil.ItemCallback<BookingDto>() {
        override fun areItemsTheSame(old: BookingDto, new: BookingDto) = old.id == new.id
        override fun areContentsTheSame(old: BookingDto, new: BookingDto) = old == new
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemOwnerBookingRequestBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val binding = holder.binding
        val booking = getItem(position)
        val context = binding.root.context
        val locale = context.resources.configuration.locales[0]
        val listing = booking.listing

        binding.tvListingTitle.text = listing?.title.orEmpty()
        binding.tvListingPlace.text = listing?.city.orEmpty()
        binding.ivCover.load(listing?.coverUrl)
        binding.tvListingPrice.text = (booking.monthlyPrice ?: listing?.priceMonthly)
            ?.let { context.getString(R.string.owner_requests_price_per_month, BookingFormat.amount(it, locale)) }
            .orEmpty()

        binding.chipStatus.setText(BookingStatusUi.label(booking.status))
        binding.chipStatus.setChipBackgroundColorResource(BookingStatusUi.background(booking.status))
        binding.chipStatus.setTextColor(ContextCompat.getColor(context, BookingStatusUi.text(booking.status)))

        val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        binding.tvDates.text = context.getString(
            R.string.booking_dates_range,
            LocalDate.parse(booking.startDate).format(dateFormat),
            LocalDate.parse(booking.endDate).format(dateFormat)
        )

        binding.tvMessage.isVisible = !booking.message.isNullOrBlank()
        binding.tvMessage.text = booking.message.orEmpty()

        val requested = booking.status == BookingStatus.REQUESTED
        val busy = actionInProgressId == booking.id
        val bookingConflict = conflict?.takeIf { it.requested.id == booking.id }
        binding.btnAccept.isVisible = requested
        binding.btnRefuse.isVisible = requested
        binding.cardConflict.isVisible = bookingConflict != null
        binding.tvConflict.text = bookingConflict?.let { conflictMessage(context, it, locale) }.orEmpty()
        binding.btnConflictRefresh.setOnClickListener { onRefresh() }
        binding.btnAccept.isEnabled = !busy && bookingConflict == null
        binding.btnRefuse.isEnabled = !busy
        binding.btnAccept.setOnClickListener { onAccept(booking) }
        binding.btnRefuse.setOnClickListener { onRefuse(booking) }
    }

    private fun conflictMessage(
        context: android.content.Context,
        conflict: OwnerBookingConflict,
        locale: java.util.Locale
    ): String = conflict.conflictingAccepted?.let { otherStay ->
        val title = otherStay.listing?.title?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.owner_requests_conflict_listing_fallback)
        context.getString(
            R.string.owner_requests_conflict_identified,
            title,
            formatDate(otherStay.startDate, locale),
            formatDate(otherStay.endDate, locale)
        )
    } ?: context.getString(R.string.owner_requests_conflict_generic)

    private fun formatDate(value: String, locale: java.util.Locale): String = runCatching {
        LocalDate.parse(value).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }.getOrDefault(value)

    fun setActionInProgress(id: String?) {
        val previousId = actionInProgressId
        if (previousId == id) return
        actionInProgressId = id
        notifyBookingsChanged(previousId, id)
    }

    fun setConflict(conflict: OwnerBookingConflict?) {
        val previousId = this.conflict?.requested?.id
        if (this.conflict == conflict) return
        this.conflict = conflict
        notifyBookingsChanged(previousId, conflict?.requested?.id)
    }

    private fun notifyBookingsChanged(vararg ids: String?) {
        ids.filterNotNull().distinct().forEach { changedId ->
            val position = currentList.indexOfFirst { it.id == changedId }
            if (position >= 0) notifyItemChanged(position)
        }
    }
}