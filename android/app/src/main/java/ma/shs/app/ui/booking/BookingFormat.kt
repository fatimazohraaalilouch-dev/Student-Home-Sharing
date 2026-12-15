package ma.shs.app.ui.booking

import ma.shs.app.databinding.ItemBookingBinding

import coil.load
import ma.shs.app.R
import ma.shs.app.data.booking.BookingListingDto
import ma.shs.app.databinding.IncludeBookingListingBinding
import java.text.NumberFormat
import java.util.Locale

object BookingFormat {
    /** 3000.0 → « 3 000 » ; 333.33 → « 333,33 » selon la langue. */
    fun amount(value: Double, locale: Locale): String =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }.format(value)
}

/** Remplit la carte « logement » (include_booking_listing) : photo, titre, ville, prix / mois. */
fun IncludeBookingListingBinding.showListing(listing: BookingListingDto, locale: Locale) {
    tvListingTitle.text = listing.title.orEmpty()
    tvListingPlace.text = listing.city.orEmpty()
    tvListingPrice.text = listing.priceMonthly
        ?.let { root.context.getString(R.string.booking_per_month, BookingFormat.amount(it, locale)) }
        .orEmpty()
    listing.coverUrl?.let { ivCover.load(it) }
}

/** Même chose pour la carte d'une réservation (item_booking). */
fun ItemBookingBinding.showListing(listing: BookingListingDto?, locale: Locale) {
    tvListingTitle.text = listing?.title.orEmpty()
    tvListingPlace.text = listing?.city.orEmpty()
    tvListingPrice.text = listing?.priceMonthly
        ?.let { root.context.getString(R.string.booking_per_month, BookingFormat.amount(it, locale)) }
        .orEmpty()
    listing?.coverUrl?.let { ivCover.load(it) }
}