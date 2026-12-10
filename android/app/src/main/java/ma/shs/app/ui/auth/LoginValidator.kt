package ma.shs.app.ui.auth

/** Champs invalides du formulaire de connexion. */
data class LoginErrors(val email: Boolean = false, val password: Boolean = false) {
    val hasAny: Boolean get() = email || password
}

/** Vérifications locales avant l'appel réseau (le serveur reste l'autorité). */
object LoginValidator {
    private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    fun validate(email: String, password: String): LoginErrors =
        LoginErrors(
            email = !EMAIL.matches(email.trim()),
            password = password.isEmpty()
        )
}
