package ma.shs.api.review;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ReviewRulesTest {

    @Test
    void prenomEtInitialeDuDernierMot() {
        assertEquals("Mohamed B.", ReviewRules.authorName("Mohamed Boukechouch"));
        assertEquals("Fatima A.", ReviewRules.authorName("Fatima Zohra Aalilouch"));
    }

    @Test
    void initialeEnMajuscule_etEspacesIgnores() {
        assertEquals("Ali E.", ReviewRules.authorName("  Ali   elyousfi "));
    }

    @Test
    void unSeulMot_gardeTelQuel() {
        assertEquals("Fatima", ReviewRules.authorName("Fatima"));
    }

    @Test
    void nomVide_ouNul_donneUtilisateur() {
        assertEquals("Utilisateur", ReviewRules.authorName("  "));
        assertEquals("Utilisateur", ReviewRules.authorName(null));
    }

    @Test
    void nomArabe_initialeLisible() {
        assertEquals("محمد ب.", ReviewRules.authorName("محمد بوكشوش"));
    }
}
