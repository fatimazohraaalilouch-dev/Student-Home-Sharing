package ma.shs.app.data.messaging

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ma.shs.app.data.listing.ListingCardDto
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import javax.inject.Inject

data class ConversationDto(
    val id: String,
    val listing: ListingCardDto,
    val lastMessageAt: String,
    val unreadCount: Int,
    val typicalReplyHours: Int?
)

data class MessageDto(
    val id: String,
    val senderId: String,
    val content: String,
    val sentAt: String,
    val readAt: String?,
    val riskFlags: List<String>
)

data class MessagePageDto(val items: List<MessageDto>, val nextCursor: String?)

data class SendMessageRequestDto(val content: String)

enum class MessageRiskFlag {
    DEPOSIT_BEFORE_VISIT,
    PAYMENT_OFF_PLATFORM,
    PRESSURE,
    PRICE_CHANGE;

    companion object {
        fun fromApiValue(value: String): MessageRiskFlag? = values().firstOrNull { it.name == value }
    }
}

/** Codes API bruts conservés dans le DTO; les codes reconnus sont fournis pour le mapping vers l'UI. */
fun MessageDto.knownRiskFlags(): List<MessageRiskFlag> =
    riskFlags.mapNotNull(MessageRiskFlag::fromApiValue)

interface MessagingApi {
    @POST("listings/{listingId}/conversations")
    suspend fun openConversation(@Path("listingId") listingId: String): ConversationDto

    @GET("conversations")
    suspend fun conversations(): List<ConversationDto>

    @GET("conversations/{id}/messages")
    suspend fun messages(
        @Path("id") conversationId: String,
        @Query("cursor") cursor: String?,
        @Query("size") size: Int
    ): MessagePageDto

    @POST("conversations/{id}/messages")
    suspend fun sendMessage(
        @Path("id") conversationId: String,
        @Body body: SendMessageRequestDto
    ): MessageDto

    @POST("conversations/{id}/read")
    suspend fun markRead(@Path("id") conversationId: String)
}

interface MessagingRepository {
    suspend fun openConversation(listingId: String): ConversationDto

    suspend fun conversations(): List<ConversationDto>

    suspend fun messages(
        conversationId: String,
        cursor: String? = null,
        size: Int = DEFAULT_PAGE_SIZE
    ): MessagePageDto

    suspend fun sendMessage(conversationId: String, content: String): MessageDto

    suspend fun markRead(conversationId: String)

    suspend fun saveDraft(conversationId: String, content: String)

    suspend fun draft(conversationId: String): String?

    suspend fun deleteDraft(conversationId: String)

    companion object {
        const val DEFAULT_PAGE_SIZE = 30
        const val MAX_PAGE_SIZE = 100
    }
}

class RemoteMessagingRepository @Inject constructor(
    private val api: MessagingApi,
    private val draftDao: MessageDraftDao
) : MessagingRepository {
    override suspend fun openConversation(listingId: String) = api.openConversation(listingId)

    override suspend fun conversations() = api.conversations()

    override suspend fun messages(conversationId: String, cursor: String?, size: Int): MessagePageDto {
        require(size in 1..MessagingRepository.MAX_PAGE_SIZE) {
            "La taille de page doit être comprise entre 1 et ${MessagingRepository.MAX_PAGE_SIZE}."
        }
        return api.messages(conversationId, cursor, size)
    }

    override suspend fun sendMessage(conversationId: String, content: String) =
        api.sendMessage(conversationId, SendMessageRequestDto(content))

    override suspend fun markRead(conversationId: String) = api.markRead(conversationId)

    override suspend fun saveDraft(conversationId: String, content: String) {
        if (content.isBlank()) {
            draftDao.delete(conversationId)
        } else {
            draftDao.upsert(MessageDraftEntity(conversationId, content))
        }
    }

    override suspend fun draft(conversationId: String): String? =
        draftDao.findByConversationId(conversationId)?.content

    override suspend fun deleteDraft(conversationId: String) = draftDao.delete(conversationId)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class MessagingBindings {
    @Binds
    abstract fun repository(impl: RemoteMessagingRepository): MessagingRepository

    companion object {
        @Provides
        fun api(retrofit: Retrofit): MessagingApi = retrofit.create(MessagingApi::class.java)
    }
}