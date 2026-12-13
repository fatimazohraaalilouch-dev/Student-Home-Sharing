package ma.shs.app.ui.booking

import java.time.LocalDate
import java.time.YearMonth

/** day == null : case de remplissage avant le 1er du mois. enabled = false : jour passé. */
data class CalendarCell(val day: LocalDate?, val enabled: Boolean, val selected: Boolean)

object BookingCalendar {
    /** Cases du mois, lundi en premier (comme les en-têtes L M M J V S D du layout). */
    fun cells(month: YearMonth, start: LocalDate?, end: LocalDate?, today: LocalDate): List<CalendarCell> {
        val padding = List(month.atDay(1).dayOfWeek.value - 1) { CalendarCell(null, false, false) }
        val days = (1..month.lengthOfMonth()).map { n ->
            val day = month.atDay(n)
            CalendarCell(day, BookingForm.isSelectable(day, today), day == start || day == end)
        }
        return padding + days
    }
}