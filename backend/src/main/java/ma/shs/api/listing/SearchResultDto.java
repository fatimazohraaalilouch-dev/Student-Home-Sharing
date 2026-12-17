package ma.shs.api.listing;

import java.util.List;

/** Schéma SearchResult de docs/openapi.yaml. {@code relaxed} : BUDGET ou DISTANCE si un critère a été assoupli, sinon null. */
public record SearchResultDto(
        List<ListingCardDto> items,
        int page,
        int size,
        long total,
        String relaxed) {
}
