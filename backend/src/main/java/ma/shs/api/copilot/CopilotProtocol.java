package ma.shs.api.copilot;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CopilotProtocol {

    private CopilotProtocol() {
    }

    public enum Operation {
        CHAT,
        ADVICE,
        COMPARE,
        RELIABILITY
    }

    public enum ToolName {
        SEARCH_LISTINGS("search_listings"),
        GET_LISTING("get_listing"),
        GET_RELIABILITY("get_reliability"),
        COMPARE_LISTINGS("compare_listings");

        private final String value;

        ToolName(String value) {
            this.value = value;
        }

        @JsonValue
        public String value() {
            return value;
        }

        @JsonCreator
        public static ToolName fromValue(String value) {
            for (ToolName name : values()) {
                if (name.value.equals(value)) {
                    return name;
                }
            }
            throw new IllegalArgumentException("Unknown Copilot tool name");
        }
    }

    public record Request(
            @NotNull UUID requestId,
            @NotNull Operation operation,
            @Min(1) @Max(3) int turn,
            @NotNull Map<String, Object> input,
            @NotNull List<@NotNull @Valid ToolResult> toolResults) {
    }

    public record ToolResult(
            @NotNull UUID callId,
            @NotNull Map<String, Object> result) {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = ToolCallResponse.class, name = "tool_call"),
        @JsonSubTypes.Type(value = FinalResponse.class, name = "final")
    })
    public sealed interface Response permits ToolCallResponse, FinalResponse {
        UUID requestId();

        int turn();
    }

    public record ToolCallResponse(
            @NotNull UUID requestId,
            @Min(1) @Max(3) int turn,
            @NotNull @Valid ToolCall toolCall) implements Response {
    }

    public record ToolCall(
            @NotNull UUID callId,
            @NotNull ToolName name,
            @NotNull Map<String, Object> arguments) {
    }

    public record FinalResponse(
            @NotNull UUID requestId,
            @Min(1) @Max(3) int turn,
            @NotNull Map<String, Object> result) implements Response {
    }
}