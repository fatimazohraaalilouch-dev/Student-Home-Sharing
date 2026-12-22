package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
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

class CopilotAdviceGuardIT extends IntegrationTestBase {

    @Autowired
    CopilotAdviceGuard adviceGuard;

    @Autowired
    CopilotConsentService consentService;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void participantAvecConsentementActifEstAutorise() {
        Fixture fixture = fixture();
        consentService.grant(fixture.tenantId(), CopilotScope.CONVERSATION_ANALYSIS);

        adviceGuard.requireAllowed(authentication(fixture.tenantId()), fixture.conversationId());
    }

    @Test
    void participantSansConsentementRecoit422SansModifierLesMessages() {
        Fixture fixture = fixture();
        UUID messageId = jdbc.queryForObject(
                "INSERT INTO message (conversation_id, sender_id, content) VALUES (?, ?, ?) RETURNING id",
                UUID.class, fixture.conversationId(), fixture.ownerId(), "contenu-sentinelle");

        ApiException exception = assertThrows(ApiException.class,
                () -> adviceGuard.requireAllowed(authentication(fixture.tenantId()), fixture.conversationId()));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, exception.status());
        assertEquals("CONSENT_REQUIRED", exception.code());
        assertEquals("contenu-sentinelle", jdbc.queryForObject(
                "SELECT content FROM message WHERE id = ?", String.class, messageId));
        assertNull(jdbc.queryForObject("SELECT read_at FROM message WHERE id = ?",
                java.time.OffsetDateTime.class, messageId));
    }

    @Test
    void utilisateurNonParticipantRecoitLeRefusDejaEtabli() {
        Fixture fixture = fixture();

        ApiException exception = assertThrows(ApiException.class,
                () -> adviceGuard.requireAllowed(authentication(fixture.outsiderId()), fixture.conversationId()));

        assertEquals(HttpStatus.FORBIDDEN, exception.status());
        assertEquals("FORBIDDEN", exception.code());
    }

    @Test
    void conversationInexistanteConserveLe404Existant() {
        Fixture fixture = fixture();

        ApiException exception = assertThrows(ApiException.class,
                () -> adviceGuard.requireAllowed(authentication(fixture.tenantId()), UUID.randomUUID()));

        assertEquals(HttpStatus.NOT_FOUND, exception.status());
        assertEquals("NOT_FOUND", exception.code());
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