package ma.shs.app.ui.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.core.content.ContextCompat
import ma.shs.app.R

/**
 * Pastille de prix posée sur la carte (maquette : « 1800 MAD »). Dessinée avec les couleurs, tailles et
 * arrondis des ressources de l'app, donc cohérente en mode sombre.
 */
internal object PriceMarker {

    enum class Style { DEFAULT, SELECTED, CAMPUS }

    fun create(context: Context, label: String, style: Style): BitmapDrawable {
        val res = context.resources
        val (background, text) = colors(style)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, text)
            textSize = res.getDimension(R.dimen.text_label)
            typeface = Typeface.DEFAULT_BOLD
        }
        val padH = res.getDimension(R.dimen.space_12)
        val padV = res.getDimension(R.dimen.space_8)
        val metrics = textPaint.fontMetrics
        val width = (textPaint.measureText(label) + 2 * padH).toInt()
        val height = (metrics.descent - metrics.ascent + 2 * padV).toInt()

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val stroke = res.getDimension(R.dimen.stroke_card)
        val radius = height / 2f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, background) }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.shs_outline)
            this.style = Paint.Style.STROKE
            strokeWidth = stroke
        }
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, fill)
        canvas.drawRoundRect(
            RectF(stroke / 2, stroke / 2, width - stroke / 2, height - stroke / 2), radius, radius, border
        )
        canvas.drawText(label, padH, padV - metrics.ascent, textPaint)
        return BitmapDrawable(res, bitmap)
    }

    private fun colors(style: Style): Pair<Int, Int> = when (style) {
        Style.DEFAULT -> R.color.shs_surface to R.color.shs_teal
        Style.SELECTED -> R.color.shs_teal to R.color.shs_on_primary
        Style.CAMPUS -> R.color.shs_badge_warn_bg to R.color.shs_badge_warn_text
    }
}
