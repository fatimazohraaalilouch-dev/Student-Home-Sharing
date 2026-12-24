package ma.shs.api.copilot;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CopilotReplyDto(
        @NotNull String text,
        List<@Valid CopilotListingCardDto> listings,
        @NotNull @Pattern(regexp = "LOW|MEDIUM|HIGH") String certainty,
        @NotNull String disclaimer) {
}