package ma.shs.app.ui.booking

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import ma.shs.app.R
import ma.shs.app.data.booking.BookingStatus

/** Texte et couleurs du badge d'un statut (couleurs des styles Widget.Shs.Badge.*). */
object BookingStatusUi {
    @StringRes
    fun label(status: BookingStatus): Int = when (status) {
        BookingStatus.REQUESTED -> R.string.booking_status_requested
        BookingStatus.ACCEPTED -> R.string.booking_status_accepted
        BookingStatus.REFUSED -> R.string.booking_status_refused
        BookingStatus.CANCELLED -> R.string.booking_status_cancelled
        BookingStatus.COMPLETED -> R.string.booking_status_completed
    }

    @ColorRes
    fun background(status: BookingStatus): Int = when (status) {
        BookingStatus.REQUESTED -> R.color.shs_badge_warn_bg
        BookingStatus.ACCEPTED -> R.color.shs_badge_ok_bg
        BookingStatus.REFUSED -> R.color.shs_badge_danger_bg
        BookingStatus.CANCELLED -> R.color.shs_badge_neutral_bg
        BookingStatus.COMPLETED -> R.color.shs_badge_done_bg
    }

    @ColorRes
    fun text(status: BookingStatus): Int = when (status) {
        BookingStatus.REQUESTED -> R.color.shs_badge_warn_text
        BookingStatus.ACCEPTED -> R.color.shs_badge_ok_text
        BookingStatus.REFUSED -> R.color.shs_badge_danger_text
        BookingStatus.CANCELLED -> R.color.shs_badge_neutral_text
        BookingStatus.COMPLETED -> R.color.shs_badge_done_text
    }
}