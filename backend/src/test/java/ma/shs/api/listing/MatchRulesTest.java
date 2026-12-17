package ma.shs.api.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Règles de risque et d'assouplissement (S3-B1), sans base de données. */
class MatchRulesTest {

    @Test
    void risqueFaibleOuInconnu_facteur1() {
        assertEquals(80, MatchRules.adjust(80, "LOW"));
        assertEquals(80, MatchRules.adjust(80, null));
    }

    @Test
    void risqueMoyen_facteur0Virgule9_arrondiAuPlusProche() {
        assertEquals(72, MatchRules.adjust(80, "MEDIUM"));
        assertEquals(86, MatchRules.adjust(95, "MEDIUM")); // 85,5 arrondi à 86
        assertEquals(0, MatchRules.adjust(0, "MEDIUM"));
    }

    @Test
    void risqueEleve_scoreNul() {
        assertEquals(0, MatchRules.adjust(90, "HIGH"));
    }

    @Test
    void scoreAjuste_resteEntre0Et100() {
        assertEquals(100, MatchRules.adjust(100, "LOW"));
        assertEquals(90, MatchRules.adjust(100, "MEDIUM"));
    }

    @Test
    void budgetAssoupli_plus10Pourcent() {
        assertEquals(0, new BigDecimal("2200.00").compareTo(MatchRules.relaxedBudget(new BigDecimal("2000"))));
        assertEquals(0, new BigDecimal("1100.00").compareTo(MatchRules.relaxedBudget(new BigDecimal("1000"))));
    }

    @Test
    void distanceAssouplie_plus50Pourcent() {
        assertEquals(0, new BigDecimal("4.50").compareTo(MatchRules.relaxedDistance(new BigDecimal("3"))));
        assertEquals(0, new BigDecimal("0.75").compareTo(MatchRules.relaxedDistance(new BigDecimal("0.5"))));
    }

    @Test
    void sansCritere_rienAAssouplir() {
        assertNull(MatchRules.relaxedBudget(null));
        assertNull(MatchRules.relaxedDistance(null));
    }
}
