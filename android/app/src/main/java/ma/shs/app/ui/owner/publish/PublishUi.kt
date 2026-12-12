package ma.shs.app.ui.owner.publish

import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import ma.shs.app.R
import ma.shs.app.common.UiState
import ma.shs.app.databinding.IncludePublishHeaderBinding
import ma.shs.app.ui.common.collectWhenStarted

/** step = 1 à 5 : barre de progression ; step = 0 : Récapitulatif (pas de barre, titre « Récapitulatif »). */
internal fun IncludePublishHeaderBinding.render(step: Int, @StringRes stepName: Int?) {
    listOf(seg1, seg2, seg3, seg4, seg5).forEachIndexed { i, v ->
        v.setBackgroundResource(if (i < step) R.drawable.bg_step_active else R.drawable.bg_step_inactive)
    }
    barGroup.isVisible = step > 0
    if (step > 0 && stepName != null) {
        tvStep.text = root.context.getString(R.string.publish_step_of, step, 5)
        tvStepName.setText(stepName)
    } else {
        tvTitle.setText(R.string.publish_recap_title)
    }
}

internal fun Fragment.snack(@StringRes res: Int) = Snackbar.make(requireView(), res, Snackbar.LENGTH_LONG).show()

/**
 * Branche le bouton « Continuer » d'une étape : actif si [valid], enregistre l'étape (API), puis navigue.
 * TODO : remplacer le message générique par le helper ErrorMessages utilisé ailleurs dans le projet.
 */
internal fun Fragment.wireStep(
    vm: PublishViewModel, step: Int, next: MaterialButton,
    valid: (PublishDraft) -> Boolean, @IdRes action: Int
) {
    var saving = false
    fun refresh() { next.isEnabled = valid(vm.draft.value) && !saving }
    collectWhenStarted(vm.draft) { refresh() }
    collectWhenStarted(vm.op) { state ->
        saving = state is UiState.Loading
        refresh()
        when (state) {
            is UiState.Content -> { vm.opConsumed(); findNavController().navigate(action) }
            is UiState.Error -> { vm.opConsumed(); snack(R.string.publish_error_generic) }
            else -> Unit
        }
    }
    next.setOnClickListener { vm.saveStep(step) }
}