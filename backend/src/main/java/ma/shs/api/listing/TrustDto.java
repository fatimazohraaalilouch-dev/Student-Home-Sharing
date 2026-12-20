package ma.shs.api.listing;

import java.time.Instant;
import java.util.List;

/**
 * Schéma Trust de docs/openapi.yaml : indice de risque (0 à 100), niveau LOW/MEDIUM/HIGH, contrôles
 * réussis et points d'attention. Un signal de vigilance, jamais une accusation ni une garantie.
 */
public record TrustDto(int riskScore, String level, List<String> passedChecks, List<String> attentionPoints,
                       Instant computedAt) {
}
