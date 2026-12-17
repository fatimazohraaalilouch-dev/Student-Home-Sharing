package ma.shs.api.listing;

import java.time.Instant;

/**
 * components/schemas/ProofStatus de docs/openapi.yaml. Ne contient JAMAIS file_ref, file_hash ni le
 * texte extrait du document.
 */
public record ProofStatusDto(String status, String reason, Instant submittedAt, Instant verifiedAt) {
}
