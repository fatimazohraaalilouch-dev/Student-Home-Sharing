package ma.shs.api.listing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Schéma ListingDetail de docs/openapi.yaml : les champs d'une carte, plus le détail.
 * {@code rank} n'a pas de sens hors d'une liste : il vaut null. L'adresse exacte n'est pas exposée.
 */
public record ListingDetailDto(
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
        Integer rank,
        BigDecimal ratingAvg,
        int reviewCount,
        String description,
        Boolean chargesIncluded,
        BigDecimal depositAmount,
        LocalDate availableFrom,
        BigDecimal surfaceM2,
        Integer bedrooms,
        Boolean furnished,
        List<String> amenities,
        List<PhotoDto> photos) {
}
