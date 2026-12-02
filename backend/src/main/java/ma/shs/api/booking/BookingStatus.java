package ma.shs.api.booking;

/** Statuts d'une réservation et transitions autorisées (docs/08-etat-reservation.mmd). */
public enum BookingStatus {
    REQUESTED, ACCEPTED, REFUSED, CANCELLED, COMPLETED;

    public boolean canTransitionTo(BookingStatus next) {
        return switch (this) {
            case REQUESTED -> next == ACCEPTED || next == REFUSED || next == CANCELLED;
            case ACCEPTED -> next == CANCELLED || next == COMPLETED;
            case REFUSED, CANCELLED, COMPLETED -> false;
        };
    }
}