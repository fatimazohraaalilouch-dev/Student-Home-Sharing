package ma.shs.app.ui.owner.publish

import ma.shs.app.ui.profile.ListingType
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PublishRulesTest {
    @Test fun info_requires_title_description_type() {
        assertFalse(PublishRules.info(PublishDraft()))
        assertTrue(PublishRules.info(PublishDraft(title = "a", description = "b", type = ListingType.ROOM)))
    }
    @Test fun price_requires_positive_rent_and_date() {
        assertFalse(PublishRules.price(PublishDraft(price = "0", availableFrom = LocalDate.now())))
        assertFalse(PublishRules.price(PublishDraft(price = "1800")))
        assertTrue(PublishRules.price(PublishDraft(price = "1800", availableFrom = LocalDate.now())))
    }
    @Test fun location_requires_position() {
        assertFalse(PublishRules.location(PublishDraft(addressText = "x", city = "y")))
        assertTrue(PublishRules.location(PublishDraft(addressText = "x", city = "y", latitude = 1.0, longitude = 2.0)))
    }
}