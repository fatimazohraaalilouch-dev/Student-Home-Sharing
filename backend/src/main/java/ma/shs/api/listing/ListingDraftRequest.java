package ma.shs.api.listing;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Schéma ListingDraft de docs/openapi.yaml. Tous les champs sont facultatifs : un champ absent
 * (ou null) n'est pas modifié. Le statut n'est volontairement pas dans ce corps.
 */
public record ListingDraftRequest(
        @Size(max = 120) String title,
        @Size(max = 4000) String description,
        @Pattern(regexp = "ROOM|STUDIO|APARTMENT|SHARED_ROOM", message = "type inconnu") String type,
        @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal priceMonthly,
        Boolean chargesIncluded,
        @DecimalMin("0.0") @Digits(integer = 8, fraction = 2) BigDecimal depositAmount,
        LocalDate availableFrom,
        @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 4, fraction = 2) BigDecimal surfaceM2,
        @Min(0) @Max(20) Integer bedrooms,
        Boolean furnished,
        List<String> amenities,
        @Size(max = 255) String addressText,
        @Size(max = 100) String city,
        @DecimalMin("-90.0") @DecimalMax("90.0") BigDecimal latitude,
        @DecimalMin("-180.0") @DecimalMax("180.0") BigDecimal longitude,
        @Min(1) @Max(6) Integer draftStep) {
}