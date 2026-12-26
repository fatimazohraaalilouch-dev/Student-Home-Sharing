package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.common.ApiException;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;

class CopilotConsentDispatchIT extends IntegrationTestBase {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    DataSource dataSource;

    @Autowired
    CopilotConsentService consentService;

    @Autowired
    CopilotOrchestrator orchestrator;

    @MockBean
    CopilotIntelligenceClient intelligenceClient;

    private final List<UUID> userIds = new ArrayList<>();

    @BeforeEach
    void resetFictionalProvider() {
        reset(intelligenceClient);
    }

    @AfterEach
    void deleteTestUsers() {
        userIds.forEach(userId -> jdbc.update("DELETE FROM app_user WHERE id = ?", userId));
    }

    @Test
    void revokeAttendLeDispatchVerrouillePuisToutNouveauDispatchEstRefuse() throws Exception {
        UUID userId = createUser();
        CopilotScope scope = CopilotScope.CONVERSATION_ANALYSIS;
        consentService.grant(userId, scope);

        CountDownLatch providerEntered = new CountDownLatch(1);
        CountDownLatch releaseProvider = new CountDownLatch(1);
        CountDownLatch revokeStarted = new CountDownLatch(1);
        whenProviderWaitsAtDispatch(providerEntered, releaseProvider);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        Future<FinalResponse> dispatch = null;
        Future<?> revoke = null;
        try {
            dispatch = executor.submit(() -> dispatchAdvice(userId));
            assertTrue(providerEntered.await(10, TimeUnit.SECONDS), "Dispatch did not reach the simulated provider");
            assertEquals(1, advisoryLockCount(userId, scope, true),
                    "The actual PostgreSQL advisory lock must be held during provider dispatch");

            revoke = executor.submit(() -> {
                revokeStarted.countDown();
                consentService.revoke(userId, scope);
            });
            assertTrue(revokeStarted.await(10, TimeUnit.SECONDS), "Revocation thread did not start");
            awaitAdvisoryLockWaiter(userId, scope);

            assertFalse(revoke.isDone(), "Revocation must not finish while dispatch holds the lock");
            assertTrue(consentIsActive(userId, scope), "The waiting revocation must not yet be committed");
            assertEquals(1, quotaCount(userId), "The initial dispatch must reserve exactly one quota unit");

            releaseProvider.countDown();
            FinalResponse firstResponse = dispatch.get(10, TimeUnit.SECONDS);
            assertEquals(1, firstResponse.turn());
            revoke.get(10, TimeUnit.SECONDS);

            assertFalse(consentIsActive(userId, scope), "The revocation must complete after lock release");
            int quotaAfterRevocation = quotaCount(userId);
            ApiException denied = assertThrows(ApiException.class, () -> dispatchAdvice(userId));
            assertEquals("CONSENT_REQUIRED", denied.code());
            assertEquals(quotaAfterRevocation, quotaCount(userId),
                    "A dispatch refused after revocation must not reserve quota");
            verify(intelligenceClient).run(any(Request.class));
        } finally {
            releaseProvider.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "Concurrency-test threads did not stop");
        }
    }

    @Test
    void revokeQuiObtientLeVerrouAvantLeDispatchLeFaitRefuserSansQuotaNiFournisseur() throws Exception {
        UUID userId = createUser();
        CopilotScope scope = CopilotScope.CONVERSATION_ANALYSIS;
        consentService.grant(userId, scope);

        CountDownLatch revokeStarted = new CountDownLatch(1);
        CountDownLatch dispatchStarted = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try (java.sql.Connection rowLock = dataSource.getConnection()) {
            rowLock.setAutoCommit(false);
            try (java.sql.PreparedStatement statement = rowLock.prepareStatement(
                    "SELECT id FROM copilot_consent WHERE user_id = ? AND scope = ? AND revoked_at IS NULL FOR UPDATE")) {
                statement.setObject(1, userId);
                statement.setString(2, scope.name());
                try (java.sql.ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next(), "The test must lock the active consent row");
                }
            }

            Future<?> revoke = executor.submit(() -> {
                revokeStarted.countDown();
                consentService.revoke(userId, scope);
            });
            assertTrue(revokeStarted.await(10, TimeUnit.SECONDS), "Revocation thread did not start");
            awaitAdvisoryLockHolder(userId, scope);
            assertFalse(revoke.isDone(), "Revocation must hold the advisory lock while its update is blocked");
            assertTrue(consentIsActive(userId, scope), "The row lock must prevent the revocation update");

            Future<String> dispatch = executor.submit(() -> {
                dispatchStarted.countDown();
                try {
                    dispatchAdvice(userId);
                    return "DISPATCHED";
                } catch (ApiException exception) {
                    return exception.code();
                }
            });
            assertTrue(dispatchStarted.await(10, TimeUnit.SECONDS), "Dispatch thread did not start");
            awaitAdvisoryLockWaiter(userId, scope);
            assertEquals(0, quotaCount(userId));
            verifyNoInteractions(intelligenceClient);

            rowLock.commit();
            revoke.get(10, TimeUnit.SECONDS);
            assertEquals("CONSENT_REQUIRED", dispatch.get(10, TimeUnit.SECONDS));
            assertFalse(consentIsActive(userId, scope));
            assertEquals(0, quotaCount(userId));
            verifyNoInteractions(intelligenceClient);
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "Concurrency-test threads did not stop");
        }
    }

    private void whenProviderWaitsAtDispatch(CountDownLatch providerEntered, CountDownLatch releaseProvider) {
        org.mockito.Mockito.when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            providerEntered.countDown();
            if (!releaseProvider.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for the test to release the simulated provider");
            }
            return new FinalResponse(request.requestId(), request.turn(), Map.of("summary", "simulated"));
        });
    }

    private FinalResponse dispatchAdvice(UUID userId) {
        Request request = new Request(UUID.randomUUID(), Operation.ADVICE, 1,
                Map.of("messages", List.of()), List.of());
        return orchestrator.run(userId, CopilotScope.CONVERSATION_ANALYSIS, request,
                toolCall -> {
                    throw new AssertionError("This test expects a final response, not a tool call");
                });
    }

    private int advisoryLockCount(UUID userId, CopilotScope scope, boolean granted) {
        return jdbc.queryForObject(
                "SELECT count(*)::int FROM pg_locks WHERE locktype = 'advisory' "
                        + "AND classid::bigint = ? AND objid::bigint = ? AND objsubid = 2 AND granted = ?",
                Integer.class,
                Integer.toUnsignedLong(CopilotConsentService.lockClassId(scope)),
                Integer.toUnsignedLong(CopilotConsentService.lockObjectId(userId)),
                granted);
    }

    private void awaitAdvisoryLockWaiter(UUID userId, CopilotScope scope) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (advisoryLockCount(userId, scope, false) > 0) {
                return;
            }
            Thread.onSpinWait();
        }
        throw new AssertionError("PostgreSQL did not report the concurrent revocation waiting on the advisory lock");
    }

    private void awaitAdvisoryLockHolder(UUID userId, CopilotScope scope) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (advisoryLockCount(userId, scope, true) > 0) {
                return;
            }
            Thread.onSpinWait();
        }
        throw new AssertionError("PostgreSQL did not report the advisory lock held by the revocation");
    }

    private boolean consentIsActive(UUID userId, CopilotScope scope) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM copilot_consent WHERE user_id = ? AND conversation_id IS NULL "
                        + "AND scope = ? AND revoked_at IS NULL)",
                Boolean.class, userId, scope.name()));
    }

    private int quotaCount(UUID userId) {
        return jdbc.queryForObject(
                "SELECT COALESCE(sum(request_count), 0)::int FROM copilot_usage WHERE user_id = ?",
                Integer.class, userId);
    }

    private UUID createUser() {
        UUID userId = TestUsers.create(jdbc);
        userIds.add(userId);
        return userId;
    }
}