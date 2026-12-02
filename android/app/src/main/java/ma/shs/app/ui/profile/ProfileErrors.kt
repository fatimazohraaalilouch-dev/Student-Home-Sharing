package ma.shs.app.ui.profile

import android.content.Context
import androidx.annotation.StringRes
import ma.shs.app.R
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError

/** Textes d'erreur des écrans du profil (FR/AR/EN), choisis à partir du code et jamais du message du serveur. */
@StringRes
fun AppError.profileMessageRes(): Int = when (code) {
    ApiErrorCode.NETWORK -> R.string.search_error_network
    ApiErrorCode.SESSION_EXPIRED -> R.string.search_error_session
    ApiErrorCode.VALIDATION_ERROR -> R.string.search_error_validation
    else -> R.string.search_error_generic
}

fun AppError.profileText(context: Context): String = context.getString(profileMessageRes())
