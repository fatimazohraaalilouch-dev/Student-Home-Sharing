package ma.shs.app.ui.booking

import ma.shs.app.R
import ma.shs.app.data.booking.BookingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingTimelineTest {
    @Test fun demandee_seuleLEnvoiEstAtteint() {
        val t = BookingTimeline.of(BookingStatus.REQUESTED)
        assertTrue(t.sent.reached)
        assertFalse(t.owner.reached)
        assertFalse(t.stay.reached)
        assertFalse(t.done.reached)
        assertEquals(StepText.Res(R.string.booking_step_owner_pending), t.owner.text)
    }

    @Test fun acceptee_sejourAtteint_avisPasEncore() {
        val t = BookingTimeline.of(BookingStatus.ACCEPTED)
        assertTrue(t.owner.reached)
        assertTrue(t.stay.reached)
        assertEquals(StepText.StayDates, t.stay.text)
        assertFalse(t.done.reached)
    }

    @Test fun terminee_toutEstAtteint() {
        val t = BookingTimeline.of(BookingStatus.COMPLETED)
        assertTrue(t.done.reached)
        assertEquals(StepText.Res(R.string.booking_status_completed), t.done.text)
    }

    @Test fun refuseeEtAnnulee_sArretentALaReponse() {
        for (status in listOf(BookingStatus.REFUSED, BookingStatus.CANCELLED)) {
            val t = BookingTimeline.of(status)
            assertTrue(t.owner.reached)
            assertFalse(t.stay.reached)
            assertEquals(StepText.None, t.stay.text)
            assertEquals(StepText.None, t.done.text)
        }
        assertEquals(StepText.Res(R.string.booking_status_refused), BookingTimeline.of(BookingStatus.REFUSED).owner.text)
        assertEquals(StepText.Res(R.string.booking_status_cancelled), BookingTimeline.of(BookingStatus.CANCELLED).owner.text)
    }
}