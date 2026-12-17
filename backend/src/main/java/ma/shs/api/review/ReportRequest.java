package ma.shs.api.review;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Corps de POST /listings/{id}/reports (schéma ReportRequest de openapi.yaml). */
public record ReportRequest(@NotNull ReportReason reason, @Size(max = 1000) String details) {
}
