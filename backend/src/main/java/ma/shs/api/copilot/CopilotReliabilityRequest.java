package ma.shs.api.copilot;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CopilotReliabilityRequest(@NotNull UUID listingId) {

    @JsonAnySetter
    public void rejectUnknownProperty(String property, Object value) {
        throw new IllegalArgumentException("Unknown Copilot reliability request property");
    }
}