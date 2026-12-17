package ma.shs.api.listing;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/** Corps de PUT /me/listings/{id}/photos/order : la première photo devient la couverture. */
public record PhotoOrderRequest(@NotNull List<UUID> photoIds) {
}