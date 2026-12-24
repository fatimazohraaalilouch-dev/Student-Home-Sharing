package ma.shs.api.copilot;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CopilotAdviceDto(
        @NotNull String summary,
        List<@NotNull String> attentionPoints,
        @NotNull @Pattern(regexp = "LOW|MEDIUM|HIGH") String certainty,
        @NotNull String suggestedReply,
        List<@NotNull String> options,
        @NotNull String disclaimer) {
}