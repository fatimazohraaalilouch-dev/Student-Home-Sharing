package ma.shs.api.listing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Schéma ListingDetail de docs/openapi.yaml vu par le propriétaire : il voit sa propre adresse,
 * ses coordonnées et son étape de brouillon. distanceKm, compatibilityPercent et rank n'ont pas
 * de sens ici : ils valent null.
 */
public record OwnerListingDto(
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
        int reviewCount,
        String description,
        Boolean chargesIncluded,
        BigDecimal depositAmount,
        LocalDate availableFrom,
        BigDecimal surfaceM2,
        Integer bedrooms,
        Boolean furnished,
        List<String> amenities,
        List<PhotoDto> photos,
        String addressText,
        BigDecimal latitude,
        BigDecimal longitude,
        int draftStep) {

    OwnerListingDto withDetails(List<String> amenities, List<PhotoDto> photos) {
        return new OwnerListingDto(id, title, type, priceMonthly, city, distanceKm, coverUrl, status,
                proofStatus, riskLevel, compatibilityPercent, rank, ratingAvg, reviewCount, description,
                chargesIncluded, depositAmount, availableFrom, surfaceM2, bedrooms, furnished,
                amenities, photos, addressText, latitude, longitude, draftStep);
    }
}