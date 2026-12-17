package ma.shs.api.review;

/** Règles pures des avis, sans base de données (testées dans ReviewRulesTest). */
final class ReviewRules {

    private ReviewRules() {
    }

    /**
     * Nom public d'un auteur : prénom et initiale du dernier mot (« Fatima Zohra Aalilouch » donne
     * « Fatima A. »). Un seul mot est gardé tel quel, un nom vide donne « Utilisateur ».
     * Le nom complet et l'e-mail ne sortent jamais de l'API.
     */
    static String authorName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "Utilisateur";
        }
        String[] words = fullName.trim().split("\\s+");
        if (words.length == 1) {
            return words[0];
        }
        String last = words[words.length - 1];
        return words[0] + " " + last.substring(0, last.offsetByCodePoints(0, 1)).toUpperCase() + ".";
    }
}
