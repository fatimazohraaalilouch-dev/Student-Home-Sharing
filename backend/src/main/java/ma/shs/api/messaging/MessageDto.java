package ma.shs.api.messaging;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Schéma Message de docs/openapi.yaml. */
public record MessageDto(
        UUID id,
        UUID senderId,
        String content,
        OffsetDateTime sentAt,
        OffsetDateTime readAt,
        List<String> riskFlags) {
}