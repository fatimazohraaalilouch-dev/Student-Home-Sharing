package ma.shs.api.copilot;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import org.springframework.stereotype.Service;

@Service
public class CopilotPublicResponseValidator {

    private static final Set<String> REPLY_REQUIRED = Set.of("text", "certainty", "disclaimer");
    private static final Set<String> REPLY_ALLOWED = Set.of("text", "certainty", "disclaimer", "listings");
    private static final Set<String> ADVICE_REQUIRED =
            Set.of("summary", "certainty", "suggestedReply", "disclaimer");
    private static final Set<String> ADVICE_ALLOWED =
            Set.of("summary", "attentionPoints", "certainty", "suggestedReply", "options", "disclaimer");
    private static final Set<String> CERTAINTIES = Set.of("LOW", "MEDIUM", "HIGH");
    private static final String REQUIRED_DISCLAIMER_TEXT = "Copilot peut se tromper";
    private static final Set<String> LISTING_TYPES = Set.of("ROOM", "STUDIO", "APARTMENT", "SHARED_ROOM");
    private static final Set<String> LISTING_STATUSES = Set.of(
            "DRAFT", "UNDER_REVIEW", "PUBLISHED", "ON_HOLD", "SUSPENDED");
    private static final Set<String> PROOF_STATUSES = Set.of("PENDING", "VERIFIED", "TO_COMPLETE", "INCONSISTENT");
    private static final Set<String> RISK_LEVELS = CERTAINTIES;
    private static final Set<String> LISTING_CARD_FIELDS = Set.of(
            "id", "title", "type", "priceMonthly", "city", "distanceKm", "coverUrl", "status",
            "proofStatus", "riskLevel", "compatibilityPercent", "rank", "ratingAvg", "reviewCount",
            "latitude", "longitude");
    private final Validator beanValidator;

    public CopilotPublicResponseValidator(Validator beanValidator) {
        this.beanValidator = beanValidator;
    }

    public Object validateFinalResult(Operation operation, Map<String, Object> result) {
        if (operation == null || result == null) {
            throw invalidResponse();
        }
        return switch (operation) {
            case CHAT, COMPARE, RELIABILITY -> validateReply(result);
            case ADVICE -> validateAdvice(result);
        };
    }

    private CopilotReplyDto validateReply(Map<String, Object> result) {
        requireProperties(result, REPLY_REQUIRED, REPLY_ALLOWED);
        CopilotReplyDto response = new CopilotReplyDto(
                requiredString(result, "text"),
                result.containsKey("listings") ? listingCards(result.get("listings")) : null,
                certainty(result),
                requiredDisclaimer(result));
        validateBean(response);
        return response;
    }

    private CopilotAdviceDto validateAdvice(Map<String, Object> result) {
        requireProperties(result, ADVICE_REQUIRED, ADVICE_ALLOWED);
        CopilotAdviceDto response = new CopilotAdviceDto(
                requiredString(result, "summary"),
                result.containsKey("attentionPoints") ? stringList(result.get("attentionPoints")) : null,
                certainty(result),
                requiredString(result, "suggestedReply"),
                result.containsKey("options") ? stringList(result.get("options")) : null,
                requiredDisclaimer(result));
        validateBean(response);
        return response;
    }

    private static void requireProperties(Map<String, Object> result, Set<String> required, Set<String> allowed) {
        if (!hasOnlyStringKeys(result)
                || !result.keySet().containsAll(required)
                || !allowed.containsAll(result.keySet())) {
            throw invalidResponse();
        }
    }

    private static String requiredString(Map<String, Object> result, String property) {
        Object value = result.get(property);
        if (!(value instanceof String string)) {
            throw invalidResponse();
        }
        return string;
    }

    private static String certainty(Map<String, Object> result) {
        String certainty = requiredString(result, "certainty");
        if (!CERTAINTIES.contains(certainty)) {
            throw invalidResponse();
        }
        return certainty;
    }

    private static String requiredDisclaimer(Map<String, Object> result) {
        String disclaimer = requiredString(result, "disclaimer");
        if (!disclaimer.contains(REQUIRED_DISCLAIMER_TEXT)) {
            throw invalidResponse();
        }
        return disclaimer;
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> values)) {
            throw invalidResponse();
        }
        List<String> strings = new ArrayList<>(values.size());
        for (Object item : values) {
            if (!(item instanceof String string)) {
                throw invalidResponse();
            }
            strings.add(string);
        }
        return List.copyOf(strings);
    }

    private static List<CopilotListingCardDto> listingCards(Object value) {
        if (!(value instanceof List<?> values)) {
            throw invalidResponse();
        }
        List<CopilotListingCardDto> cards = new ArrayList<>(values.size());
        for (Object item : values) {
            cards.add(listingCard(item));
        }
        return List.copyOf(cards);
    }

    private static CopilotListingCardDto listingCard(Object value) {
        if (!(value instanceof Map<?, ?> card) || !hasOnlyStringKeys(card)
                || !LISTING_CARD_FIELDS.containsAll(card.keySet())) {
            throw invalidResponse();
        }
        return new CopilotListingCardDto(
                optionalUuid(card, "id"),
                optionalString(card, "title", false),
                optionalEnum(card, "type", LISTING_TYPES),
                optionalDecimal(card, "priceMonthly", false),
                optionalString(card, "city", false),
                optionalDecimal(card, "distanceKm", true),
                optionalString(card, "coverUrl", true),
                optionalEnum(card, "status", LISTING_STATUSES),
                optionalEnum(card, "proofStatus", PROOF_STATUSES, true),
                optionalEnum(card, "riskLevel", RISK_LEVELS, true),
                optionalInteger(card, "compatibilityPercent", 0, 100),
                optionalInteger(card, "rank", null, null),
                optionalDecimal(card, "ratingAvg", false),
                optionalInteger(card, "reviewCount", null, null),
                optionalDecimal(card, "latitude", true),
                optionalDecimal(card, "longitude", true));
    }

    private static UUID optionalUuid(Map<?, ?> object, String property) {
        String value = optionalString(object, property, false);
        if (value == null) {
            return null;
        }
        try {
            UUID uuid = UUID.fromString(value);
            if (!uuid.toString().equalsIgnoreCase(value)) {
                throw invalidResponse();
            }
            return uuid;
        } catch (IllegalArgumentException exception) {
            throw invalidResponse();
        }
    }

    private static String optionalString(Map<?, ?> object, String property, boolean nullable) {
        if (!object.containsKey(property)) {
            return null;
        }
        Object value = object.get(property);
        if (value == null && nullable) {
            return null;
        }
        if (!(value instanceof String string)) {
            throw invalidResponse();
        }
        return string;
    }

    private static String optionalEnum(Map<?, ?> object, String property, Set<String> allowed) {
        return optionalEnum(object, property, allowed, false);
    }

    private static String optionalEnum(Map<?, ?> object, String property, Set<String> allowed, boolean nullable) {
        String value = optionalString(object, property, nullable);
        if (value != null && !allowed.contains(value)) {
            throw invalidResponse();
        }
        return value;
    }

    private static BigDecimal optionalDecimal(Map<?, ?> object, String property, boolean nullable) {
        if (!object.containsKey(property)) {
            return null;
        }
        Object value = object.get(property);
        if (value == null && nullable) {
            return null;
        }
        if (!(value instanceof Number number)) {
            throw invalidResponse();
        }
        try {
            return new BigDecimal(number.toString());
        } catch (NumberFormatException exception) {
            throw invalidResponse();
        }
    }

    private static Integer optionalInteger(Map<?, ?> object, String property, Integer minimum, Integer maximum) {
        if (!object.containsKey(property)) {
            return null;
        }
        Object value = object.get(property);
        if (!(value instanceof Number number)) {
            throw invalidResponse();
        }
        try {
            int integer = new BigDecimal(number.toString()).intValueExact();
            if ((minimum != null && integer < minimum) || (maximum != null && integer > maximum)) {
                throw invalidResponse();
            }
            return integer;
        } catch (ArithmeticException | NumberFormatException exception) {
            throw invalidResponse();
        }
    }

    private static boolean hasOnlyStringKeys(Map<?, ?> map) {
        return map.keySet().stream().allMatch(String.class::isInstance);
    }

    private <T> void validateBean(T response) {
        Set<ConstraintViolation<T>> violations = beanValidator.validate(response);
        if (!violations.isEmpty()) {
            throw invalidResponse();
        }
    }

    private static ApiException invalidResponse() {
        return ApiException.validation("result", "Réponse Copilot invalide");
    }
}