package ma.shs.app.ui.booking

import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingStatus

enum class OwnerBookingCategory {
    PENDING,
    ACCEPTED,
    REFUSED,
    HISTORY;

    companion object {
        val ORDER = listOf(PENDING, ACCEPTED, REFUSED, HISTORY)
    }
}

object OwnerBookingRequestsFilter {
    fun apply(items: List<BookingDto>, filter: OwnerBookingCategory): List<BookingDto> =
        items.filter { booking ->
            when (filter) {
                OwnerBookingCategory.PENDING -> booking.status == BookingStatus.REQUESTED
                OwnerBookingCategory.ACCEPTED -> booking.status == BookingStatus.ACCEPTED
                OwnerBookingCategory.REFUSED -> booking.status == BookingStatus.REFUSED
                OwnerBookingCategory.HISTORY ->
                    booking.status == BookingStatus.CANCELLED || booking.status == BookingStatus.COMPLETED
            }
        }

    fun count(items: List<BookingDto>, filter: OwnerBookingCategory): Int = apply(items, filter).size
}