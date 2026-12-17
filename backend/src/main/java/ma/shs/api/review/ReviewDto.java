package ma.shs.api.review;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Schéma Review de openapi.yaml. L'auteur n'apparaît que sous la forme « Prénom N. ». */
public record ReviewDto(UUID id, int rating, String comment, String authorName, OffsetDateTime createdAt) {
}
