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

    public CopilotOrchestrator(
            CopilotQuotaService quotaService,
            CopilotIntelligenceClient intelligenceClient,
            CopilotLogService logService) {
        this.quotaService = quotaService;
        this.intelligenceClient = intelligenceClient;
        this.logService = logService;
    }

    public FinalResponse run(UUID userId, Request initialRequest, ToolCallHandler toolCallHandler) {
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

        List<ToolResult> toolResults = new ArrayList<>();
        for (int turn = 1; turn <= MAX_INVOCATIONS; turn++) {
            Request request = new Request(
                    initialRequest.requestId(),
                    initialRequest.operation(),
                    turn,
                    initialRequest.input(),
                    List.copyOf(toolResults));

            quotaService.reserve(userId);
            Response response;
            try {
                response = intelligenceClient.run(request);
            } catch (CopilotIntelligenceException exception) {
                if (exception.failure() == Failure.UNKNOWN_TOOL) {
                    logService.log(userId, CopilotLogService.Tool.UNKNOWN, CopilotLogService.Status.REJECTED);
                }
                throw exception;
            }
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
                    logService.log(userId, CopilotLogService.fromProtocol(toolCall.name()),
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

            Map<String, Object> result = executeToolCall(userId, toolCallHandler, toolCall);
            toolResults.add(new ToolResult(toolCall.callId(), result));
        }

        throw invalidResponse();
    }

    private static CopilotIntelligenceException invalidResponse() {
        return new CopilotIntelligenceException(Failure.INVALID_RESPONSE);
    }

    private Map<String, Object> executeToolCall(
            UUID userId, ToolCallHandler toolCallHandler, ToolCall toolCall) {
        CopilotLogService.Tool tool = CopilotLogService.fromProtocol(toolCall.name());
        try {
            Map<String, Object> result = toolCallHandler.execute(toolCall);
            if (result == null) {
                throw invalidResponse();
            }
            logService.log(userId, tool, CopilotLogService.Status.SUCCESS);
            return result;
        } catch (ApiException exception) {
            logService.log(userId, tool, statusFor(exception));
            throw exception;
        } catch (RuntimeException exception) {
            logService.log(userId, tool, CopilotLogService.Status.ERROR);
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