package ma.shs.app.ui.search

import androidx.annotation.StringRes
import ma.shs.app.R
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError

/**
 * Texte affiché pour une erreur de recherche. Le texte vient du code d'erreur, jamais du message du serveur.
 * Une erreur de validation sur la distance ou le tri signifie que le profil n'a pas encore d'établissement
 * (le serveur en a besoin pour calculer les distances).
 */
@StringRes
fun AppError.searchMessage(): Int = when (code) {
    ApiErrorCode.NETWORK -> R.string.search_error_network
    ApiErrorCode.SESSION_EXPIRED -> R.string.search_error_session
    ApiErrorCode.VALIDATION_ERROR ->
        if ("maxDistanceKm" in details || "sort" in details) R.string.search_error_needs_campus
        else R.string.search_error_generic
    else -> R.string.search_error_server
}
