package ma.shs.app.ui.booking

import androidx.annotation.StringRes
import ma.shs.app.R
import ma.shs.app.data.booking.BookingStatus

/** Sous-titre d'une étape : rien, date d'envoi, dates du séjour, ou une chaîne existante. */
sealed interface StepText {
    object None : StepText
    object SentDate : StepText
    object StayDates : StepText
    data class Res(@StringRes val id: Int) : StepText
}

data class TimelineStep(val reached: Boolean, val text: StepText)

/** Les 4 étapes de « Votre demande, étape par étape » pour un statut donné. */
data class BookingTimeline(
    val sent: TimelineStep,
    val owner: TimelineStep,
    val stay: TimelineStep,
    val done: TimelineStep
) {
    companion object {
        private val sentStep = TimelineStep(true, StepText.SentDate)

        fun of(status: BookingStatus): BookingTimeline = when (status) {
            BookingStatus.REQUESTED -> BookingTimeline(
                sentStep,
                TimelineStep(false, StepText.Res(R.string.booking_step_owner_pending)),
                TimelineStep(false, StepText.Res(R.string.booking_step_stay_pending)),
                TimelineStep(false, StepText.Res(R.string.booking_step_done_pending))
            )
            BookingStatus.ACCEPTED -> BookingTimeline(
                sentStep,
                TimelineStep(true, StepText.Res(R.string.booking_status_accepted)),
                TimelineStep(true, StepText.StayDates),
                TimelineStep(false, StepText.Res(R.string.booking_step_done_pending))
            )
            BookingStatus.COMPLETED -> BookingTimeline(
                sentStep,
                TimelineStep(true, StepText.Res(R.string.booking_status_accepted)),
                TimelineStep(true, StepText.StayDates),
                TimelineStep(true, StepText.Res(R.string.booking_status_completed))
            )
            BookingStatus.REFUSED -> BookingTimeline(
                sentStep,
                TimelineStep(true, StepText.Res(R.string.booking_status_refused)),
                TimelineStep(false, StepText.None),
                TimelineStep(false, StepText.None)
            )
            BookingStatus.CANCELLED -> BookingTimeline(
                sentStep,
                TimelineStep(true, StepText.Res(R.string.booking_status_cancelled)),
                TimelineStep(false, StepText.None),
                TimelineStep(false, StepText.None)
            )
        }
    }
}