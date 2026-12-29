package ma.shs.app.data.copilot

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.common.AppError
import ma.shs.app.common.AppErrorException
import retrofit2.Retrofit
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import javax.inject.Inject

enum class CopilotScope {
    CONVERSATION_ANALYSIS,
    AUTO_SUGGESTIONS
}

data class CopilotConsentDto(
    val scope: CopilotScope,
    val grantedAt: String,
    val revokedAt: String?
)

data class CopilotAdviceDto(
    val summary: String,
    val attentionPoints: List<String>?,
    val certainty: String,
    val suggestedReply: String,
    val options: List<String>?,
    val disclaimer: String
)

interface CopilotApi {
    @POST("copilot/conversations/{id}/advice")
    suspend fun advice(@Path("id") conversationId: String): CopilotAdviceDto

    @GET("copilot/consents")
    suspend fun consents(): List<CopilotConsentDto>

    @PUT("copilot/consents/{scope}")
    suspend fun grant(@Path("scope") scope: CopilotScope): CopilotConsentDto

    @DELETE("copilot/consents/{scope}")
    suspend fun revoke(@Path("scope") scope: CopilotScope)
}

interface CopilotRepository {
    suspend fun advice(conversationId: String): CopilotAdviceDto

    suspend fun consents(): List<CopilotConsentDto>

    suspend fun grant(scope: CopilotScope): CopilotConsentDto

    suspend fun revoke(scope: CopilotScope)
}

class RemoteCopilotRepository @Inject constructor(private val api: CopilotApi) : CopilotRepository {
    override suspend fun advice(conversationId: String): CopilotAdviceDto {
        val hasAnalysisConsent = api.consents().any { it.scope == CopilotScope.CONVERSATION_ANALYSIS }
        if (!hasAnalysisConsent) {
            throw AppErrorException(AppError(ApiErrorCode.CONSENT_REQUIRED, httpStatus = 422))
        }
        return api.advice(conversationId)
    }

    override suspend fun consents() = api.consents()

    override suspend fun grant(scope: CopilotScope) = api.grant(scope)

    override suspend fun revoke(scope: CopilotScope) = api.revoke(scope)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class CopilotBindings {
    @Binds
    abstract fun repository(impl: RemoteCopilotRepository): CopilotRepository

    companion object {
        @Provides
        fun api(retrofit: Retrofit): CopilotApi = retrofit.create(CopilotApi::class.java)
    }
}