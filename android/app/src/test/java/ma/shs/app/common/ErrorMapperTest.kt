package ma.shs.app.common

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import ma.shs.app.R
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class ErrorMapperTest {

    private fun http(status: Int, json: String): HttpException =
        HttpException(Response.error<Any>(status, json.toResponseBody("application/json".toMediaType())))

    private fun localizedContext(languageTag: String): Context {
        val application: Application = RuntimeEnvironment.getApplication()
        val configuration = Configuration(application.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(languageTag))
        }
        return application.createConfigurationContext(configuration)
    }

    private fun rateLimitError(seconds: Long?) = AppError(
        code = ApiErrorCode.COPILOT_RATE_LIMIT,
        details = seconds?.let { mapOf("retryAfterSeconds" to it) } ?: emptyMap()
    )

    private fun Int.toArabicDigits(): String = toString().map { digit ->
        if (digit in '0'..'9') ('٠'.code + (digit - '0')).toChar() else digit
    }.joinToString("")

    @Test
    fun limiteCopilot_formesFrancaisesSelonLaQuantite() {
        val context = localizedContext("fr")

        assertEquals("Limite Copilot atteinte. Réessayez dans 1 seconde.", rateLimitError(1).toText(context))
        assertEquals("Limite Copilot atteinte. Réessayez dans 2 secondes.", rateLimitError(2).toText(context))
    }

    @Test
    fun limiteCopilot_formesAnglaisesSelonLaQuantite() {
        val context = localizedContext("en")

        assertEquals("Copilot limit reached. Try again in 1 second.", rateLimitError(1).toText(context))
        assertEquals("Copilot limit reached. Try again in 2 seconds.", rateLimitError(2).toText(context))
    }

    @Test
    fun limiteCopilot_formesArabesPourToutesLesCategories() {
        val context = localizedContext("ar")

        assertEquals("تم بلوغ حد Copilot. حاول مجدداً بعد ${0.toArabicDigits()} ثوانٍ.", rateLimitError(0).toText(context))
        assertEquals("تم بلوغ حد Copilot. حاول مجدداً بعد ${1.toArabicDigits()} ثانية.", rateLimitError(1).toText(context))
        assertEquals("تم بلوغ حد Copilot. حاول مجدداً بعد ثانيتين.", rateLimitError(2).toText(context))
        assertEquals("تم بلوغ حد Copilot. حاول مجدداً بعد ${3.toArabicDigits()} ثوانٍ.", rateLimitError(3).toText(context))
        assertEquals("تم بلوغ حد Copilot. حاول مجدداً بعد ${11.toArabicDigits()} ثانية.", rateLimitError(11).toText(context))
        assertEquals("تم بلوغ حد Copilot. حاول مجدداً بعد ${100.toArabicDigits()} ثانية.", rateLimitError(100).toText(context))
    }

    @Test
    fun limiteCopilot_sansDelaiConserveLeMessageGenerique() {
        val context = localizedContext("fr")

        assertEquals(context.getString(R.string.error_copilot_rate_limit_generic), rateLimitError(null).toText(context))
    }

    @Test
    fun conflitDeDates_409() {
        val e = ErrorMapper.map(http(409, """{"code":"BOOKING_DATES_CONFLICT","message":"x"}"""))
        assertEquals(ApiErrorCode.BOOKING_DATES_CONFLICT, e.code)
        assertEquals(409, e.httpStatus)
    }
    @Test
    fun etatInvalide_409() {
        val e = ErrorMapper.map(http(409, """{"code":"BOOKING_INVALID_STATE","message":"x"}"""))
        assertEquals(ApiErrorCode.BOOKING_INVALID_STATE, e.code)
        assertEquals(409, e.httpStatus)
    }

    @Test
    fun codeDuCorps_priorite_surLeStatut() {
        val e = ErrorMapper.map(http(401, """{"code":"INVALID_CREDENTIALS","message":"x"}"""))
        assertEquals(ApiErrorCode.INVALID_CREDENTIALS, e.code)
    }

    @Test
    fun corpsVide_401_donneSessionExpiree() {
        assertEquals(ApiErrorCode.SESSION_EXPIRED, ErrorMapper.map(http(401, "")).code)
    }

    @Test
    fun limiteCopilot_lisRetryAfterSeconds() {
        val e = ErrorMapper.map(http(429, """{"code":"COPILOT_RATE_LIMIT","message":"x","details":{"retryAfterSeconds":30}}"""))
        assertEquals(ApiErrorCode.COPILOT_RATE_LIMIT, e.code)
        assertEquals(30L, e.retryAfterSeconds)
        assertEquals(429, e.httpStatus)
    }

    @Test
    fun erreur503SansCodeReconnu_resteServerError() {
        val e = ErrorMapper.map(http(503, """{"code":"UNKNOWN_PUBLIC_CODE","message":"x"}"""))
        assertEquals(ApiErrorCode.SERVER_ERROR, e.code)
        assertEquals(503, e.httpStatus)
    }

    @Test
    fun consentementRequis_422ConserveLeCodeEtLeStatut() {
        val e = ErrorMapper.map(http(422, """{"code":"CONSENT_REQUIRED","message":"Consentement Copilot requis"}"""))
        assertEquals(ApiErrorCode.CONSENT_REQUIRED, e.code)
        assertEquals(422, e.httpStatus)
    }

    @Test
    fun validation_exposeLesErreursParChamp() {
        val e = ErrorMapper.map(http(400, """{"code":"VALIDATION_ERROR","message":"x","details":{"email":"invalide"}}"""))
        assertEquals("invalide", e.fieldErrors["email"])
    }

    @Test
    fun erreur500_sansCode_donneServerError() {
        assertEquals(ApiErrorCode.SERVER_ERROR, ErrorMapper.map(http(500, "<html>oops</html>")).code)
    }

    @Test
    fun pasDeReseau_donneNetwork() {
        val e = ErrorMapper.map(IOException("timeout"))
        assertEquals(ApiErrorCode.NETWORK, e.code)
        assertNull(e.httpStatus)
    }
}