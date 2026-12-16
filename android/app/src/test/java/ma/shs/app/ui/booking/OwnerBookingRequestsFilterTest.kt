package ma.shs.app.ui.booking

import ma.shs.app.data.booking.BookingDto
import ma.shs.app.data.booking.BookingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerBookingRequestsFilterTest {

    private fun booking(id: String, status: BookingStatus) = BookingDto(
        id = id,
        reference = "SH-2026-$id",
        listing = null,
        startDate = "2026-12-20",
        endDate = "2026-12-30",
        message = null,
        status = status,
        monthlyPrice = 3000.0,
        serviceFee = 0.0,
        totalEstimated = 1000.0,
        canReview = false,
        createdAt = null
    )

    private val bookings = listOf(
        booking("requested", BookingStatus.REQUESTED),
        booking("accepted", BookingStatus.ACCEPTED),
        booking("refused", BookingStatus.REFUSED),
        booking("cancelled", BookingStatus.CANCELLED),
        booking("completed", BookingStatus.COMPLETED),
        booking("completed-2", BookingStatus.COMPLETED)
    )

    @Test
    fun `chaque filtre retourne les statuts attendus et les compteurs exacts`() {
        assertEquals(1, OwnerBookingRequestsFilter.count(bookings, OwnerBookingCategory.PENDING))
        assertEquals(1, OwnerBookingRequestsFilter.count(bookings, OwnerBookingCategory.ACCEPTED))
        assertEquals(1, OwnerBookingRequestsFilter.count(bookings, OwnerBookingCategory.REFUSED))
        assertEquals(3, OwnerBookingRequestsFilter.count(bookings, OwnerBookingCategory.HISTORY))

        assertEquals(
            listOf(BookingStatus.CANCELLED, BookingStatus.COMPLETED, BookingStatus.COMPLETED),
            OwnerBookingRequestsFilter.apply(bookings, OwnerBookingCategory.HISTORY).map { it.status }
        )
    }

    @Test
    fun `les filtres sont exclusifs et couvrent la liste complète`() {
        val filtered = OwnerBookingCategory.ORDER.flatMap { category ->
            OwnerBookingRequestsFilter.apply(bookings, category)
        }

        assertEquals(bookings.map { it.id }.toSet(), filtered.map { it.id }.toSet())
        assertEquals(bookings.size, filtered.size)
        assertTrue(filtered.map { it.id }.toSet().size == filtered.size)
    }
}