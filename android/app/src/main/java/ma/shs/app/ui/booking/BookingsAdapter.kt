package ma.shs.app.ui.booking

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import ma.shs.app.R
import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingStatus
import ma.shs.app.databinding.ItemBookingBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Cartes de « Mes réservations ». Demandée : suivi + annulation ; séjour terminé éligible : « Laisser un avis » ; autres statuts : détails seulement. */
class BookingsAdapter(
    private val onOpen: (BookingDto) -> Unit,
    private val onCancel: (BookingDto) -> Unit,
    private val onReview: (BookingDto) -> Unit = {}
) : ListAdapter<BookingDto, BookingsAdapter.Holder>(Diff) {

    class Holder(val binding: ItemBookingBinding) : RecyclerView.ViewHolder(binding.root)

    private object Diff : DiffUtil.ItemCallback<BookingDto>() {
        override fun areItemsTheSame(old: BookingDto, new: BookingDto) = old.id == new.id
        override fun areContentsTheSame(old: BookingDto, new: BookingDto) = old == new
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemBookingBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val b = holder.binding
        val booking = getItem(position)
        val context = b.root.context
        val locale = context.resources.configuration.locales[0]
        val status = booking.status

        b.showListing(booking.listing, locale)

        b.chipStatus.setText(BookingStatusUi.label(status))
        b.chipStatus.setChipBackgroundColorResource(BookingStatusUi.background(status))
        b.chipStatus.setTextColor(ContextCompat.getColor(context, BookingStatusUi.text(status)))

        val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        b.tvDates.text = context.getString(
            R.string.booking_dates_range,
            LocalDate.parse(booking.startDate).format(format),
            LocalDate.parse(booking.endDate).format(format)
        )

        val statusLine = when (status) {
            BookingStatus.REQUESTED -> R.string.booking_card_requested_neutral
            BookingStatus.ACCEPTED -> R.string.booking_card_accepted
            else -> null
        }
        b.tvStatusLine.isVisible = statusLine != null
        statusLine?.let { b.tvStatusLine.setText(it) }

        val requested = status == BookingStatus.REQUESTED
        // Maquette « Historique » : le bouton principal d'un séjour terminé éligible est « Laisser un avis »
        val reviewable = status == BookingStatus.COMPLETED && booking.canReview == true
        b.btnPrimary.setText(
            when {
                reviewable -> R.string.booking_action_review
                requested -> R.string.booking_action_follow
                else -> R.string.booking_action_details
            }
        )
        b.btnPrimary.setOnClickListener { if (reviewable) onReview(booking) else onOpen(booking) }
        b.btnCancel.isVisible = requested
        b.btnCancel.setOnClickListener { onCancel(booking) }
    }
}