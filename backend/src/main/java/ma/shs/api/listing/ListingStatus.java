package ma.shs.api.listing;

public enum ListingStatus {
	DRAFT, UNDER_REVIEW, PUBLISHED, ON_HOLD, SUSPENDED;

    public boolean canTransitionTo(ListingStatus next) {
        return switch (this) {
            case DRAFT -> next == UNDER_REVIEW;
            case UNDER_REVIEW -> next == PUBLISHED || next == ON_HOLD;
            case ON_HOLD -> next == UNDER_REVIEW;
            // PUBLISHED -> PUBLISHED : modification avec re-contrôle, l'annonce reste « Publiée ».
            case PUBLISHED -> next == PUBLISHED || next == SUSPENDED;
            case SUSPENDED -> next == UNDER_REVIEW;
        };
    }

    /** Le propriétaire modifie sauf pendant le contrôle. */
    public boolean isEditableByOwner() {
        return this != UNDER_REVIEW;
    }

    /** Suppression possible depuis DRAFT et PUBLISHED seulement (docs/06). */
    public boolean isDeletableByOwner() {
        return this == DRAFT || this == PUBLISHED;
    }
}
