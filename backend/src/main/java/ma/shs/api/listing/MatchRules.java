package ma.shs.api.listing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Règles simples, sans base de données, autour du classement (S3-B1) : effet du risque sur le score
 * et assouplissement des critères quand il n'y a aucun résultat.
 */
final class MatchRules {

    /** Facteur appliqué au score selon le dernier niveau de risque (docs/12-seq-recherche-classement.mmd). */
    static final double MEDIUM_RISK_FACTOR = 0.9;

    /** Budget maximum assoupli de 10 %. */
    static final BigDecimal BUDGET_RELAXATION = new BigDecimal("1.10");

    /** Distance maximum assouplie de 50 %. */
    static final BigDecimal DISTANCE_RELAXATION = new BigDecimal("1.50");

    private MatchRules() {
    }

    /** 1,0 pour un risque faible ou inconnu, 0,9 pour moyen, 0 pour élevé (une annonce HIGH n'a pas de bon score). */
    static double riskFactor(String riskLevel) {
        if (riskLevel == null) {
            return 1.0;
        }
        return switch (riskLevel) {
            case "MEDIUM" -> MEDIUM_RISK_FACTOR;
            case "HIGH" -> 0.0;
            default -> 1.0;
        };
    }

    /** Score entier après application du facteur de risque. */
    static int adjust(int percent, String riskLevel) {
        long adjusted = Math.round(percent * riskFactor(riskLevel));
        return (int) Math.max(0, Math.min(100, adjusted));
    }

    /** Budget maximum + 10 %, ou null s'il n'y a pas de budget maximum à assouplir. */
    static BigDecimal relaxedBudget(BigDecimal budgetMax) {
        return budgetMax == null ? null : budgetMax.multiply(BUDGET_RELAXATION).setScale(2, RoundingMode.HALF_UP);
    }

    /** Distance maximum + 50 %, ou null s'il n'y a pas de distance maximum à assouplir. */
    static BigDecimal relaxedDistance(BigDecimal maxDistanceKm) {
        return maxDistanceKm == null ? null
                : maxDistanceKm.multiply(DISTANCE_RELAXATION).setScale(2, RoundingMode.HALF_UP);
    }
}
