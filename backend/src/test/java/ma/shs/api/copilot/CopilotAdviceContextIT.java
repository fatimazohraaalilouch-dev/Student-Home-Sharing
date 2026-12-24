package ma.shs.api.copilot;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.common.ApiException;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;

class CopilotAdviceContextIT extends IntegrationTestBase {

    @Autowired
    CopilotAdviceContextService contextService;

    @Autowired
    CopilotConsentService consentService;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MockMvc mockMvc;

    @Test
    void chargeLesTrenteDerniersMessagesEnOrdreChronologiqueSansModifierReadAt() {
        Fixture fixture = fixture();
        consentService.grant(fixture.tenantId(), CopilotScope.CONVERSATION_ANALYSIS);
        OffsetDateTime base = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        for (int index = 1; index <= 35; index++) {
            UUID senderId = index % 2 == 0 ? fixture.ownerId() : fixture.tenantId();
            OffsetDateTime sentAt = base.plusSeconds(index);
            OffsetDateTime readAt = index % 2 == 0 ? sentAt.plusSeconds(5) : null;
            jdbc.update("INSERT INTO message (conversation_id, sender_id, content, sent_at, read_at) "
                            + "VALUES (?, ?, ?, ?, ?)",
                    fixture.conversationId(), senderId, "message-" + index, sentAt, readAt);
        }
        List<Map<String, Object>> before = messageReadStates(fixture.conversationId());

        List<CopilotAdviceMessage> messages = contextService.load(
                authentication(fixture.tenantId()), fixture.conversationId());

        assertEquals(30, messages.size());
        for (int index = 0; index < messages.size(); index++) {
            int messageNumber = index + 6;
            CopilotAdviceMessage message = messages.get(index);
            assertEquals("message-" + messageNumber, message.content());
            assertEquals(base.plusSeconds(messageNumber), message.sentAt());
            assertEquals(messageNumber % 2 == 0
                    ? CopilotAdviceMessage.SenderRole.OWNER
                    : CopilotAdviceMessage.SenderRole.TENANT, message.senderRole());
        }
        assertEquals(before, messageReadStates(fixture.conversationId()));
    }

    @Test
    void participantSansConsentementRecoit422SansChargerDeContexte() {
        Fixture fixture = fixture();
        insertMessage(fixture, fixture.ownerId(), "contenu-sentinelle", null);

        ApiException exception = assertThrows(ApiException.class,
                () -> contextService.load(authentication(fixture.tenantId()), fixture.conversationId()));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, exception.status());
        assertEquals("CONSENT_REQUIRED", exception.code());
        assertNull(jdbc.queryForObject("SELECT read_at FROM message WHERE conversation_id = ?",
                OffsetDateTime.class, fixture.conversationId()));
    }

    @Test
    void nonParticipantRecoit403EtConversationInexistante404() {
        Fixture fixture = fixture();
        insertMessage(fixture, fixture.ownerId(), "contenu-sentinelle", null);

        ApiException forbidden = assertThrows(ApiException.class,
                () -> contextService.load(authentication(fixture.outsiderId()), fixture.conversationId()));
        ApiException notFound = assertThrows(ApiException.class,
                () -> contextService.load(authentication(fixture.tenantId()), UUID.randomUUID()));

        assertEquals(HttpStatus.FORBIDDEN, forbidden.status());
        assertEquals(HttpStatus.NOT_FOUND, notFound.status());
        assertNull(jdbc.queryForObject("SELECT read_at FROM message WHERE conversation_id = ?",
                OffsetDateTime.class, fixture.conversationId()));
    }

    @Test
    void routesOrdinairesDeMessagerieRestentAccessiblesSansConsentementCopilot() throws Exception {
        Fixture fixture = fixture();
        insertMessage(fixture, fixture.ownerId(), "message-ordinaire", null);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/conversations/" + fixture.conversationId() + "/messages")
                        .with(loggedAs(fixture.tenantId())))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    private List<Map<String, Object>> messageReadStates(UUID conversationId) {
        return jdbc.queryForList("SELECT id, read_at FROM message WHERE conversation_id = ? ORDER BY sent_at, id",
                conversationId);
    }

    private void insertMessage(Fixture fixture, UUID senderId, String content, OffsetDateTime readAt) {
        jdbc.update("INSERT INTO message (conversation_id, sender_id, content, read_at) VALUES (?, ?, ?, ?)",
                fixture.conversationId(), senderId, content, readAt);
    }

    private Fixture fixture() {
        UUID ownerId = TestUsers.create(jdbc);
        jdbc.update("UPDATE app_user SET active_space = 'OWNER' WHERE id = ?", ownerId);
        jdbc.update("INSERT INTO user_space (user_id, space) VALUES (?, 'OWNER')", ownerId);
        UUID tenantId = TestUsers.create(jdbc);
        UUID outsiderId = TestUsers.create(jdbc);
        UUID listingId = jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, city, status) "
                        + "VALUES (?, 'Logement test', 'STUDIO', 2500, 'Rabat', 'PUBLISHED') RETURNING id",
                UUID.class, ownerId);
        UUID conversationId = jdbc.queryForObject(
                "INSERT INTO conversation (listing_id, tenant_id, owner_id) VALUES (?, ?, ?) RETURNING id",
                UUID.class, listingId, tenantId, ownerId);
        return new Fixture(ownerId, tenantId, outsiderId, conversationId);
    }

    private Authentication authentication(UUID userId) {
        return new UsernamePasswordAuthenticationToken(userId.toString(), null, List.of());
    }

    private record Fixture(UUID ownerId, UUID tenantId, UUID outsiderId, UUID conversationId) {
    }
}