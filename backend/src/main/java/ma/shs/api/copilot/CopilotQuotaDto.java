package ma.shs.api.copilot;

import java.time.OffsetDateTime;

public record CopilotQuotaDto(int remaining, OffsetDateTime windowResetAt) {
}