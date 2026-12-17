package ma.shs.api.messaging;

/**
 * Signaux d'alerte d'un message (schéma MessageFlag de docs/openapi.yaml). Calculés par des règles explicites,
 * jamais par un LLM. Un signal est une alerte à vérifier, pas une conclusion sur la personne ou l'annonce.
 */
public enum MessageFlag {
    /** Demande d'argent (acompte, avance, caution…) alors qu'aucune réservation n'est acceptée. */
    DEPOSIT_BEFORE_VISIT,
    /** Paiement proposé en dehors de l'application (mandat, espèces, PayPal, RIB…). */
    PAYMENT_OFF_PLATFORM,
    /** Urgence ou pression pour décider vite. */
    PRESSURE,
    /** Loyer annoncé dans le message différent du prix de l'annonce. */
    PRICE_CHANGE
}
