package ma.shs.app.data.copilot

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CopilotDtoTest {
    private val gson = Gson()

    @Test
    fun advice_deserialisePuisSerialiseLesChampsObligatoiresEtFacultatifs() {
        val json = """{"summary":"Résumé","attentionPoints":["Vérifier le paiement"],"certainty":"MEDIUM","suggestedReply":"Pouvez-vous préciser ?","options":["poursuivre"],"disclaimer":"Réponse générée par IA."}"""

        val advice = gson.fromJson(json, CopilotAdviceDto::class.java)

        assertEquals("Résumé", advice.summary)
        assertEquals("MEDIUM", advice.certainty)
        assertEquals("Pouvez-vous préciser ?", advice.suggestedReply)
        assertEquals(advice, gson.fromJson(gson.toJson(advice), CopilotAdviceDto::class.java))
    }

    @Test
    fun consentement_deserialiseScopeEtDateSansValeurRevoquee() {
        val consent = gson.fromJson(
            """{"scope":"CONVERSATION_ANALYSIS","grantedAt":"2026-01-02T10:15:30Z","revokedAt":null}""",
            CopilotConsentDto::class.java
        )

        assertEquals(CopilotScope.CONVERSATION_ANALYSIS, consent.scope)
        assertEquals("2026-01-02T10:15:30Z", consent.grantedAt)
        assertNull(consent.revokedAt)
        assertEquals(consent, gson.fromJson(gson.toJson(consent), CopilotConsentDto::class.java))
    }
}