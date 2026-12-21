package ma.shs.api.copilot;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.common.ApiException;
import ma.shs.api.common.CurrentUser;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@Import(CopilotIT.QuotaProbeController.class)
class CopilotIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    NamedParameterJdbcTemplate namedJdbc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    CopilotConsentService consentService;

    private UUID userId;

    @BeforeEach
    void createUser() {
        userId = TestUsers.create(jdbc);
    }

    @AfterEach
    void deleteUser() {
        if (userId != null) {
            jdbc.update("DELETE FROM app_user WHERE id = ?", userId);
        }
    }

    @Test
    void consentementParDefautVideEtLecturesNeConsommentPasLeQuota() throws Exception {
        mockMvc.perform(get("/copilot/consents").with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        mockMvc.perform(get("/copilot/quota").with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remaining").value(20))
                .andExpect(jsonPath("$.windowResetAt").exists());

        assertEquals(0, quotaRowsFor(userId));
    }

    @Test
    void consentementsSontIndependantsEtAccordRepeteEstIdempotent() throws Exception {
        MvcResult first = mockMvc.perform(put("/copilot/consents/CONVERSATION_ANALYSIS")
                        .with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("CONVERSATION_ANALYSIS"))
                .andExpect(jsonPath("$.grantedAt").exists())
                .andExpect(jsonPath("$.revokedAt").value(nullValue()))
                .andReturn();
        String firstGrantedAt = objectMapper.readTree(first.getResponse().getContentAsString())
                .get("grantedAt").asText();

        MvcResult repeated = mockMvc.perform(put("/copilot/consents/CONVERSATION_ANALYSIS")
                        .with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk())
                .andReturn();
        String repeatedGrantedAt = objectMapper.readTree(repeated.getResponse().getContentAsString())
                .get("grantedAt").asText();
        assertEquals(firstGrantedAt, repeatedGrantedAt);
        assertEquals(1, accountConsentRows(userId, CopilotScope.CONVERSATION_ANALYSIS));

        mockMvc.perform(put("/copilot/consents/AUTO_SUGGESTIONS").with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/copilot/consents").with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].scope").value(containsInAnyOrder(
                        "CONVERSATION_ANALYSIS", "AUTO_SUGGESTIONS")));

        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM copilot_consent WHERE user_id = ? AND conversation_id IS NOT NULL",
                Integer.class, userId));
        assertEquals(0, quotaRowsFor(userId));
    }

    @Test
    void revocationEstIdempotenteEtUnNouvelAccordPreserveLHistorique() throws Exception {
        mockMvc.perform(put("/copilot/consents/CONVERSATION_ANALYSIS")
                        .with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/copilot/consents/CONVERSATION_ANALYSIS")
                        .with(TestUsers.loggedAs(userId)))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/copilot/consents/CONVERSATION_ANALYSIS")
                        .with(TestUsers.loggedAs(userId)))
                .andExpect(status().isNoContent());
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM copilot_consent WHERE user_id = ? AND scope = ? AND revoked_at IS NOT NULL",
                Integer.class, userId, CopilotScope.CONVERSATION_ANALYSIS.name()));
        mockMvc.perform(get("/copilot/consents").with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        mockMvc.perform(put("/copilot/consents/CONVERSATION_ANALYSIS")
                        .with(TestUsers.loggedAs(userId)))
                .andExpect(status().isOk());
        assertEquals(2, accountConsentRows(userId, CopilotScope.CONVERSATION_ANALYSIS));
        assertEquals(1, activeAccountConsentRows(userId, CopilotScope.CONVERSATION_ANALYSIS));
        assertEquals(0, quotaRowsFor(userId));
    }

    @Test
    void consentementsSontIsoleesParCompte() throws Exception {
        UUID otherUser = TestUsers.create(jdbc);
        try {
            mockMvc.perform(put("/copilot/consents/CONVERSATION_ANALYSIS")
                            .with(TestUsers.loggedAs(userId)))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/copilot/consents").with(TestUsers.loggedAs(otherUser)))
                    .andExpect(status().isOk())
                    .andExpect(content().json("[]"));

            mockMvc.perform(put("/copilot/consents/AUTO_SUGGESTIONS")
                            .with(TestUsers.loggedAs(otherUser)))
                    .andExpect(status().isOk());
            assertEquals(1, activeAccountConsentRows(userId, CopilotScope.CONVERSATION_ANALYSIS));
            assertEquals(1, activeAccountConsentRows(otherUser, CopilotScope.AUTO_SUGGESTIONS));
            assertEquals(0, activeAccountConsentRows(userId, CopilotScope.AUTO_SUGGESTIONS));
            assertEquals(0, activeAccountConsentRows(otherUser, CopilotScope.CONVERSATION_ANALYSIS));
        } finally {
            jdbc.update("DELETE FROM app_user WHERE id = ?", otherUser);
        }
    }

    @Test
    void gardeRefuseEnAbsenceDeConsentement() {
        assertConsentRequired(userId, CopilotScope.CONVERSATION_ANALYSIS);
        assertEquals(0, accountConsentRows(userId, CopilotScope.CONVERSATION_ANALYSIS));
    }

    @Test
    void gardeAutoriseLeScopeActifDemandeSansModifierLesConsentements() {
        consentService.grant(userId, CopilotScope.CONVERSATION_ANALYSIS);
        consentService.grant(userId, CopilotScope.AUTO_SUGGESTIONS);
        consentService.revoke(userId, CopilotScope.AUTO_SUGGESTIONS);
        List<Map<String, Object>> before = jdbc.queryForList(
                "SELECT id, user_id, conversation_id, scope, granted_at, revoked_at "
                        + "FROM copilot_consent WHERE user_id = ? ORDER BY scope, id", userId);

        consentService.requireGranted(userId, CopilotScope.CONVERSATION_ANALYSIS);

        assertEquals(before, jdbc.queryForList(
                "SELECT id, user_id, conversation_id, scope, granted_at, revoked_at "
                        + "FROM copilot_consent WHERE user_id = ? ORDER BY scope, id", userId));
    }

    @Test
    void scopesSontIndependantsEtConsentementRevoqueEstRefuse() {
        consentService.grant(userId, CopilotScope.AUTO_SUGGESTIONS);
        assertConsentRequired(userId, CopilotScope.CONVERSATION_ANALYSIS);
        consentService.requireGranted(userId, CopilotScope.AUTO_SUGGESTIONS);

        consentService.grant(userId, CopilotScope.CONVERSATION_ANALYSIS);
        consentService.requireGranted(userId, CopilotScope.CONVERSATION_ANALYSIS);
        consentService.revoke(userId, CopilotScope.CONVERSATION_ANALYSIS);
        assertConsentRequired(userId, CopilotScope.CONVERSATION_ANALYSIS);
        consentService.requireGranted(userId, CopilotScope.AUTO_SUGGESTIONS);
    }

    @Test
    void gardeIsoleLeConsentementParUtilisateur() {
        UUID otherUser = TestUsers.create(jdbc);
        try {
            consentService.grant(userId, CopilotScope.CONVERSATION_ANALYSIS);
            consentService.requireGranted(userId, CopilotScope.CONVERSATION_ANALYSIS);
            assertConsentRequired(otherUser, CopilotScope.CONVERSATION_ANALYSIS);
            assertEquals(1, activeAccountConsentRows(userId, CopilotScope.CONVERSATION_ANALYSIS));
            assertEquals(0, accountConsentRows(otherUser, CopilotScope.CONVERSATION_ANALYSIS));
        } finally {
            jdbc.update("DELETE FROM app_user WHERE id = ?", otherUser);
        }
    }

    @Test
    void authentificationEtValidationDesScopesGardentLeurComportement() throws Exception {
        mockMvc.perform(get("/copilot/consents"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/copilot/consents/UNKNOWN").with(TestUsers.loggedAs(userId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void reservationRetourne429EtLeMemeRetryAfterDansLeCorpsEtLeHeader() throws Exception {
        List<String> routes = List.of("chat", "advice", "compare", "reliability");
        for (int i = 0; i < CopilotQuotaService.DAILY_LIMIT; i++) {
            mockMvc.perform(post("/test-support/copilot-quota/" + routes.get(i % routes.size()))
                            .with(TestUsers.loggedAs(userId)))
                    .andExpect(status().isNoContent());
        }

        MvcResult rejected = mockMvc.perform(post("/test-support/copilot-quota/chat")
                        .with(TestUsers.loggedAs(userId)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("COPILOT_RATE_LIMIT"))
                .andExpect(jsonPath("$.details.retryAfterSeconds").isNumber())
                .andReturn();
        JsonNode body = objectMapper.readTree(rejected.getResponse().getContentAsString());
        int retryAfterSeconds = body.path("details").path("retryAfterSeconds").asInt();
        assertTrue(retryAfterSeconds >= 1);
        assertEquals(Integer.toString(retryAfterSeconds), rejected.getResponse().getHeader("Retry-After"));
        assertEquals(CopilotQuotaService.DAILY_LIMIT, jdbc.queryForObject(
                "SELECT COALESCE(sum(request_count), 0) FROM copilot_usage WHERE user_id = ?",
                Integer.class, userId));
    }

    @Test
    void quotaPasseAuProchainMinuitUtcEtRetryAfterEstArrondiAuSuperieur() {
        Instant beforeMidnight = Instant.parse("2026-12-20T23:59:59.250Z");
        CopilotQuotaService beforeReset = new CopilotQuotaService(namedJdbc,
                Clock.fixed(beforeMidnight, ZoneId.of("Pacific/Kiritimati")));
        OffsetDateTime today = OffsetDateTime.parse("2026-12-20T00:00:00Z");
        jdbc.update("INSERT INTO copilot_usage (user_id, window_start, request_count) VALUES (?, ?, 20)",
                userId, today);

        CopilotQuotaDto quota = beforeReset.current(userId);
        assertEquals(0, quota.remaining());
        assertEquals(Instant.parse("2026-12-21T00:00:00Z"), quota.windowResetAt().toInstant());
        ApiException error = assertThrows(ApiException.class, () -> beforeReset.reserve(userId));
        assertEquals(1, error.details().get("retryAfterSeconds"));

        Instant afterMidnight = Instant.parse("2026-12-21T00:00:00.100Z");
        CopilotQuotaService afterReset = new CopilotQuotaService(namedJdbc,
                Clock.fixed(afterMidnight, ZoneId.of("Pacific/Honolulu")));
        assertEquals(20, afterReset.current(userId).remaining());
        assertEquals(Instant.parse("2026-12-22T00:00:00Z"), afterReset.current(userId).windowResetAt().toInstant());
        afterReset.reserve(userId);
        assertEquals(1, requestCount(userId, OffsetDateTime.parse("2026-12-21T00:00:00Z")));
        assertEquals(20, requestCount(userId, today));
    }

    @Test
    void reservationsConcurrentesNeDepassentJamaisVingt() throws Exception {
        CopilotQuotaService fixedQuota = new CopilotQuotaService(namedJdbc,
                Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC));
        int attempts = 40;
        ExecutorService executor = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent start");
                    }
                    try {
                        fixedQuota.reserve(userId);
                        return true;
                    } catch (ApiException ex) {
                        assertEquals("COPILOT_RATE_LIMIT", ex.code());
                        return false;
                    }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int accepted = 0;
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    accepted++;
                }
            }
            assertEquals(CopilotQuotaService.DAILY_LIMIT, accepted);
            assertEquals(CopilotQuotaService.DAILY_LIMIT,
                    requestCount(userId, OffsetDateTime.parse("2026-12-20T00:00:00Z")));
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void quotaEstIsoleParUtilisateur() throws Exception {
        UUID otherUser = TestUsers.create(jdbc);
        try {
            CopilotQuotaService fixedQuota = new CopilotQuotaService(namedJdbc,
                    Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC));
            fixedQuota.reserve(userId);
            assertEquals(19, fixedQuota.current(userId).remaining());
            assertEquals(20, fixedQuota.current(otherUser).remaining());
            assertEquals(0, quotaRowsFor(otherUser));
        } finally {
            jdbc.update("DELETE FROM app_user WHERE id = ?", otherUser);
        }
    }

    @Test
    void putConcurrentesNeCreentAucunConsentementActifDuplique() throws Exception {
        int attempts = 24;
        ExecutorService executor = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CopilotConsentDto>> results = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent start");
                    }
                    return consentService.grant(userId, CopilotScope.AUTO_SUGGESTIONS);
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<CopilotConsentDto> result : results) {
                assertEquals(CopilotScope.AUTO_SUGGESTIONS, result.get(30, TimeUnit.SECONDS).scope());
            }
            assertEquals(1, activeAccountConsentRows(userId, CopilotScope.AUTO_SUGGESTIONS));
            assertEquals(1, accountConsentRows(userId, CopilotScope.AUTO_SUGGESTIONS));
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void contraintesSqlRejettentLesCompteursInvalidesEtLesFenêtresNonUtc() {
        OffsetDateTime midnight = OffsetDateTime.parse("2026-12-20T00:00:00Z");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO copilot_usage (user_id, window_start, request_count) "
                                + "VALUES (?, ?, 21)", userId, midnight));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO copilot_usage (user_id, window_start, request_count) "
                                + "VALUES (?, ?, 0)", userId,
                        OffsetDateTime.parse("2026-12-20T00:00:01Z")));
    }

    private int quotaRowsFor(UUID accountId) {
        return jdbc.queryForObject("SELECT count(*) FROM copilot_usage WHERE user_id = ?",
                Integer.class, accountId);
    }

    private int requestCount(UUID accountId, OffsetDateTime windowStart) {
        Integer count = jdbc.queryForObject(
                "SELECT request_count FROM copilot_usage WHERE user_id = ? AND window_start = ?",
                Integer.class, accountId, windowStart);
        return count == null ? 0 : count;
    }

    private int accountConsentRows(UUID accountId, CopilotScope scope) {
        return jdbc.queryForObject("SELECT count(*) FROM copilot_consent "
                        + "WHERE user_id = ? AND scope = ? AND conversation_id IS NULL",
                Integer.class, accountId, scope.name());
    }

    private int activeAccountConsentRows(UUID accountId, CopilotScope scope) {
        return jdbc.queryForObject("SELECT count(*) FROM copilot_consent "
                        + "WHERE user_id = ? AND scope = ? AND conversation_id IS NULL AND revoked_at IS NULL",
                Integer.class, accountId, scope.name());
    }

    private void assertConsentRequired(UUID accountId, CopilotScope scope) {
        ApiException exception = assertThrows(ApiException.class,
                () -> consentService.requireGranted(accountId, scope));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, exception.status());
        assertEquals("CONSENT_REQUIRED", exception.code());
    }

    @RestController
    static class QuotaProbeController {
        private final CopilotQuotaService quotaService;

        QuotaProbeController(CopilotQuotaService quotaService) {
            this.quotaService = quotaService;
        }

        @PostMapping("/test-support/copilot-quota/{route}")
        @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
        void reserve(Authentication authentication,
                     @org.springframework.web.bind.annotation.PathVariable("route") String route) {
            if (!List.of("chat", "advice", "compare", "reliability").contains(route)) {
                throw ApiException.validation("route", "Valeur invalide");
            }
            quotaService.reserve(CurrentUser.id(authentication));
        }
    }
}