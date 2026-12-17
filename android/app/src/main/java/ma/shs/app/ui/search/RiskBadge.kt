package ma.shs.app.ui.search

import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import ma.shs.app.R

/**
 * Pastille de niveau de risque (couleurs de badge vert, ambre, rouge). Sans indice de risque calculé,
 * on masque la pastille plutôt que d'en inventer une.
 */
fun Chip.bindRisk(risk: RiskLevel?) {
    isVisible = risk != null
    val (background, text, label) = when (risk) {
        RiskLevel.LOW -> Triple(R.color.shs_badge_ok_bg, R.color.shs_badge_ok_text, R.string.search_risk_low)
        RiskLevel.MEDIUM -> Triple(R.color.shs_badge_warn_bg, R.color.shs_badge_warn_text, R.string.search_risk_medium)
        RiskLevel.HIGH -> Triple(R.color.shs_badge_danger_bg, R.color.shs_badge_danger_text, R.string.search_risk_high)
        null -> return
    }
    setText(label)
    setChipBackgroundColorResource(background)
    setTextColor(ContextCompat.getColor(context, text))
}
