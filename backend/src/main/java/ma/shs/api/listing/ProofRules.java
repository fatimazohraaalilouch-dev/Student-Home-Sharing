package ma.shs.api.listing;

/**
 * Règle de statut de l'annonce après le résultat de la vérification (docs/06 et docs/11,
 * décision 46 de docs/DECISIONS.md). Classe pure : aucun accès à la base.
 */
final class ProofRules {

    private ProofRules() {
    }

    /**
     * @param current     statut actuel de l'annonce
     * @param proofStatus VERIFIED, TO_COMPLETE ou INCONSISTENT (résultat du service intelligence)
     * @param riskLevel   LOW, MEDIUM ou HIGH
     * @return le nouveau statut, ou null si l'annonce ne change pas
     */
    static ListingStatus nextListingStatus(ListingStatus current, String proofStatus, String riskLevel) {
        boolean verified = "VERIFIED".equals(proofStatus);
        boolean riskHigh = "HIGH".equals(riskLevel);
        return switch (current) {
            // Première vérification : seul un justificatif VERIFIED et un risque faible ou moyen publient.
            case UNDER_REVIEW -> verified && !riskHigh ? ListingStatus.PUBLISHED : ListingStatus.ON_HOLD;
            // Nouveau dépôt sur une annonce déjà publiée : elle n'est retirée que si le document est
            // incohérent ou si le risque est élevé. « À compléter » la laisse en ligne (le propriétaire
            // peut redéposer).
            case PUBLISHED -> "INCONSISTENT".equals(proofStatus) || riskHigh ? ListingStatus.SUSPENDED : null;
            default -> null;
        };
    }
}
