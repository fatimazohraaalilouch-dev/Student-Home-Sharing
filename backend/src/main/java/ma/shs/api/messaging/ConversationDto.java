package ma.shs.api.messaging;

import java.time.OffsetDateTime;
import java.util.UUID;
import ma.shs.api.listing.ListingCardDto;

/** Schéma Conversation de docs/openapi.yaml. */
public record ConversationDto(
        UUID id,
        ListingCardDto listing,
        OffsetDateTime lastMessageAt,
        int unreadCount,
        Integer typicalReplyHours) {
}