package ma.shs.app.data.copilot

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppErrorException
import ma.shs.app.common.ErrorMapper
import org.junit.Assert.assertEquals
import org.junit.Test

class CopilotRepositoryTest {
    private val api = mockk<CopilotApi>()
    private val repository = RemoteCopilotRepository(api)

    @Test
    fun conseilSansConsentementAnalyse_estRefuseAvantAppelConseil() = runTest {
        coEvery { api.consents() } returns listOf(consent(CopilotScope.AUTO_SUGGESTIONS))

        try {
            repository.advice("conversation-1")
            throw AssertionError("Le scope AUTO_SUGGESTIONS ne doit pas autoriser le conseil manuel.")
        } catch (e: AppErrorException) {
            val error = ErrorMapper.map(e)
            assertEquals(ApiErrorCode.CONSENT_REQUIRED, error.code)
            assertEquals(422, error.httpStatus)
            coVerify(exactly = 0) { api.advice(any()) }
        }
    }

    @Test
    fun octroiDesScopes_estIndependant() = runTest {
        coEvery { api.grant(any()) } answers { consent(firstArg()) }

        repository.grant(CopilotScope.CONVERSATION_ANALYSIS)
        repository.grant(CopilotScope.AUTO_SUGGESTIONS)

        coVerify(exactly = 1) { api.grant(CopilotScope.CONVERSATION_ANALYSIS) }
        coVerify(exactly = 1) { api.grant(CopilotScope.AUTO_SUGGESTIONS) }
    }

    @Test
    fun revocationDesScopes_estIndependante() = runTest {
        coEvery { api.revoke(any()) } returns Unit

        repository.revoke(CopilotScope.CONVERSATION_ANALYSIS)
        repository.revoke(CopilotScope.AUTO_SUGGESTIONS)

        coVerify(exactly = 1) { api.revoke(CopilotScope.CONVERSATION_ANALYSIS) }
        coVerify(exactly = 1) { api.revoke(CopilotScope.AUTO_SUGGESTIONS) }
    }

    private fun consent(scope: CopilotScope) = CopilotConsentDto(
        scope = scope,
        grantedAt = "2026-01-02T10:15:30Z",
        revokedAt = null
    )
}