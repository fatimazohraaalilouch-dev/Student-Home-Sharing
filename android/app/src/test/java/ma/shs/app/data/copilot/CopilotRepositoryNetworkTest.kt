package ma.shs.app.data.copilot

import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class CopilotRepositoryNetworkTest {
    @Test
    fun conseilNeDeclencheAucunPostDenvoiDeMessage() = runTest {
        val interceptor = RecordingFakeApi()
        val retrofit = Retrofit.Builder()
            .baseUrl("http://localhost/api/v1/")
            .client(OkHttpClient.Builder().addInterceptor(interceptor).build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        val repository = RemoteCopilotRepository(retrofit.create(CopilotApi::class.java))

        val advice = repository.advice("conversation-1")

        assertEquals("Réponse modifiable", advice.suggestedReply)
        assertEquals(
            listOf(
                "GET /api/v1/copilot/consents",
                "POST /api/v1/copilot/conversations/conversation-1/advice"
            ),
            interceptor.requests
        )
        assertFalse(interceptor.requests.any { it.endsWith("/messages") })
    }

    private class RecordingFakeApi : Interceptor {
        val requests = mutableListOf<String>()

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val path = request.url.encodedPath
            requests += "${request.method} $path"
            val responseJson = when (path) {
                "/api/v1/copilot/consents" ->
                    """[{"scope":"CONVERSATION_ANALYSIS","grantedAt":"2026-01-02T10:15:30Z","revokedAt":null}]"""
                "/api/v1/copilot/conversations/conversation-1/advice" ->
                    """{"summary":"Résumé","attentionPoints":[],"certainty":"MEDIUM","suggestedReply":"Réponse modifiable","options":[],"disclaimer":"Réponse générée par IA."}"""
                else -> error("Route inattendue dans le faux serveur: $path")
            }
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(responseJson.toResponseBody("application/json".toMediaType()))
                .build()
        }
    }
}