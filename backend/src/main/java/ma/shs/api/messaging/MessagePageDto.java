package ma.shs.api.messaging;

import java.util.List;

/** Page de messages, triée du plus récent au plus ancien. */
public record MessagePageDto(List<MessageDto> items, String nextCursor) {
}