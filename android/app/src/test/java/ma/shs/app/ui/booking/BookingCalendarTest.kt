package ma.shs.app.ui.booking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class BookingCalendarTest {
    private val december = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 13)

    @Test fun lundiEnPremier_decembre2026CommenceUnMardi() {
        val cells = BookingCalendar.cells(december, null, null, today)
        assertEquals(1 + 31, cells.size)
        assertNull(cells[0].day)
        assertEquals(LocalDate.of(2026, 12, 1), cells[1].day)
    }

    @Test fun joursPasses_sontDesactives() {
        val cells = BookingCalendar.cells(december, null, null, today).filter { it.day != null }
        assertFalse(cells.first { it.day == LocalDate.of(2026, 12, 12) }.enabled)
        assertTrue(cells.first { it.day == LocalDate.of(2026, 12, 13) }.enabled)
    }

    @Test fun seulsLArriveeEtLeDepart_sontSelectionnes() {
        val start = LocalDate.of(2026, 12, 15)
        val end = LocalDate.of(2026, 12, 20)
        val selected = BookingCalendar.cells(december, start, end, today).filter { it.selected }.map { it.day }
        assertEquals(listOf<LocalDate?>(start, end), selected)
    }
}