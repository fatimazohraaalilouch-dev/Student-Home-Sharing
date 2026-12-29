package ma.shs.app.data.messaging

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MessagingRepositoryTest {
    private val api = mockk<MessagingApi>()
    private val draftDao = mockk<MessageDraftDao>()
    private val repository = RemoteMessagingRepository(api, draftDao)

    @Test
    fun pagination_transmetLeCurseurEtLaTailleEtRetourneLeCurseurSuivant() = runTest {
        val page = MessagePageDto(emptyList(), "cursor-2")
        coEvery { api.messages("conversation-1", "cursor-1", 50) } returns page

        val result = repository.messages("conversation-1", "cursor-1", 50)

        assertEquals("cursor-2", result.nextCursor)
        coVerify(exactly = 1) { api.messages("conversation-1", "cursor-1", 50) }
    }

    @Test
    fun pagination_rejetteUneTailleHorsContratSansAppelReseau() = runTest {
        try {
            repository.messages("conversation-1", size = 101)
            throw AssertionError("Une taille supérieure à 100 aurait dû être rejetée.")
        } catch (_: IllegalArgumentException) {
            coVerify(exactly = 0) { api.messages(any(), any(), any()) }
        }
    }

    @Test
    fun ouvertureParAnnonce_transmetSonIdentifiantEtRetourneLaConversation() = runTest {
        val conversation = conversation("conversation-1", "listing-1")
        coEvery { api.openConversation("listing-1") } returns conversation

        assertEquals(conversation, repository.openConversation("listing-1"))
        coVerify(exactly = 1) { api.openConversation("listing-1") }
    }

    private fun conversation(id: String, listingId: String) = ConversationDto(
        id = id,
        listing = ma.shs.app.data.listing.ListingCardDto(
            id = listingId,
            title = "Studio fictif",
            type = "STUDIO",
            priceMonthly = 3000.0,
            city = "Rabat",
            distanceKm = null,
            coverUrl = null,
            status = "PUBLISHED",
            proofStatus = null,
            riskLevel = null,
            compatibilityPercent = null,
            rank = null,
            ratingAvg = null,
            reviewCount = null
        ),
        lastMessageAt = "2026-01-02T10:15:30Z",
        unreadCount = 0,
        typicalReplyHours = null
    )
}