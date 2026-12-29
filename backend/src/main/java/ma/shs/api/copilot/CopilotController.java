package ma.shs.api.copilot;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import ma.shs.api.common.ApiException;
import ma.shs.api.common.CurrentUser;
import ma.shs.api.copilot.CopilotIntelligenceException.Failure;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.ToolName;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Routes publiques d'inférence, de consentement et de consultation du quota Copilot. */
@RestController
public class CopilotController {

    private final CopilotConsentService consentService;
    private final CopilotQuotaService quotaService;
    private final CopilotOrchestrator orchestrator;
    private final CopilotToolDispatcher toolDispatcher;
    private final CopilotAdviceContextService adviceContextService;
    private final CopilotPublicResponseValidator responseValidator;

    public CopilotController(
            CopilotConsentService consentService,
            CopilotQuotaService quotaService,
            CopilotOrchestrator orchestrator,
            CopilotToolDispatcher toolDispatcher,
            CopilotAdviceContextService adviceContextService,
            CopilotPublicResponseValidator responseValidator) {
        this.consentService = consentService;
        this.quotaService = quotaService;
        this.orchestrator = orchestrator;
        this.toolDispatcher = toolDispatcher;
        this.adviceContextService = adviceContextService;
        this.responseValidator = responseValidator;
    }

    @PostMapping("/copilot/chat")
    public CopilotReplyDto chat(Authentication authentication, @Valid @RequestBody CopilotChatRequest request) {
        UUID userId = CurrentUser.id(authentication);
        return reply(userId, authentication, Operation.CHAT,
                Map.of("message", request.message()), null, null);
    }

    @PostMapping("/copilot/conversations/{id}/advice")
    public CopilotAdviceDto advice(Authentication authentication, @PathVariable("id") UUID conversationId) {
        UUID userId = CurrentUser.id(authentication);
        List<Map<String, Object>> messages = adviceContextService.load(authentication, conversationId).stream()
                .map(message -> Map.<String, Object>of(
                        "senderRole", message.senderRole().name(),
                        "content", message.content(),
                        "sentAt", message.sentAt().toString()))
                .toList();
        FinalResponse finalResponse = run(userId, authentication, Operation.ADVICE,
                Map.of("messages", messages), null, null, CopilotScope.CONVERSATION_ANALYSIS);
        Object result = validateFinalResult(Operation.ADVICE, finalResponse);
        if (result instanceof CopilotAdviceDto advice) {
            return advice;
        }
        throw invalidFinalResponse();
    }

    @PostMapping("/copilot/compare")
    public CopilotReplyDto compare(Authentication authentication, @Valid @RequestBody CopilotCompareRequest request) {
        UUID userId = CurrentUser.id(authentication);
        List<UUID> listingIds = List.copyOf(request.listingIds());
        return reply(userId, authentication, Operation.COMPARE,
                Map.of("listingIds", listingIds), listingIds, ToolName.COMPARE_LISTINGS);
    }

    @PostMapping("/copilot/reliability")
    public CopilotReplyDto reliability(
            Authentication authentication, @Valid @RequestBody CopilotReliabilityRequest request) {
        UUID userId = CurrentUser.id(authentication);
        return reply(userId, authentication, Operation.RELIABILITY,
                Map.of("listingId", request.listingId()), null, ToolName.GET_RELIABILITY);
    }

    @GetMapping("/copilot/consents")
    public List<CopilotConsentDto> consents(Authentication authentication) {
        return consentService.active(CurrentUser.id(authentication));
    }

    @PutMapping("/copilot/consents/{scope}")
    public CopilotConsentDto grant(Authentication authentication, @PathVariable("scope") CopilotScope scope) {
        return consentService.grant(CurrentUser.id(authentication), scope);
    }

    @DeleteMapping("/copilot/consents/{scope}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(Authentication authentication, @PathVariable("scope") CopilotScope scope) {
        consentService.revoke(CurrentUser.id(authentication), scope);
    }

    @GetMapping("/copilot/quota")
    public CopilotQuotaDto quota(Authentication authentication) {
        return quotaService.current(CurrentUser.id(authentication));
    }

    private CopilotReplyDto reply(
            UUID userId,
            Authentication authentication,
            Operation operation,
            Map<String, Object> input,
            List<UUID> compareListingIds,
            ToolName requiredTool) {
        Object result = validateFinalResult(operation,
                run(userId, authentication, operation, input, compareListingIds, requiredTool, null));
        if (result instanceof CopilotReplyDto reply) {
            if (reply.listings() != null && !reply.listings().isEmpty()) {
                throw invalidFinalResponse();
            }
            return reply;
        }
        throw invalidFinalResponse();
    }

    private FinalResponse run(
            UUID userId,
            Authentication authentication,
            Operation operation,
            Map<String, Object> input,
            List<UUID> compareListingIds,
            ToolName requiredTool,
            CopilotScope requiredScope) {
        CopilotOrchestrator.ToolCallHandler handler =
                toolDispatcher.handlerFor(authentication, operation, compareListingIds);
        AtomicBoolean requiredToolExecuted = new AtomicBoolean(requiredTool == null);
        CopilotOrchestrator.ToolCallHandler guardedHandler = toolCall -> {
            Map<String, Object> result = handler.execute(toolCall);
            if (toolCall.name() == requiredTool) {
                requiredToolExecuted.set(true);
            }
            return result;
        };
        FinalResponse response;
        try {
            response = orchestrator.run(userId,
                    requiredScope, new Request(UUID.randomUUID(), operation, 1, input, List.of()), guardedHandler);
        } catch (CopilotIntelligenceException exception) {
            if (isAvailabilityFailure(exception.failure())) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "COPILOT_UNAVAILABLE",
                        "Le service Copilot est temporairement indisponible");
            }
            throw exception;
        }
        if (!requiredToolExecuted.get()) {
            throw invalidFinalResponse();
        }
        return response;
    }

    private Object validateFinalResult(Operation operation, FinalResponse response) {
        try {
            return responseValidator.validateFinalResult(operation, response.result());
        } catch (ApiException exception) {
            throw invalidFinalResponse();
        }
    }

    private static CopilotIntelligenceException invalidFinalResponse() {
        return new CopilotIntelligenceException(Failure.INVALID_RESPONSE);
    }

    private static boolean isAvailabilityFailure(Failure failure) {
        return switch (failure) {
            case SERVICE_UNAUTHORIZED,
                    PROVIDER_AUTHENTICATION,
                    PROVIDER_RATE_LIMIT,
                    PROVIDER_HTTP_ERROR,
                    PROVIDER_INVALID_RESPONSE,
                    NOT_IMPLEMENTED,
                    REMOTE_HTTP_ERROR,
                    TIMEOUT,
                    UNAVAILABLE -> true;
            default -> false;
        };
    }
}