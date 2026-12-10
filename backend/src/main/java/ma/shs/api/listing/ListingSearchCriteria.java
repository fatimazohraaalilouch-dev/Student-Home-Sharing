package ma.shs.api.listing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Paramètres de GET /listings/search, tels que reçus (validés par {@link ListingSearchService}). */
public record ListingSearchCriteria(
        BigDecimal budgetMin,
        BigDecimal budgetMax,
        BigDecimal maxDistanceKm,
        List<String> types,
        List<String> amenities,
        Boolean furnished,
        LocalDate availableFrom,
        String sort,
        String bbox,
        int page,
        int size) {
}
