package ma.shs.app.ui.booking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class BookingFormTest {
    private fun day(n: Int) = LocalDate.of(2099, 1, n)
    private fun empty() = BookingForm(month = YearMonth.of(2099, 1))

    @Test fun premierClic_fixeLArrivee() {
        val f = empty().tap(day(10))
        assertEquals(day(10), f.start)
        assertNull(f.end)
    }

    @Test fun deuxiemeClicApres_fixeLeDepart() {
        val f = empty().tap(day(10)).tap(day(20))
        assertEquals(day(10), f.start)
        assertEquals(day(20), f.end)
        assertTrue(f.canSend)
    }

    @Test fun deuxiemeClicAvant_remplaceLArrivee() {
        val f = empty().tap(day(10)).tap(day(5))
        assertEquals(day(5), f.start)
        assertNull(f.end)
    }

    @Test fun troisiemeClic_recommence() {
        val f = empty().tap(day(10)).tap(day(20)).tap(day(25))
        assertEquals(day(25), f.start)
        assertNull(f.end)
    }

    @Test fun changerLesDates_effaceLeConflit() {
        val f = empty().tap(day(10)).tap(day(20)).copy(conflict = true)
        assertFalse(f.canSend)
        assertFalse(f.tap(day(22)).conflict)
    }

    @Test fun envoiBloque_sansDatesOuPendantEnvoi() {
        assertFalse(empty().canSend)
        assertFalse(empty().tap(day(10)).tap(day(20)).copy(sending = true).canSend)
    }

    @Test fun jourPasse_nEstPasSelectionnable() {
        assertFalse(BookingForm.isSelectable(day(9), today = day(10)))
        assertTrue(BookingForm.isSelectable(day(10), today = day(10)))
    }

    @Test fun total_30Jours_egalLeLoyerMensuel() {
        val s = BookingPricing.summary(3000.0, day(1), day(31))
        assertEquals(30, s.days)
        assertEquals(3000.0, s.total, 0.001)
        assertEquals(0.0, s.serviceFee, 0.001)
        assertEquals(1, s.months)
    }

    @Test fun total_arrondiADeuxDecimales() {
        assertEquals(333.33, BookingPricing.summary(1000.0, day(1), day(11)).total, 0.001)
    }
}