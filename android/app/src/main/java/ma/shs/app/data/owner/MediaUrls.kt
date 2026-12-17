package ma.shs.app.data.owner

import ma.shs.app.BuildConfig

/** Les photos sont renvoyées en chemin relatif (/media/..., décision 37) : on préfixe par l'URL de base de l'API. */
object MediaUrls {
    fun absolute(path: String?): String? = when {
        path.isNullOrBlank() -> null
        path.startsWith("http://") || path.startsWith("https://") -> path
        else -> BuildConfig.API_BASE_URL.trimEnd('/') + "/" + path.trimStart('/')
    }
}
