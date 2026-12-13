package ma.shs.app.ui.owner.listings

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import ma.shs.app.R
import ma.shs.app.ui.search.RiskLevel

/** Couleurs des badges du design system (shs_badge_*). */
internal enum class Badge(@ColorRes val bg: Int, @ColorRes val text: Int) {
    OK(R.color.shs_badge_ok_bg, R.color.shs_badge_ok_text),
    WARN(R.color.shs_badge_warn_bg, R.color.shs_badge_warn_text),
    DANGER(R.color.shs_badge_danger_bg, R.color.shs_badge_danger_text),
    NEUTRAL(R.color.shs_badge_neutral_bg, R.color.shs_badge_neutral_text)
}

internal fun Chip.show(@StringRes label: Int, badge: Badge) {
    isVisible = true
    setText(label)
    setChipBackgroundColorResource(badge.bg)
    setTextColor(ContextCompat.getColor(context, badge.text))
}

internal fun Chip.bindStatus(status: OwnerListingStatus) = when (status) {
    OwnerListingStatus.PUBLISHED -> show(R.string.owner_status_published, Badge.OK)
    OwnerListingStatus.DRAFT -> show(R.string.owner_status_draft, Badge.NEUTRAL)
    OwnerListingStatus.UNDER_REVIEW -> show(R.string.owner_status_review, Badge.WARN)
    OwnerListingStatus.ON_HOLD -> show(R.string.owner_status_hold, Badge.WARN)
    OwnerListingStatus.SUSPENDED -> show(R.string.owner_status_suspended, Badge.DANGER)
}

internal fun Chip.bindProof(proof: ProofState?) {
    chipIcon = null
    when (proof) {
        ProofState.VERIFIED -> { show(R.string.owner_proof_verified, Badge.OK); setChipIconResource(R.drawable.ic_verified) }
        ProofState.TO_COMPLETE -> show(R.string.owner_proof_to_complete, Badge.WARN)
        ProofState.INCONSISTENT -> show(R.string.owner_proof_inconsistent, Badge.DANGER)
        ProofState.PENDING -> show(R.string.owner_proof_pending, Badge.NEUTRAL)
        null -> isVisible = false
    }
}

internal fun Chip.bindRisk(risk: RiskLevel?) = when (risk) {
    RiskLevel.LOW -> show(R.string.search_risk_low, Badge.OK)
    RiskLevel.MEDIUM -> show(R.string.search_risk_medium, Badge.WARN)
    RiskLevel.HIGH -> show(R.string.search_risk_high, Badge.DANGER)
    null -> isVisible = false
}
