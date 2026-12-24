package ma.shs.api.copilot;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CopilotListingCardDto(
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
        Integer compatibilityPercent,
        Integer rank,
        BigDecimal ratingAvg,
        Integer reviewCount,
        BigDecimal latitude,
        BigDecimal longitude) {
}