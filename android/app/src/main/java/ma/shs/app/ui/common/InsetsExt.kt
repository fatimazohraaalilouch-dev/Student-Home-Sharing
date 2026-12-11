package ma.shs.app.ui.common

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * Ajoute la hauteur de la barre d'état au padding du haut. Les écrans de l'espace locataire ne gèrent pas
 * le bas : la barre de navigation de MainActivity s'en charge.
 */
fun View.applyStatusBarInset() {
    val top = paddingTop
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        v.updatePadding(top = top + insets.getInsets(WindowInsetsCompat.Type.statusBars()).top)
        insets
    }
    ViewCompat.requestApplyInsets(this)
}
