package ma.shs.app.data.messaging

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test

class MessagingDtoTest {
    private val gson = Gson()

    @Test
    fun conversation_etPageMessage_deserialisentLesChampsDuContrat() {
        val conversationJson = """{"id":"conversation-1","listing":{"id":"listing-1","title":"Chambre","type":"ROOM","priceMonthly":2500,"city":"Rabat","coverUrl":null,"status":"PUBLISHED","proofStatus":"VERIFIED","riskLevel":"LOW","compatibilityPercent":80,"rank":1,"reviewCount":2},"lastMessageAt":"2026-01-02T10:15:30Z","unreadCount":3,"typicalReplyHours":null}"""
        val pageJson = """{"items":[{"id":"message-1","senderId":"user-1","content":"Bonjour","sentAt":"2026-01-02T10:15:30Z","readAt":null,"riskFlags":["PRESSURE"]}],"nextCursor":"cursor-2"}"""

        val conversation = gson.fromJson(conversationJson, ConversationDto::class.java)
        val page = gson.fromJson(pageJson, MessagePageDto::class.java)

        assertEquals("conversation-1", conversation.id)
        assertEquals("listing-1", conversation.listing.id)
        assertEquals(3, conversation.unreadCount)
        assertEquals("cursor-2", page.nextCursor)
        assertEquals("PRESSURE", page.items.single().riskFlags.single())
        assertEquals(page, gson.fromJson(gson.toJson(page), MessagePageDto::class.java))
    }

    @Test
    fun requeteEnvoi_serializeLeChampContentSeulement() {
        assertEquals("{\"content\":\"Bonjour\"}", gson.toJson(SendMessageRequestDto("Bonjour")))
    }

    @Test
    fun mappingRiskFlags_reconnaitLesCodesConnusEtConserveLaValeurBrute() {
        val message = MessageDto(
            id = "message-1",
            senderId = "user-1",
            content = "Texte",
            sentAt = "2026-01-02T10:15:30Z",
            readAt = null,
            riskFlags = listOf("DEPOSIT_BEFORE_VISIT", "PAYMENT_OFF_PLATFORM", "PRESSURE", "PRICE_CHANGE", "FUTURE_FLAG")
        )

        assertEquals(
            listOf(
                MessageRiskFlag.DEPOSIT_BEFORE_VISIT,
                MessageRiskFlag.PAYMENT_OFF_PLATFORM,
                MessageRiskFlag.PRESSURE,
                MessageRiskFlag.PRICE_CHANGE
            ),
            message.knownRiskFlags()
        )
        assertEquals("FUTURE_FLAG", message.riskFlags.last())
    }
}