package ma.shs.api.copilot;

import java.time.OffsetDateTime;

public record CopilotConsentDto(CopilotScope scope, OffsetDateTime grantedAt, OffsetDateTime revokedAt) {
}