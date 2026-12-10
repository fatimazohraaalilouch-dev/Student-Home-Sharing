package ma.shs.api.listing;

import java.util.List;

/** Schéma SearchResult de docs/openapi.yaml. {@code relaxed} reste null jusqu'à S3 (assouplissement). */
public record SearchResultDto(
        List<ListingCardDto> items,
        int page,
        int size,
        long total,
        String relaxed) {
}
