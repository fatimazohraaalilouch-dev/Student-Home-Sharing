package ma.shs.api.listing;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/** Schéma Photo de docs/openapi.yaml. */
public record PhotoDto(
        UUID id,
        String url,
        int position,
        @JsonProperty("isCover") boolean isCover) {
}
