package ma.shs.api.listing;

import java.math.BigDecimal;
import java.util.UUID;

/** Schéma ListingCard de docs/openapi.yaml. */
public record ListingCardDto(
        UUID id,
        String title,
        String type,
        BigDecimal priceMonthly,
        String city,
        BigDecimal distanceKm,
        String coverUrl,
        String status,
        String proofStatus,
        String riskLevel,
        int compatibilityPercent,
        int rank,
        BigDecimal ratingAvg,
        int reviewCount) {
}
