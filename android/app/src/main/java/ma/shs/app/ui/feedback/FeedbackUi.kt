package ma.shs.app.ui.feedback

import android.view.ViewGroup
import android.widget.ImageView
import androidx.annotation.StringRes
import ma.shs.app.R
import ma.shs.app.data.feedback.ReportReason

/** Libellé de chaque motif (les 5 valeurs de ReportReason). */
@StringRes
fun ReportReason.labelRes(): Int = when (this) {
    ReportReason.DUPLICATE -> R.string.report_reason_duplicate
    ReportReason.SUSPICIOUS_PRICE -> R.string.report_reason_suspicious_price
    ReportReason.FAKE_PHOTOS -> R.string.report_reason_fake_photos
    ReportReason.PAYMENT_OUTSIDE_PLATFORM -> R.string.report_reason_payment_outside
    ReportReason.OTHER -> R.string.report_reason_other
}

/** Mot qui accompagne la note : « 4 / 5 · Très bien ». */
@StringRes
fun ratingWordRes(rating: Int): Int = when (rating) {
    1 -> R.string.review_rating_1
    2 -> R.string.review_rating_2
    3 -> R.string.review_rating_3
    4 -> R.string.review_rating_4
    else -> R.string.review_rating_5
}

/** Remplit une rangée d'ImageView : les [rating] premières étoiles pleines, les autres vides. */
fun ViewGroup.showStars(rating: Int) {
    for (i in 0 until childCount) {
        (getChildAt(i) as? ImageView)?.setImageResource(
            if (i < rating) R.drawable.ic_star else R.drawable.ic_star_outline
        )
    }
}
