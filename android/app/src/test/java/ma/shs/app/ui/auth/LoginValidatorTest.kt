package ma.shs.app.ui.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginValidatorTest {

    @Test
    fun `identifiants corrects : aucune erreur`() {
        assertFalse(LoginValidator.validate("salma@exemple.ma", "motdepasse").hasAny)
    }

    @Test
    fun `espaces autour de l'e-mail ignorés`() {
        assertFalse(LoginValidator.validate("  salma@exemple.ma ", "x").email)
    }

    @Test
    fun `e-mail invalide`() {
        assertTrue(LoginValidator.validate("salma", "x").email)
        assertTrue(LoginValidator.validate("salma@", "x").email)
        assertTrue(LoginValidator.validate("", "x").email)
    }

    @Test
    fun `mot de passe vide`() {
        val errors = LoginValidator.validate("salma@exemple.ma", "")
        assertTrue(errors.password)
        assertFalse(errors.email)
    }
}
