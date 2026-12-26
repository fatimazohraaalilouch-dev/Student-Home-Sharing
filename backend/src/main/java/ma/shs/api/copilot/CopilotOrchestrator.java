package ma.shs.api.copilot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import ma.shs.api.copilot.CopilotIntelligenceException.Failure;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.Response;
import ma.shs.api.copilot.CopilotProtocol.ToolCall;
import ma.shs.api.copilot.CopilotProtocol.ToolCallResponse;
import ma.shs.api.copilot.CopilotProtocol.ToolResult;
import org.springframework.stereotype.Service;

@Service
public class CopilotOrchestrator {

    private static final int MAX_INVOCATIONS = 3;

    private final CopilotQuotaService quotaService;
    private final CopilotIntelligenceClient intelligenceClient;
    private final CopilotLogService logService;
    private final CopilotConsentService consentService;

    public CopilotOrchestrator(
            CopilotQuotaService quotaService,
            CopilotIntelligenceClient intelligenceClient,
            CopilotLogService logService,
            CopilotConsentService consentService) {
        this.quotaService = quotaService;
        this.intelligenceClient = intelligenceClient;
        this.logService = logService;
        this.consentService = consentService;
    }

    public FinalResponse run(
            UUID userId, CopilotScope requiredScope, Request initialRequest, ToolCallHandler toolCallHandler) {
        Objects.requireNonNull(userId);
        Objects.requireNonNull(initialRequest);
        Objects.requireNonNull(toolCallHandler);
        if (initialRequest.requestId() == null
                || initialRequest.operation() == null
                || initialRequest.input() == null
                || initialRequest.toolResults() == null
                || initialRequest.turn() != 1
                || !initialRequest.toolResults().isEmpty()) {
            throw new IllegalArgumentException("Copilot orchestration must start with an empty turn 1 request");
        }
        if (initialRequest.operation() == CopilotProtocol.Operation.ADVICE
                && requiredScope != CopilotScope.CONVERSATION_ANALYSIS) {
            throw new IllegalArgumentException("Advice requires CONVERSATION_ANALYSIS consent");
        }

        List<ToolResult> toolResults = new ArrayList<>();
        for (int turn = 1; turn <= MAX_INVOCATIONS; turn++) {
            Request request = new Request(
                    initialRequest.requestId(),
                    initialRequest.operation(),
                    turn,
                    initialRequest.input(),
                    List.copyOf(toolResults));

            Response response = withRequiredConsent(userId, requiredScope, () -> {
                quotaService.reserve(userId);
                try {
                    return intelligenceClient.run(request);
                } catch (CopilotIntelligenceException exception) {
                    if (exception.failure() == Failure.UNKNOWN_TOOL) {
                        logService.log(CopilotLogService.Tool.UNKNOWN, CopilotLogService.Status.REJECTED);
                    }
                    throw exception;
                }
            });
            if (response == null
                    || !request.requestId().equals(response.requestId())
                    || response.turn() != turn) {
                throw invalidResponse();
            }
            if (response instanceof FinalResponse finalResponse) {
                return finalResponse;
            }

            ToolCallResponse toolCallResponse = (ToolCallResponse) response;
            ToolCall toolCall = toolCallResponse.toolCall();
            if (turn == MAX_INVOCATIONS) {
                if (toolCall != null && toolCall.name() != null) {
                    logService.log(CopilotLogService.fromProtocol(toolCall.name()),
                            CopilotLogService.Status.REJECTED);
                }
                throw invalidResponse();
            }
            if (toolCall == null
                    || toolCall.callId() == null
                    || toolCall.name() == null
                    || toolCall.arguments() == null) {
                throw invalidResponse();
            }

            Map<String, Object> result = withRequiredConsent(userId, requiredScope,
                    () -> executeToolCall(toolCallHandler, toolCall));
            toolResults.add(new ToolResult(toolCall.callId(), result));
        }

        throw invalidResponse();
    }

    private static CopilotIntelligenceException invalidResponse() {
        return new CopilotIntelligenceException(Failure.INVALID_RESPONSE);
    }

    private <T> T withRequiredConsent(UUID userId, CopilotScope scope, java.util.function.Supplier<T> action) {
        return scope == null ? action.get() : consentService.withGranted(userId, scope, action);
    }

    private Map<String, Object> executeToolCall(ToolCallHandler toolCallHandler, ToolCall toolCall) {
        CopilotLogService.Tool tool = CopilotLogService.fromProtocol(toolCall.name());
        try {
            Map<String, Object> result = toolCallHandler.execute(toolCall);
            if (result == null) {
                throw invalidResponse();
            }
            logService.log(tool, CopilotLogService.Status.SUCCESS);
            return result;
        } catch (ApiException exception) {
            logService.log(tool, statusFor(exception));
            throw exception;
        } catch (RuntimeException exception) {
            logService.log(tool, CopilotLogService.Status.ERROR);
            throw exception;
        }
    }

    private static CopilotLogService.Status statusFor(ApiException exception) {
        return switch (exception.status()) {
            case NOT_FOUND -> CopilotLogService.Status.NOT_FOUND;
            case BAD_REQUEST, FORBIDDEN, UNPROCESSABLE_ENTITY -> CopilotLogService.Status.REJECTED;
            default -> CopilotLogService.Status.ERROR;
        };
    }

    @FunctionalInterface
    public interface ToolCallHandler {
        Map<String, Object> execute(ToolCall toolCall);
    }
}