package ma.shs.api.listing;

import static ma.shs.api.listing.ListingStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ListingStatusTest {

    @Test
    void transitionsAutoriseesDeDocs06() {
        assertTrue(DRAFT.canTransitionTo(UNDER_REVIEW));
        assertTrue(UNDER_REVIEW.canTransitionTo(PUBLISHED));
        assertTrue(UNDER_REVIEW.canTransitionTo(ON_HOLD));
        assertTrue(ON_HOLD.canTransitionTo(UNDER_REVIEW));
        assertTrue(PUBLISHED.canTransitionTo(SUSPENDED));
        assertTrue(PUBLISHED.canTransitionTo(PUBLISHED));
        assertTrue(SUSPENDED.canTransitionTo(UNDER_REVIEW));
    }

    @Test
    void transitionsInterdites() {
        assertFalse(DRAFT.canTransitionTo(PUBLISHED));
        assertFalse(DRAFT.canTransitionTo(ON_HOLD));
        assertFalse(UNDER_REVIEW.canTransitionTo(DRAFT));
        assertFalse(PUBLISHED.canTransitionTo(UNDER_REVIEW));
        assertFalse(PUBLISHED.canTransitionTo(DRAFT));
        assertFalse(ON_HOLD.canTransitionTo(PUBLISHED));
        assertFalse(SUSPENDED.canTransitionTo(PUBLISHED));
    }

    @Test
    void exactementSeptTransitionsExistent() {
        int count = 0;
        for (ListingStatus from : values()) {
            for (ListingStatus to : values()) {
                if (from.canTransitionTo(to)) {
                    count++;
                }
            }
        }
        assertEquals(7, count);
    }
}