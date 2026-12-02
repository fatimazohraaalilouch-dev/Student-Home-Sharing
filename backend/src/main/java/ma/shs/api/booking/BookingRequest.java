package ma.shs.api.booking;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Corps de POST /listings/{id}/bookings (schéma BookingRequest de openapi.yaml). */
public record BookingRequest(
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @Size(max = 1000) String message) {
}