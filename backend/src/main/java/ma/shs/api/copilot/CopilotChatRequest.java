package ma.shs.api.copilot;

import jakarta.validation.constraints.NotNull;

public record CopilotChatRequest(@NotNull String message) {
}