package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import ma.shs.api.common.ApiException;
import ma.shs.api.copilot.CopilotIntelligenceException.Failure;
import ma.shs.api.copilot.CopilotLogService.Status;
import ma.shs.api.copilot.CopilotLogService.Tool;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.ToolCall;
import ma.shs.api.copilot.CopilotProtocol.ToolCallResponse;
import ma.shs.api.copilot.CopilotProtocol.ToolName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class CopilotOrchestratorTest {

    @Test
    void reserveLeQuotaAvantChaqueAppelEtTransmetLesResultatsJusquaUneReponseFinaleAuTroisiemeTour() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotLogService logService = mock(CopilotLogService.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, logService, mock(CopilotConsentService.class));
        UUID userId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        UUID firstCallId = UUID.randomUUID();
        UUID secondCallId = UUID.randomUUID();
        Request initialRequest = request(requestId);

        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return switch (request.turn()) {
                case 1 -> toolCall(request, firstCallId);
                case 2 -> toolCall(request, secondCallId);
                case 3 -> new FinalResponse(request.requestId(), request.turn(), Map.of("text", "done"));
                default -> throw new AssertionError("Unexpected invocation turn");
            };
        });

        FinalResponse response = orchestrator.run(userId, null, initialRequest,
                toolCall -> Map.of("acceptedTool", toolCall.name().value()));

        assertEquals(requestId, response.requestId());
        assertEquals(3, response.turn());
        assertEquals(Map.of("text", "done"), response.result());

        ArgumentCaptor<Request> requests = ArgumentCaptor.forClass(Request.class);
        verify(intelligenceClient, times(3)).run(requests.capture());
        assertEquals(List.of(1, 2, 3), requests.getAllValues().stream().map(Request::turn).toList());
        assertEquals(requestId, requests.getAllValues().get(0).requestId());
        assertEquals(Operation.CHAT, requests.getAllValues().get(1).operation());
        assertEquals(List.of(), requests.getAllValues().get(0).toolResults());
        assertEquals(firstCallId, requests.getAllValues().get(1).toolResults().get(0).callId());
        assertEquals(Map.of("acceptedTool", "search_listings"),
                requests.getAllValues().get(1).toolResults().get(0).result());
        assertEquals(firstCallId, requests.getAllValues().get(2).toolResults().get(0).callId());
        assertEquals(secondCallId, requests.getAllValues().get(2).toolResults().get(1).callId());
        assertEquals(Map.of("acceptedTool", "search_listings"),
                requests.getAllValues().get(2).toolResults().get(1).result());
        verify(logService, times(2)).log(Tool.SEARCH_LISTINGS, Status.SUCCESS);

        InOrder order = inOrder(quotaService, intelligenceClient);
        for (int turn = 1; turn <= 3; turn++) {
            order.verify(quotaService).reserve(userId);
            order.verify(intelligenceClient).run(requests.getAllValues().get(turn - 1));
        }
        order.verifyNoMoreInteractions();
    }

    @Test
    void quotaRefuseArretAvantToutAppelIntelligenceOuExecutionOutil() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), mock(CopilotConsentService.class));
        UUID userId = UUID.randomUUID();
        ApiException quotaException = ApiException.copilotRateLimit(60);
        AtomicInteger toolExecutions = new AtomicInteger();
        doThrow(quotaException).when(quotaService).reserve(userId);

        ApiException thrown = assertThrows(ApiException.class,
                () -> orchestrator.run(userId, null, request(UUID.randomUUID()), toolCall -> {
                    toolExecutions.incrementAndGet();
                    return Map.of();
                }));

        assertSame(quotaException, thrown);
        assertEquals(0, toolExecutions.get());
        verify(quotaService).reserve(userId);
        verifyNoInteractions(intelligenceClient);
    }

    @Test
    void refuseLeToolCallAuTroisiemeTourAvantExecutionEtSansQuatriemeInvocation() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotLogService logService = mock(CopilotLogService.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, logService, mock(CopilotConsentService.class));
        UUID userId = UUID.randomUUID();
        AtomicInteger toolExecutions = new AtomicInteger();
        List<String> events = new ArrayList<>();
        doAnswer(invocation -> {
            events.add("log:" + invocation.getArgument(1, Status.class));
            return null;
        }).when(logService).log(any(Tool.class), any(Status.class));

        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return toolCall(request, UUID.randomUUID());
        });

        CopilotIntelligenceException thrown = assertThrows(CopilotIntelligenceException.class,
                () -> orchestrator.run(userId, null, request(UUID.randomUUID()), toolCall -> {
                    toolExecutions.incrementAndGet();
                    events.add("dispatch");
                    return Map.of("accepted", true);
                }));

        assertEquals(Failure.INVALID_RESPONSE, thrown.failure());
        assertEquals(2, toolExecutions.get());
        verify(quotaService, times(3)).reserve(userId);
        verify(intelligenceClient, times(3)).run(any(Request.class));
        verify(logService, times(2)).log(Tool.SEARCH_LISTINGS, Status.SUCCESS);
        verify(logService).log(Tool.SEARCH_LISTINGS, Status.REJECTED);
        assertEquals(List.of("dispatch", "log:SUCCESS", "dispatch", "log:SUCCESS", "log:REJECTED"), events);
    }

    @Test
    void journaliseUnOutilInconnuNormaliseAvantDeRemonterUneErreurSansNomBrut() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotLogService logService = mock(CopilotLogService.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, logService, mock(CopilotConsentService.class));
        UUID userId = UUID.randomUUID();
        when(intelligenceClient.run(any(Request.class)))
                .thenThrow(new CopilotIntelligenceException(Failure.UNKNOWN_TOOL));

        CopilotIntelligenceException exception = assertThrows(CopilotIntelligenceException.class,
                () -> orchestrator.run(userId, null, request(UUID.randomUUID()), toolCall -> Map.of()));

        assertEquals(Failure.UNKNOWN_TOOL, exception.failure());
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains("private_tool_name"));
        verify(logService).log(Tool.UNKNOWN, Status.REJECTED);
        verify(quotaService).reserve(userId);
    }

    @Test
    void journaliseNotFoundPourUneAnnonceAbsente() {
        assertLoggedFailure(ApiException.notFound("Annonce introuvable"), Status.NOT_FOUND);
    }

    @Test
    void journaliseRejectedPourUnOutilOuDesArgumentsInvalides() {
        assertLoggedFailure(ApiException.validation("arguments", "Données invalides"), Status.REJECTED);
    }

    @Test
    void journaliseErrorPourUneErreurMetierInattendue() {
        assertLoggedFailure(new IllegalStateException("private business error"), Status.ERROR);
    }

    @Test
    void uneReponseFinaleAdviceNeProduitAucuneLigneDeJournal() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotLogService logService = mock(CopilotLogService.class);
        CopilotConsentService consentService = activeConsentService();
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, logService, consentService);
        UUID userId = UUID.randomUUID();
        Request adviceRequest = new Request(
                UUID.randomUUID(), Operation.ADVICE, 1, Map.of("conversationId", UUID.randomUUID().toString()), List.of());
        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return new FinalResponse(request.requestId(), request.turn(), Map.of("summary", "fictive"));
        });

        FinalResponse response = orchestrator.run(
                userId, CopilotScope.CONVERSATION_ANALYSIS, adviceRequest, toolCall -> Map.of());

        assertEquals(1, response.turn());
        verifyNoInteractions(logService);
    }

    @Test
    void consentementRevoqueApresChargementDuContexteBloqueLePremierDispatchAvantQuota() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotConsentService consentService = consentGate(new AtomicBoolean(false), () -> {});
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), consentService);
        UUID userId = UUID.randomUUID();
        AtomicInteger toolExecutions = new AtomicInteger();

        ApiException exception = assertThrows(ApiException.class,
                () -> orchestrator.run(userId, CopilotScope.CONVERSATION_ANALYSIS,
                        adviceRequest(), toolCall -> {
                            toolExecutions.incrementAndGet();
                            return Map.of();
                        }));

        assertEquals("CONSENT_REQUIRED", exception.code());
        assertEquals(0, toolExecutions.get());
        verify(quotaService, org.mockito.Mockito.never()).reserve(userId);
        verifyNoInteractions(intelligenceClient);
    }

    @Test
    void consentementRevoqueEntreDeuxToursBloqueLeTourSuivantSansNouvelleReservation() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        AtomicBoolean consentActive = new AtomicBoolean(true);
        CopilotConsentService consentService = consentGate(consentActive, () -> {});
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), consentService);
        UUID userId = UUID.randomUUID();
        AtomicInteger toolExecutions = new AtomicInteger();
        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation ->
                toolCall(invocation.getArgument(0), UUID.randomUUID()));

        ApiException exception = assertThrows(ApiException.class,
                () -> orchestrator.run(userId, CopilotScope.CONVERSATION_ANALYSIS,
                        adviceRequest(), toolCall -> {
                            toolExecutions.incrementAndGet();
                            consentActive.set(false);
                            return Map.of("result", "factice");
                        }));

        assertEquals("CONSENT_REQUIRED", exception.code());
        assertEquals(1, toolExecutions.get());
        verify(quotaService).reserve(userId);
        verify(intelligenceClient).run(any(Request.class));
    }

    @Test
    void consentementRevoqueAvantExecutionOutilBloqueLeToolCall() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        AtomicBoolean consentActive = new AtomicBoolean(true);
        AtomicBoolean revokedAfterFirstDispatch = new AtomicBoolean();
        CopilotConsentService consentService = consentGate(consentActive, () -> {
            if (revokedAfterFirstDispatch.compareAndSet(false, true)) {
                consentActive.set(false);
            }
        });
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), consentService);
        UUID userId = UUID.randomUUID();
        AtomicInteger toolExecutions = new AtomicInteger();
        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation ->
                toolCall(invocation.getArgument(0), UUID.randomUUID()));

        ApiException exception = assertThrows(ApiException.class,
                () -> orchestrator.run(userId, CopilotScope.CONVERSATION_ANALYSIS,
                        adviceRequest(), toolCall -> {
                            toolExecutions.incrementAndGet();
                            return Map.of("result", "factice");
                        }));

        assertEquals("CONSENT_REQUIRED", exception.code());
        assertEquals(0, toolExecutions.get());
        verify(quotaService).reserve(userId);
        verify(intelligenceClient).run(any(Request.class));
    }

    @Test
    void autoSuggestionsNeRemplacePasLeConsentementRequisParAdvice() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotConsentService consentService = mock(CopilotConsentService.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), consentService);

        assertThrows(IllegalArgumentException.class,
                () -> orchestrator.run(UUID.randomUUID(), CopilotScope.AUTO_SUGGESTIONS,
                        adviceRequest(), toolCall -> Map.of()));

        verifyNoInteractions(quotaService, intelligenceClient, consentService);
    }

    @Test
    void utiliseLeScopeExactDemandeParLeFluxSansLeConvertir() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotConsentService consentService = activeConsentService();
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), consentService);
        UUID userId = UUID.randomUUID();
        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return new FinalResponse(request.requestId(), request.turn(), Map.of("text", "factice"));
        });

        orchestrator.run(userId, CopilotScope.AUTO_SUGGESTIONS,
                request(UUID.randomUUID()), toolCall -> Map.of());

        verify(consentService).withGranted(
                eq(userId), eq(CopilotScope.AUTO_SUGGESTIONS), any(Supplier.class));
    }

    @Test
    void consentementActifAutoriseLesDispatchsEtOutilsDeTousLesTours() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotConsentService consentService = activeConsentService();
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), consentService);
        UUID userId = UUID.randomUUID();
        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return request.turn() == 1
                    ? toolCall(request, UUID.randomUUID())
                    : new FinalResponse(request.requestId(), request.turn(), Map.of("summary", "factice"));
        });

        FinalResponse response = orchestrator.run(userId, CopilotScope.CONVERSATION_ANALYSIS,
                adviceRequest(), toolCall -> Map.of("result", "factice"));

        assertEquals(2, response.turn());
        verify(quotaService, times(2)).reserve(userId);
        verify(intelligenceClient, times(2)).run(any(Request.class));
        verify(consentService, times(3)).withGranted(
                eq(userId), eq(CopilotScope.CONVERSATION_ANALYSIS), any(Supplier.class));
    }

    @Test
    void refuseUneRequeteInitialeQuiNeCommencePasAuPremierTour() {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, mock(CopilotLogService.class), mock(CopilotConsentService.class));
        Request invalidRequest = new Request(UUID.randomUUID(), Operation.CHAT, 2, Map.of("message", "hello"), List.of());

        assertThrows(IllegalArgumentException.class,
                () -> orchestrator.run(UUID.randomUUID(), null, invalidRequest, toolCall -> Map.of()));

        verifyNoInteractions(quotaService, intelligenceClient);
    }

    private static Request request(UUID requestId) {
        return new Request(requestId, Operation.CHAT, 1, Map.of("message", "hello"), List.of());
    }

    private static Request adviceRequest() {
        return new Request(UUID.randomUUID(), Operation.ADVICE, 1, Map.of("messages", List.of(Map.of(
                "senderRole", "TENANT", "content", "factice", "sentAt", "2026-01-01T00:00:00Z"))), List.of());
    }

    private static CopilotConsentService activeConsentService() {
        return consentGate(new AtomicBoolean(true), () -> {});
    }

    private static CopilotConsentService consentGate(AtomicBoolean active, Runnable afterAction) {
        CopilotConsentService consentService = mock(CopilotConsentService.class);
        when(consentService.withGranted(any(UUID.class), any(CopilotScope.class), any(Supplier.class)))
                .thenAnswer(invocation -> {
                    if (!active.get()) {
                        throw ApiException.consentRequired();
                    }
                    Object result = invocation.getArgument(2, Supplier.class).get();
                    afterAction.run();
                    return result;
                });
        return consentService;
    }


    private static void assertLoggedFailure(RuntimeException failure, Status expectedStatus) {
        CopilotQuotaService quotaService = mock(CopilotQuotaService.class);
        CopilotIntelligenceClient intelligenceClient = mock(CopilotIntelligenceClient.class);
        CopilotLogService logService = mock(CopilotLogService.class);
        CopilotOrchestrator orchestrator = new CopilotOrchestrator(
                quotaService, intelligenceClient, logService, mock(CopilotConsentService.class));
        UUID userId = UUID.randomUUID();
        when(intelligenceClient.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return toolCall(request, UUID.randomUUID());
        });

        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> orchestrator.run(userId, null, request(UUID.randomUUID()), toolCall -> {
                    throw failure;
                }));

        assertSame(failure, thrown);
        verify(logService).log(Tool.SEARCH_LISTINGS, expectedStatus);
    }

    private static ToolCallResponse toolCall(Request request, UUID callId) {
        return new ToolCallResponse(request.requestId(), request.turn(),
                new ToolCall(callId, ToolName.SEARCH_LISTINGS, Map.of("query", "fictive")));
    }
}