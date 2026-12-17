package ma.shs.api.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** Règle de statut de l'annonce après vérification (docs/06, docs/11, décision 46). */
class ProofRulesTest {

    @Test
    void premiereVerification_verifiedEtRisqueFaibleOuMoyen_publie() {
        assertEquals(ListingStatus.PUBLISHED, ProofRules.nextListingStatus(ListingStatus.UNDER_REVIEW, "VERIFIED", "LOW"));
        assertEquals(ListingStatus.PUBLISHED, ProofRules.nextListingStatus(ListingStatus.UNDER_REVIEW, "VERIFIED", "MEDIUM"));
    }

    @Test
    void premiereVerification_risqueEleve_ouDocumentAComplete_ouIncoherent_metEnAttente() {
        assertEquals(ListingStatus.ON_HOLD, ProofRules.nextListingStatus(ListingStatus.UNDER_REVIEW, "VERIFIED", "HIGH"));
        assertEquals(ListingStatus.ON_HOLD, ProofRules.nextListingStatus(ListingStatus.UNDER_REVIEW, "TO_COMPLETE", "LOW"));
        assertEquals(ListingStatus.ON_HOLD, ProofRules.nextListingStatus(ListingStatus.UNDER_REVIEW, "INCONSISTENT", "LOW"));
    }

    @Test
    void annoncePubliee_nEstSuspendueQueSiIncoherentOuRisqueEleve() {
        assertNull(ProofRules.nextListingStatus(ListingStatus.PUBLISHED, "VERIFIED", "LOW"));
        assertNull(ProofRules.nextListingStatus(ListingStatus.PUBLISHED, "TO_COMPLETE", "MEDIUM"));
        assertEquals(ListingStatus.SUSPENDED, ProofRules.nextListingStatus(ListingStatus.PUBLISHED, "INCONSISTENT", "LOW"));
        assertEquals(ListingStatus.SUSPENDED, ProofRules.nextListingStatus(ListingStatus.PUBLISHED, "VERIFIED", "HIGH"));
    }

    @Test
    void autresStatuts_neChangentPas() {
        for (ListingStatus s : new ListingStatus[] {ListingStatus.DRAFT, ListingStatus.ON_HOLD, ListingStatus.SUSPENDED}) {
            assertNull(ProofRules.nextListingStatus(s, "VERIFIED", "LOW"));
        }
    }
}
