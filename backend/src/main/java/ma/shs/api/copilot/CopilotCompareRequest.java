package ma.shs.api.copilot;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

public record CopilotCompareRequest(
        @NotNull @Size(min = 3, max = 3) List<@NotNull UUID> listingIds) {

    @AssertTrue(message = "Les identifiants doivent être distincts")
    @JsonIgnore
    public boolean isListingIdsDistinct() {
        return listingIds == null || new HashSet<>(listingIds).size() == listingIds.size();
    }

    @JsonAnySetter
    public void rejectUnknownProperty(String property, Object value) {
        throw new IllegalArgumentException("Unknown Copilot compare request property");
    }
}