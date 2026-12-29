package ma.shs.app.ui.messaging

import android.widget.FrameLayout
import android.view.ContextThemeWrapper
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import ma.shs.app.R
import ma.shs.app.data.listing.ListingCardDto
import ma.shs.app.data.messaging.ConversationDto
import ma.shs.app.data.messaging.MessageDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MessagingAdapterTest {
    private val context by lazy { ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Shs) }

    @Test
    fun conversationAfficheLesChampsDisponiblesEtOuvreLeFilSansApercu() {
        var openedId: String? = null
        val conversation = conversation()
        val adapter = ConversationAdapter { openedId = it.id }
        adapter.submitList(listOf(conversation))
        val holder = adapter.onCreateViewHolder(FrameLayout(context), 0)
        adapter.onBindViewHolder(holder, 0)

        assertEquals("Studio fictif", holder.binding.tvListingTitle.text.toString())
        assertEquals("Rabat", holder.binding.tvListingCity.text.toString())
        assertTrue(holder.binding.tvLastActivity.text.isNotBlank())
        assertTrue(holder.binding.tvUnreadCount.text.toString().contains("2"))
        assertTrue(holder.binding.tvReplyTime.text.toString().contains("4"))
        assertTrue(holder.itemView.performClick())
        assertEquals("conversation-fictive", openedId)
    }

    @Test
    fun messageAfficheTousLesFlagsCommeSignauxDeVigilanceEtConserveOrdreRecu() {
        val messages = listOf(
            MessageDto(
                id = "message-recent",
                senderId = "other-user",
                content = "Texte fictif",
                sentAt = "2026-01-02T10:15:30Z",
                readAt = null,
                riskFlags = listOf("DEPOSIT_BEFORE_VISIT", "PAYMENT_OFF_PLATFORM", "PRESSURE", "PRICE_CHANGE")
            ),
            MessageDto("message-older", "other-user", "Autre texte fictif", "2026-01-01T10:15:30Z", null, emptyList())
        )
        val adapter = MessageAdapter()
        adapter.setCurrentUserId("authenticated-user")
        adapter.submitList(messages)
        val holder = adapter.onCreateViewHolder(FrameLayout(context), 0)
        adapter.onBindViewHolder(holder, 0)
        val binding = holder.binding

        assertEquals(listOf("message-recent", "message-older"), adapter.currentList.map { it.id })
        assertEquals(View.VISIBLE, binding.tvRiskNotice.visibility)
        assertTrue(binding.tvRiskNotice.text.contains(context.getString(R.string.messaging_risk_deposit_before_visit)))
        assertTrue(binding.tvRiskNotice.text.contains(context.getString(R.string.messaging_risk_payment_off_platform)))
        assertTrue(binding.tvRiskNotice.text.contains(context.getString(R.string.messaging_risk_pressure)))
        assertTrue(binding.tvRiskNotice.text.contains(context.getString(R.string.messaging_risk_price_change)))
        val notice = context.getString(
            R.string.messaging_risk_notice,
            context.getString(R.string.messaging_risk_deposit_before_visit)
        )
        assertTrue(binding.tvRiskNotice.text.contains(notice))

        val noFlagsHolder = adapter.onCreateViewHolder(FrameLayout(context), 0)
        adapter.onBindViewHolder(noFlagsHolder, 1)
        assertEquals(View.GONE, noFlagsHolder.binding.tvRiskNotice.visibility)
    }

    @Test
    fun messageSortantAvecRiskFlagsMasqueLesAlertes() {
        val message = MessageDto(
            id = "outgoing-with-flags",
            senderId = "authenticated-user",
            content = "Message sortant fictif",
            sentAt = "2026-01-02T10:15:30Z",
            readAt = null,
            riskFlags = listOf("DEPOSIT_BEFORE_VISIT", "PAYMENT_OFF_PLATFORM", "PRESSURE", "PRICE_CHANGE")
        )
        val adapter = MessageAdapter()
        adapter.setCurrentUserId("authenticated-user")
        adapter.submitList(listOf(message))
        val holder = adapter.onCreateViewHolder(FrameLayout(context), 0)

        adapter.onBindViewHolder(holder, 0)

        assertEquals(View.GONE, holder.binding.tvRiskNotice.visibility)
    }

    @Test
    fun messagesSortantsEtRecusSontDistinguesParSenderIdEtAccessibles() {
        val received = MessageDto(
            id = "received",
            senderId = "other-user",
            content = "Réponse reçue fictive",
            sentAt = "2026-01-02T10:15:30Z",
            readAt = null,
            riskFlags = emptyList()
        )
        val sent = MessageDto(
            id = "sent",
            senderId = "authenticated-user",
            content = "Message envoyé fictif",
            sentAt = "2026-01-02T10:16:30Z",
            readAt = null,
            riskFlags = emptyList()
        )
        val adapter = MessageAdapter()
        adapter.setCurrentUserId("authenticated-user")
        adapter.submitList(listOf(received, sent))

        val receivedHolder = adapter.onCreateViewHolder(FrameLayout(context), 0)
        adapter.onBindViewHolder(receivedHolder, 0)
        val sentHolder = adapter.onCreateViewHolder(FrameLayout(context), 0)
        adapter.onBindViewHolder(sentHolder, 1)

        assertEquals(0f, (receivedHolder.binding.messageBubble.layoutParams as ConstraintLayout.LayoutParams).horizontalBias)
        assertEquals(1f, (sentHolder.binding.messageBubble.layoutParams as ConstraintLayout.LayoutParams).horizontalBias)
        assertEquals(
            context.getColor(R.color.shs_surface),
            receivedHolder.binding.messageBubble.cardBackgroundColor.defaultColor
        )
        assertEquals(
            context.getColor(R.color.shs_teal_container),
            sentHolder.binding.messageBubble.cardBackgroundColor.defaultColor
        )
        assertEquals(
            context.getString(R.string.messaging_message_received_accessibility, received.content),
            receivedHolder.binding.tvMessage.contentDescription
        )
        assertEquals(
            context.getString(R.string.messaging_message_sent_accessibility, sent.content),
            sentHolder.binding.tvMessage.contentDescription
        )
    }

    @Test
    fun identiteAbsenteOuVideAfficheUnMessageNeutreSansLeDireRecu() {
        val message = MessageDto(
            id = "unknown-author",
            senderId = "other-user",
            content = "Texte dont l’auteur est indéterminé",
            sentAt = "2026-01-02T10:15:30Z",
            readAt = null,
            riskFlags = listOf("PRESSURE")
        )
        val adapter = MessageAdapter()
        adapter.submitList(listOf(message))

        listOf(null, "").forEach { userId ->
            adapter.setCurrentUserId(userId)
            val holder = adapter.onCreateViewHolder(FrameLayout(context), 0)
            adapter.onBindViewHolder(holder, 0)

            assertEquals(0.5f, (holder.binding.messageBubble.layoutParams as ConstraintLayout.LayoutParams).horizontalBias)
            assertEquals(
                context.getColor(R.color.shs_disabled_container),
                holder.binding.messageBubble.cardBackgroundColor.defaultColor
            )
            assertEquals(
                context.getString(R.string.messaging_message_author_unknown_accessibility, message.content),
                holder.binding.tvMessage.contentDescription
            )
            assertTrue(holder.binding.tvMessage.contentDescription.toString().contains("indéterminé"))
            assertEquals(View.GONE, holder.binding.tvRiskNotice.visibility)
        }
    }

    @Test
    fun messageDontLeSenderIdNestPasResoluMasqueLesAlertes() {
        val message = MessageDto(
            id = "unresolved-sender",
            senderId = "",
            content = "Message à auteur inconnu",
            sentAt = "2026-01-02T10:15:30Z",
            readAt = null,
            riskFlags = listOf("PRICE_CHANGE")
        )
        val adapter = MessageAdapter()
        adapter.setCurrentUserId("authenticated-user")
        adapter.submitList(listOf(message))
        val holder = adapter.onCreateViewHolder(FrameLayout(context), 0)

        adapter.onBindViewHolder(holder, 0)

        assertEquals(View.GONE, holder.binding.tvRiskNotice.visibility)
        assertEquals(
            context.getString(R.string.messaging_message_author_unknown_accessibility, message.content),
            holder.binding.tvMessage.contentDescription
        )
    }

    @Test
    fun identiteArriveeApresAffichageRestaureLesStylesEntrantEtSortant() {
        val sent = MessageDto("sent-late", "authenticated-user", "Message sortant", "2026-01-02T10:15:30Z", null, emptyList())
        val received = MessageDto("received-late", "other-user", "Message entrant", "2026-01-02T10:15:30Z", null, emptyList())
        val adapter = MessageAdapter()
        adapter.submitList(listOf(sent, received))

        val sentHolder = adapter.onCreateViewHolder(FrameLayout(context), 0)
        adapter.onBindViewHolder(sentHolder, 0)
        assertEquals(0.5f, (sentHolder.binding.messageBubble.layoutParams as ConstraintLayout.LayoutParams).horizontalBias)

        adapter.setCurrentUserId("authenticated-user")
        adapter.onBindViewHolder(sentHolder, 0)
        val receivedHolder = adapter.onCreateViewHolder(FrameLayout(context), 0)
        adapter.onBindViewHolder(receivedHolder, 1)

        assertEquals(1f, (sentHolder.binding.messageBubble.layoutParams as ConstraintLayout.LayoutParams).horizontalBias)
        assertEquals(0f, (receivedHolder.binding.messageBubble.layoutParams as ConstraintLayout.LayoutParams).horizontalBias)
        assertEquals(
            context.getColor(R.color.shs_teal_container),
            sentHolder.binding.messageBubble.cardBackgroundColor.defaultColor
        )
        assertEquals(
            context.getColor(R.color.shs_surface),
            receivedHolder.binding.messageBubble.cardBackgroundColor.defaultColor
        )
        assertEquals(
            context.getString(R.string.messaging_message_received_accessibility, received.content),
            receivedHolder.binding.tvMessage.contentDescription
        )
    }

    private fun conversation() = ConversationDto(
        id = "conversation-fictive",
        listing = ListingCardDto(
            id = "listing-fictif",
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
        unreadCount = 2,
        typicalReplyHours = 4
    )
}