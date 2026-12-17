package ma.shs.api.messaging;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Tests d'intégration de la messagerie sur PostgreSQL. */
class MessagingIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ObjectMapper objectMapper;

    @Test
    void open_createsOrReturnsTheConversationAndUsesAuthenticatedTenant() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID attacker = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED");

        MvcResult first = mockMvc.perform(post("/listings/" + listing + "/conversations")
                        .with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"" + attacker + "\",\"ownerId\":\"" + attacker + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.listing.id").value(listing.toString()))
                .andExpect(jsonPath("$.unreadCount").value(0))
                .andExpect(jsonPath("$.typicalReplyHours").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();

        UUID conversationId = UUID.fromString(objectMapper.readTree(first.getResponse().getContentAsString())
                .get("id").asText());
        MvcResult second = mockMvc.perform(post("/listings/" + listing + "/conversations")
                        .with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andReturn();

        assertEquals(conversationId, UUID.fromString(objectMapper.readTree(second.getResponse().getContentAsString())
                .get("id").asText()));
        assertEquals(1, countConversations(listing, tenant));
        assertEquals(tenant, jdbc.queryForObject(
                "SELECT tenant_id FROM conversation WHERE id = ?", UUID.class, conversationId));
        assertEquals(owner, jdbc.queryForObject(
                "SELECT owner_id FROM conversation WHERE id = ?", UUID.class, conversationId));
    }

    @Test
    void open_rejectsUnpublishedListingsAndOwnersCannotContactThemselves() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID draft = listing(owner, "DRAFT");
        UUID published = listing(owner, "PUBLISHED");

        mockMvc.perform(post("/listings/" + draft + "/conversations").with(loggedAs(tenant)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/listings/" + published + "/conversations").with(loggedAs(owner)))
                .andExpect(status().isForbidden());
        assertEquals(0, countConversations(draft, tenant));
        assertEquals(0, countConversations(published, owner));
    }

    @Test
    void send_validatesContentUsesAuthenticatedSenderAndUpdatesLastMessageAt() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID conversation = conversation(listing(owner, "PUBLISHED"), tenant, owner);

        MvcResult result = mockMvc.perform(post("/conversations/" + conversation + "/messages")
                        .with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"  Bonjour  \",\"senderId\":\"" + owner + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.senderId").value(tenant.toString()))
                .andExpect(jsonPath("$.content").value("  Bonjour  "))
                .andExpect(jsonPath("$.readAt").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.riskFlags").isArray())
                .andReturn();

        JsonNode sent = objectMapper.readTree(result.getResponse().getContentAsString());
        UUID messageId = UUID.fromString(sent.get("id").asText());
        assertEquals(tenant, jdbc.queryForObject("SELECT sender_id FROM message WHERE id = ?", UUID.class, messageId));
        assertEquals(jdbc.queryForObject("SELECT sent_at FROM message WHERE id = ?", OffsetDateTime.class, messageId),
                jdbc.queryForObject("SELECT last_message_at FROM conversation WHERE id = ?",
                        OffsetDateTime.class, conversation));

        for (String invalid : List.of("", "   ", "x".repeat(2001))) {
            mockMvc.perform(post("/conversations/" + conversation + "/messages")
                            .with(loggedAs(tenant))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content\":" + objectMapper.writeValueAsString(invalid) + "}"))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/conversations/" + conversation + "/messages")
                        .with(loggedAs(tenant)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + "x".repeat(2000) + "\"}"))
                .andExpect(status().isCreated());
        assertEquals(2, jdbc.queryForObject(
                "SELECT count(*) FROM message WHERE conversation_id = ?", Integer.class, conversation));
    }

    @Test
    void list_returnsOnlyParticipantsAndCountsOnlyUnreadMessagesFromTheOtherParticipant() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID otherOwner = owner();
        UUID first = conversation(listing(owner, "PUBLISHED"), tenant, owner);
        UUID second = conversation(listing(otherOwner, "PUBLISHED"), tenant, otherOwner);
        insertMessage(first, owner, "reçu non lu", null);
        insertMessage(first, tenant, "mon propre message", null);
        insertMessage(first, owner, "déjà lu", OffsetDateTime.now(ZoneOffset.UTC));
        insertMessage(second, otherOwner, "autre conversation", null);
        OffsetDateTime firstLastMessageAt = OffsetDateTime.parse("2026-01-02T03:04:05Z");
        OffsetDateTime secondLastMessageAt = firstLastMessageAt.plusHours(1);
        jdbc.update("UPDATE conversation SET last_message_at = ? WHERE id = ?", firstLastMessageAt, first);
        jdbc.update("UPDATE conversation SET last_message_at = ? WHERE id = ?", secondLastMessageAt, second);

        JsonNode tenantConversations = objectMapper.readTree(mockMvc.perform(get("/conversations").with(loggedAs(tenant)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2, tenantConversations.size());
        assertEquals(second.toString(), tenantConversations.get(0).get("id").asText());
        assertEquals(first.toString(), tenantConversations.get(1).get("id").asText());
        assertEquals(1, unreadCount(tenantConversations, first));
        assertEquals(1, unreadCount(tenantConversations, second));
        assertTrue(tenantConversations.get(0).hasNonNull("lastMessageAt"));
        assertTrue(tenantConversations.get(0).has("typicalReplyHours"));

        JsonNode ownerConversations = objectMapper.readTree(mockMvc.perform(get("/conversations").with(loggedAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1, ownerConversations.size());
        assertEquals(1, unreadCount(ownerConversations, first));

        JsonNode outsiderConversations = objectMapper.readTree(mockMvc.perform(get("/conversations")
                        .with(loggedAs(TestUsers.create(jdbc))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(0, outsiderConversations.size());
    }

    @Test
    void messages_areAccessibleToBothParticipantsAndCursorPaginationIsStableForEqualTimestamps() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID conversation = conversation(listing(owner, "PUBLISHED"), tenant, owner);
        UUID otherConversation = conversation(listing(owner, "PUBLISHED"), TestUsers.create(jdbc), owner);
        OffsetDateTime sameTimestamp = OffsetDateTime.parse("2026-01-02T03:04:05Z");
        for (int i = 0; i < 5; i++) {
            insertMessage(conversation, i % 2 == 0 ? owner : tenant, "message-" + i, sameTimestamp);
        }
        insertMessage(otherConversation, owner, "ne doit pas être retourné", sameTimestamp.plusDays(1));

        List<UUID> expectedIds = jdbc.query(
                "SELECT id FROM message WHERE conversation_id = ? ORDER BY sent_at DESC, id DESC",
                (rs, row) -> rs.getObject("id", UUID.class), conversation);
        JsonNode firstPage = page(mockMvc.perform(get("/conversations/" + conversation + "/messages")
                .with(loggedAs(tenant)).param("size", "2")).andExpect(status().isOk()).andReturn());
        assertEquals(expectedIds.subList(0, 2), messageIds(firstPage));
        assertEquals(2, firstPage.get("items").size());
        assertTrue(firstPage.get("nextCursor").isTextual());

        String cursor = firstPage.get("nextCursor").asText();
        JsonNode secondPage = page(mockMvc.perform(get("/conversations/" + conversation + "/messages")
                .with(loggedAs(owner)).param("size", "2").param("cursor", cursor))
                .andExpect(status().isOk()).andReturn());
        assertEquals(expectedIds.subList(2, 4), messageIds(secondPage));
        JsonNode lastPage = page(mockMvc.perform(get("/conversations/" + conversation + "/messages")
                .with(loggedAs(tenant)).param("size", "2").param("cursor", secondPage.get("nextCursor").asText()))
                .andExpect(status().isOk()).andReturn());
        assertEquals(expectedIds.subList(4, 5), messageIds(lastPage));
        assertTrue(lastPage.get("nextCursor").isNull());

        List<UUID> allReturned = new ArrayList<>();
        allReturned.addAll(messageIds(firstPage));
        allReturned.addAll(messageIds(secondPage));
        allReturned.addAll(messageIds(lastPage));
        assertEquals(expectedIds, allReturned);
        assertFalse(allReturned.contains(jdbc.queryForObject(
                "SELECT id FROM message WHERE conversation_id = ? AND content = 'ne doit pas être retourné'",
                UUID.class, otherConversation)));

        mockMvc.perform(get("/conversations/" + conversation + "/messages")
                        .with(loggedAs(tenant)).param("size", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/conversations/" + conversation + "/messages")
                        .with(loggedAs(tenant)).param("cursor", "invalid-cursor"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void read_marksOnlyReceivedMessagesInThatConversationAndIsIdempotent() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID first = conversation(listing(owner, "PUBLISHED"), tenant, owner);
        UUID second = conversation(listing(owner, "PUBLISHED"), tenant, owner);
        UUID received = insertMessage(first, owner, "reçu", null);
        UUID own = insertMessage(first, tenant, "envoyé", null);
        UUID otherConversation = insertMessage(second, owner, "autre", null);

        mockMvc.perform(post("/conversations/" + first + "/read").with(loggedAs(tenant)))
                .andExpect(status().isNoContent());
        assertNotNull(readAt(received));
        assertNull(readAt(own));
        assertNull(readAt(otherConversation));
        mockMvc.perform(post("/conversations/" + first + "/read").with(loggedAs(tenant)))
                .andExpect(status().isNoContent());
        assertNull(readAt(own));
        assertNull(readAt(otherConversation));
    }

    @Test
    void nonParticipantsReceiveForbiddenForReadingSendingAndMarkingRead() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID outsider = TestUsers.create(jdbc);
        UUID conversation = conversation(listing(owner, "PUBLISHED"), tenant, owner);
        UUID unreadMessage = insertMessage(conversation, owner, "confidentiel", null);

        mockMvc.perform(get("/conversations/" + conversation + "/messages").with(loggedAs(outsider)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/conversations/" + conversation + "/messages").with(loggedAs(outsider))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"intrusion\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/conversations/" + conversation + "/read").with(loggedAs(outsider)))
                .andExpect(status().isForbidden());

        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM message WHERE conversation_id = ?", Integer.class, conversation));
        assertNull(readAt(unreadMessage));
    }

    @Test
    void send_storesRiskFlagsFromRulesAndReturnsThemOnPostAndGet() throws Exception {
        UUID owner = owner();
        UUID tenant = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED"); // loyer 2500
        UUID conversation = conversation(listing, tenant, owner);

        // Propriétaire sans réservation acceptée : acompte + cash + pression + loyer modifié
        MvcResult flagged = mockMvc.perform(post("/conversations/" + conversation + "/messages")
                        .with(loggedAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("content",
                                "Urgent ! Verse un acompte, le reste en espèces. Le loyer passe à 3000 DH par mois."))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riskFlags.length()").value(4))
                .andExpect(jsonPath("$.riskFlags[0]").value("DEPOSIT_BEFORE_VISIT"))
                .andExpect(jsonPath("$.riskFlags[1]").value("PAYMENT_OFF_PLATFORM"))
                .andExpect(jsonPath("$.riskFlags[2]").value("PRESSURE"))
                .andExpect(jsonPath("$.riskFlags[3]").value("PRICE_CHANGE"))
                .andReturn();
        UUID flaggedId = UUID.fromString(objectMapper.readTree(flagged.getResponse().getContentAsString())
                .get("id").asText());
        assertEquals("{DEPOSIT_BEFORE_VISIT,PAYMENT_OFF_PLATFORM,PRESSURE,PRICE_CHANGE}", jdbc.queryForObject(
                "SELECT risk_flags::text FROM message WHERE id = ?", String.class, flaggedId));

        // Message banal : aucun signal ; message du locataire sur le même texte : ni acompte ni pression
        mockMvc.perform(post("/conversations/" + conversation + "/messages")
                        .with(loggedAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Bonjour, la visite est possible samedi.\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riskFlags.length()").value(0));
        mockMvc.perform(post("/conversations/" + conversation + "/messages")
                        .with(loggedAs(tenant)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"C'est urgent, puis-je verser un acompte ?\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riskFlags.length()").value(0));

        // Les signaux reviennent aussi à la lecture
        MvcResult read = mockMvc.perform(get("/conversations/" + conversation + "/messages")
                        .with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andReturn();
        boolean found = false;
        for (JsonNode item : page(read).get("items")) {
            if (item.get("id").asText().equals(flaggedId.toString())) {
                found = true;
                assertEquals(4, item.get("riskFlags").size());
            }
        }
        assertTrue(found);

        // Une réservation acceptée du locataire sur cette annonce supprime l'alerte « acompte avant visite »
        jdbc.update("INSERT INTO booking (reference, listing_id, tenant_id, start_date, end_date, status, "
                + "monthly_price, total_estimated) VALUES (?, ?, ?, '2027-03-01', '2027-06-01', 'ACCEPTED', 2500, 7500)",
                "SH-2027-" + UUID.randomUUID().toString().substring(0, 8), listing, tenant);
        mockMvc.perform(post("/conversations/" + conversation + "/messages")
                        .with(loggedAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Merci de verser l'acompte.\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riskFlags.length()").value(0));
    }

    private UUID owner() {
        UUID id = TestUsers.create(jdbc);
        jdbc.update("UPDATE app_user SET active_space = 'OWNER' WHERE id = ?", id);
        jdbc.update("INSERT INTO user_space (user_id, space) VALUES (?, 'OWNER')", id);
        return id;
    }

    private UUID listing(UUID owner, String status) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, city, status) "
                        + "VALUES (?, 'Logement test', 'STUDIO', 2500, 'Rabat', ?) RETURNING id",
                UUID.class, owner, status);
    }

    private UUID conversation(UUID listing, UUID tenant, UUID owner) {
        return jdbc.queryForObject(
                "INSERT INTO conversation (listing_id, tenant_id, owner_id) VALUES (?, ?, ?) RETURNING id",
                UUID.class, listing, tenant, owner);
    }

    private UUID insertMessage(UUID conversation, UUID sender, String content, OffsetDateTime readAt) {
        return jdbc.queryForObject(
                "INSERT INTO message (conversation_id, sender_id, content, sent_at, read_at) "
                        + "VALUES (?, ?, ?, COALESCE(?::timestamptz, now()), ?) RETURNING id",
                UUID.class, conversation, sender, content,
                readAt == null ? null : readAt, readAt);
    }

    private int countConversations(UUID listing, UUID tenant) {
        return jdbc.queryForObject("SELECT count(*) FROM conversation WHERE listing_id = ? AND tenant_id = ?",
                Integer.class, listing, tenant);
    }

    private int unreadCount(JsonNode conversations, UUID conversationId) {
        for (JsonNode conversation : conversations) {
            if (conversation.get("id").asText().equals(conversationId.toString())) {
                return conversation.get("unreadCount").asInt();
            }
        }
        throw new AssertionError("Conversation not found in response: " + conversationId);
    }

    private JsonNode page(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private List<UUID> messageIds(JsonNode page) {
        List<UUID> ids = new ArrayList<>();
        page.get("items").forEach(item -> ids.add(UUID.fromString(item.get("id").asText())));
        return ids;
    }

    private OffsetDateTime readAt(UUID messageId) {
        return jdbc.queryForObject("SELECT read_at FROM message WHERE id = ?", OffsetDateTime.class, messageId);
    }
}