package ma.shs.api.booking;

import java.math.BigDecimal;
import java.util.UUID;

/** Résumé de l'annonce inclus dans une réservation (sous-ensemble de ListingCard). */
public record BookingListingDto(
        UUID id,
        String title,
        String type,
        BigDecimal priceMonthly,
        String city,
        String coverUrl,
        String status) {
}