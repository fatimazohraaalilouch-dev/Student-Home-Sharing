package ma.shs.api.booking;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Réponse Booking de docs/openapi.yaml. */
public record BookingDto(
        UUID id,
        String reference,
        BookingListingDto listing,
        LocalDate startDate,
        LocalDate endDate,
        String message,
        BookingStatus status,
        BigDecimal monthlyPrice,
        BigDecimal serviceFee,
        BigDecimal totalEstimated,
        boolean canReview,
        OffsetDateTime createdAt) {
}