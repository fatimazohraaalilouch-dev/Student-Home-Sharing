package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.copilot.CopilotLogService.Status;
import ma.shs.api.copilot.CopilotLogService.Tool;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.ToolCall;
import ma.shs.api.copilot.CopilotProtocol.ToolCallResponse;
import ma.shs.api.copilot.CopilotProtocol.ToolName;
import ma.shs.api.user.TestUsers;
import ma.shs.api.user.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class CopilotLogIT extends IntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CopilotLogService logService;

    @Autowired
    CopilotLogRetentionJob retentionJob;

    @Autowired
    UserService userService;

    @Autowired
    PlatformTransactionManager transactionManager;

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
    void enregistreLesQuatreStatutsSansArgumentsNiResultats() {
        logService.log(userId, Tool.SEARCH_LISTINGS, Status.SUCCESS);
        logService.log(userId, Tool.GET_LISTING, Status.NOT_FOUND);
        logService.log(userId, Tool.COMPARE_LISTINGS, Status.REJECTED);
        logService.log(userId, Tool.GET_RELIABILITY, Status.ERROR);

        List<String> storedEntries = jdbc.queryForList(
                "SELECT tool_name || ':' || status FROM copilot_log WHERE user_id = ?",
                String.class, userId);
        List<String> columns = jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_schema = current_schema() AND table_name = 'copilot_log' "
                        + "ORDER BY ordinal_position",
                String.class);

        assertEquals(4, storedEntries.size());
        assertEquals(Set.of(
                "search_listings:SUCCESS",
                "get_listing:NOT_FOUND",
                "compare_listings:REJECTED",
                "get_reliability:ERROR"), new HashSet<>(storedEntries));
        assertEquals(List.of("id", "user_id", "tool_name", "status", "created_at"), columns);
    }

    @Test
    void stockeUniquementLaValeurCanoniquePourUnOutilInconnu() {
        logService.log(userId, Tool.UNKNOWN, Status.REJECTED);

        assertEquals("UNKNOWN", jdbc.queryForObject(
                "SELECT tool_name FROM copilot_log WHERE user_id = ?", String.class, userId));
        assertEquals("REJECTED", jdbc.queryForObject(
                "SELECT status FROM copilot_log WHERE user_id = ?", String.class, userId));
    }

    @Test
    void purgeStrictementAvantTrenteJoursEtConserveLaLimiteExacte() {
        Instant now = Instant.parse("2026-12-23T12:00:00Z");
        Instant threshold = now.minus(Duration.ofDays(30));
        insertLog(threshold.minus(Duration.ofDays(1)));
        insertLog(threshold);
        insertLog(threshold.plus(Duration.ofDays(1)));

        int deleted = retentionJob.purgeExpiredAt(now);

        assertEquals(1, deleted);
        List<Timestamp> remaining = jdbc.queryForList(
                "SELECT created_at FROM copilot_log WHERE user_id = ? ORDER BY created_at",
                Timestamp.class, userId);
        assertEquals(2, remaining.size());
        assertEquals(threshold, remaining.get(0).toInstant());
        assertEquals(threshold.plus(Duration.ofDays(1)), remaining.get(1).toInstant());
    }

    @Test
    void softDeleteSupprimeLesJournauxDansLaMemeOperation() {
        logService.log(userId, Tool.SEARCH_LISTINGS, Status.SUCCESS);

        userService.delete(userId);

        assertNotNull(jdbc.queryForObject(
                "SELECT deleted_at FROM app_user WHERE id = ?", Timestamp.class, userId));
        assertEquals(0, logCount());
    }

    @Test
    void erreurSqlPendantSoftDeleteRestaureCompteJournauxEtJetons() {
        logService.log(userId, Tool.SEARCH_LISTINGS, Status.SUCCESS);
        jdbc.update("INSERT INTO refresh_token (user_id, token_hash, expires_at) "
                        + "VALUES (?, 'rollback-hash-factice', now() + interval '1 day')",
                userId);

        String suffix = UUID.randomUUID().toString().replace("-", "");
        String functionName = "test_fail_soft_delete_" + suffix;
        String triggerName = "test_fail_soft_delete_trigger_" + suffix;
        try {
            jdbc.execute("""
                    CREATE FUNCTION %s()
                    RETURNS trigger AS $$
                    BEGIN
                        IF OLD.user_id = '%s'::uuid AND OLD.revoked_at IS NULL THEN
                            IF NOT EXISTS (
                                    SELECT 1 FROM app_user
                                    WHERE id = '%s'::uuid AND deleted_at IS NOT NULL)
                                    OR EXISTS (
                                    SELECT 1 FROM copilot_log WHERE user_id = '%s'::uuid) THEN
                                RAISE EXCEPTION 'soft delete side effects missing before token update';
                            END IF;
                            RAISE EXCEPTION 'synthetic soft delete SQL failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql
                    """.formatted(functionName, userId, userId, userId));
            jdbc.execute("CREATE TRIGGER " + triggerName + " BEFORE UPDATE ON refresh_token "
                    + "FOR EACH ROW EXECUTE FUNCTION " + functionName + "()");

            DataAccessException exception = assertThrows(DataAccessException.class,
                    () -> userService.delete(userId));
            Throwable cause = exception.getMostSpecificCause();
            assertNotNull(cause);
            assertTrue(cause.getMessage().contains("synthetic soft delete SQL failure"));

            assertNull(jdbc.queryForObject(
                    "SELECT deleted_at FROM app_user WHERE id = ?", Timestamp.class, userId));
            assertEquals(Boolean.TRUE, jdbc.queryForObject(
                    "SELECT is_active FROM app_user WHERE id = ?", Boolean.class, userId));
            assertEquals(1, logCount());
            assertEquals(1, jdbc.queryForObject(
                    "SELECT count(*) FROM copilot_log WHERE user_id = ? "
                            + "AND tool_name = 'search_listings' AND status = 'SUCCESS'",
                    Integer.class, userId));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT count(*) FROM refresh_token WHERE user_id = ? "
                            + "AND token_hash = 'rollback-hash-factice' AND revoked_at IS NULL",
                    Integer.class, userId));
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS " + triggerName + " ON refresh_token");
            jdbc.execute("DROP FUNCTION IF EXISTS " + functionName + "()");
        }
    }

    @Test
    void echecSqlDuWriterNeFaitEchouerNiLaReponseNiLaTransactionMetier() {
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION test_fail_copilot_log_insert()
                RETURNS trigger AS $$
                BEGIN
                    RAISE EXCEPTION 'synthetic journal write failure';
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbc.execute("CREATE TRIGGER test_fail_copilot_log_insert "
                + "BEFORE INSERT ON copilot_log FOR EACH ROW "
                + "EXECUTE FUNCTION test_fail_copilot_log_insert()");

        try {
            CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
            CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
            CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                    quotaService, intelligenceClient, logService);
            when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
                Request request = invocation.getArgument(0);
                if (request.turn() == 1) {
                    return new ToolCallResponse(request.requestId(), request.turn(),
                            new ToolCall(UUID.randomUUID(), ToolName.SEARCH_LISTINGS, Map.of()));
                }
                return new FinalResponse(request.requestId(), request.turn(), Map.of("text", "réponse fictive"));
            });
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);

            FinalResponse response = transaction.execute(status -> {
                FinalResponse result = orchestrator.run(userId,
                        new Request(UUID.randomUUID(), Operation.CHAT, 1, Map.of("message", "fictif"), List.of()),
                        toolCall -> Map.of("fact", "fictif"));
                assertFalse(status.isRollbackOnly());
                return result;
            });

            assertNotNull(response);
            assertEquals(2, response.turn());
            assertEquals(0, logCount());
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS test_fail_copilot_log_insert ON copilot_log");
            jdbc.execute("DROP FUNCTION IF EXISTS test_fail_copilot_log_insert()");
        }
    }

    private void insertLog(Instant createdAt) {
        jdbc.update("INSERT INTO copilot_log (user_id, tool_name, status, created_at) "
                        + "VALUES (?, 'search_listings', 'SUCCESS', ?)",
                userId, Timestamp.from(createdAt));
    }

    private int logCount() {
        return jdbc.queryForObject("SELECT count(*) FROM copilot_log WHERE user_id = ?", Integer.class, userId);
    }
}