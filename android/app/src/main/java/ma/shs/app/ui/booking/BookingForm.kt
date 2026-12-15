package ma.shs.app.ui.booking

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** État du formulaire de demande. Les dates sont des jours calendaires (UTC, comme le serveur). */
data class BookingForm(
    val month: YearMonth,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val message: String = "",
    val conflict: Boolean = false,
    val sending: Boolean = false
) {
    val hasDates: Boolean get() = start != null && end != null

    /** Bouton « Envoyer » actif : dates choisies, pas de conflit, pas d'envoi en cours. */
    val canSend: Boolean get() = hasDates && !conflict && !sending

    /** Clic sur un jour : 1er = arrivée, 2e (après l'arrivée) = départ, sinon on recommence. */
    fun tap(day: LocalDate): BookingForm {
        val s = start
        return when {
            s == null || end != null -> copy(start = day, end = null, conflict = false)
            day.isAfter(s) -> copy(end = day, conflict = false)
            else -> copy(start = day, end = null, conflict = false)
        }
    }

    companion object {
        /** Un jour passé n'est pas sélectionnable (le serveur le refuse en 400). */
        fun isSelectable(day: LocalDate, today: LocalDate): Boolean = !day.isBefore(today)
    }
}

data class BookingSummary(
    val days: Long,
    val months: Int,
    val rent: Double,
    val serviceFee: Double,
    val total: Double
)

/** Même formule que BookingService.estimateTotal côté backend : loyer × jours / 30, 2 décimales. */
object BookingPricing {
    private const val DAYS_PER_MONTH = 30L

    /** Durée affichée en mois (arrondie, au moins 1). */
    fun months(start: LocalDate, end: LocalDate): Int =
        ((ChronoUnit.DAYS.between(start, end) + DAYS_PER_MONTH / 2) / DAYS_PER_MONTH).toInt().coerceAtLeast(1)

    fun summary(monthlyPrice: Double, start: LocalDate, end: LocalDate): BookingSummary {
        val days = ChronoUnit.DAYS.between(start, end)
        val rent = BigDecimal.valueOf(monthlyPrice)
            .multiply(BigDecimal.valueOf(days))
            .divide(BigDecimal.valueOf(DAYS_PER_MONTH), 2, RoundingMode.HALF_UP)
            .toDouble()
        return BookingSummary(days, months(start, end), rent, serviceFee = 0.0, total = rent)
    }
}