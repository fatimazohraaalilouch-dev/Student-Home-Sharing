package ma.shs.api.copilot;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import ma.shs.api.common.ApiException;
import ma.shs.api.common.CurrentUser;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.ToolCall;
import ma.shs.api.copilot.CopilotProtocol.ToolName;
import ma.shs.api.listing.ListingCardDto;
import ma.shs.api.listing.ListingDetailDto;
import ma.shs.api.listing.ListingDetailService;
import ma.shs.api.listing.ListingSearchCriteria;
import ma.shs.api.listing.ListingSearchService;
import ma.shs.api.listing.SearchResultDto;
import ma.shs.api.listing.TrustDto;
import ma.shs.api.listing.TrustService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

@Service
public class CopilotToolDispatcher {

    private static final String ROLE_USER = "ROLE_USER";
    private static final String DEFAULT_SORT = "COMPATIBILITY";
    private static final Set<String> SEARCH_FIELDS = Set.of(
            "budgetMin", "budgetMax", "maxDistanceKm", "type", "amenities", "furnished", "availableFrom", "sort");
    private static final Set<String> LISTING_TYPES = Set.of("ROOM", "STUDIO", "APARTMENT", "SHARED_ROOM");
    private static final Set<String> AMENITIES =
            Set.of("WIFI", "HOT_WATER", "KITCHEN", "WASHER", "DESK", "AIR_CONDITIONING");
    private static final Set<String> SORTS = Set.of("COMPATIBILITY", "PRICE", "DISTANCE");
    private static final Set<String> RELIABILITY_LEVELS = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> RELAXED_REASONS = Set.of("BUDGET", "DISTANCE");
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final ListingSearchService listingSearchService;
    private final ListingDetailService listingDetailService;
    private final TrustService trustService;

    public CopilotToolDispatcher(
            ListingSearchService listingSearchService,
            ListingDetailService listingDetailService,
            TrustService trustService) {
        this.listingSearchService = listingSearchService;
        this.listingDetailService = listingDetailService;
        this.trustService = trustService;
    }

    public CopilotOrchestrator.ToolCallHandler handlerFor(
            Authentication authentication,
            Operation operation,
            List<UUID> publicCompareListingIds) {
        UUID authenticatedUserId = authenticatedUserId(authentication);
        if (operation == null) {
            throw invalid("operation");
        }

        List<UUID> immutableCompareListingIds = null;
        if (operation == Operation.COMPARE) {
            immutableCompareListingIds = validatePublicCompareListingIds(publicCompareListingIds);
        } else if (publicCompareListingIds != null && !publicCompareListingIds.isEmpty()) {
            throw invalid("listingIds");
        }

        List<UUID> expectedIds = immutableCompareListingIds;
        return toolCall -> dispatch(authenticatedUserId, operation, expectedIds, toolCall);
    }

    private Map<String, Object> dispatch(
            UUID authenticatedUserId,
            Operation operation,
            List<UUID> publicCompareListingIds,
            ToolCall toolCall) {
        if (toolCall == null || toolCall.callId() == null || toolCall.name() == null || toolCall.arguments() == null) {
            throw invalid("toolCall");
        }
        if (!isAllowed(operation, toolCall.name())) {
            throw ApiException.validation("toolCall", "Outil non autorisé pour cette opération");
        }

        return switch (toolCall.name()) {
            case SEARCH_LISTINGS -> searchListings(authenticatedUserId, toolCall.arguments());
            case GET_LISTING -> getListing(authenticatedUserId, toolCall.arguments());
            case GET_RELIABILITY -> getReliability(toolCall.arguments());
            case COMPARE_LISTINGS -> compareListings(authenticatedUserId, publicCompareListingIds, toolCall.arguments());
        };
    }

    private Map<String, Object> searchListings(UUID authenticatedUserId, Map<String, Object> arguments) {
        requireArguments(arguments, SEARCH_FIELDS, Set.of());
        BigDecimal budgetMin = optionalDecimal(arguments, "budgetMin");
        BigDecimal budgetMax = optionalDecimal(arguments, "budgetMax");
        BigDecimal maxDistanceKm = optionalDecimal(arguments, "maxDistanceKm");
        if (budgetMin != null && budgetMin.signum() < 0) {
            throw invalid("budgetMin");
        }
        if (budgetMax != null && budgetMax.signum() < 0) {
            throw invalid("budgetMax");
        }
        if (budgetMin != null && budgetMax != null && budgetMin.compareTo(budgetMax) > 0) {
            throw invalid("budgetMin");
        }
        if (maxDistanceKm != null && maxDistanceKm.signum() <= 0) {
            throw invalid("maxDistanceKm");
        }

        List<String> types = optionalEnumList(arguments, "type", LISTING_TYPES);
        List<String> amenities = optionalEnumList(arguments, "amenities", AMENITIES);
        Boolean furnished = optionalBoolean(arguments, "furnished");
        LocalDate availableFrom = optionalDate(arguments, "availableFrom");
        String sort = arguments.containsKey("sort")
                ? requiredEnum(arguments.get("sort"), "sort", SORTS)
                : DEFAULT_SORT;

        ListingSearchCriteria criteria = new ListingSearchCriteria(
                budgetMin, budgetMax, maxDistanceKm, types, amenities, furnished, availableFrom,
                sort, null, 0, 20);
        return searchProjection(listingSearchService.search(authenticatedUserId, criteria));
    }

    private Map<String, Object> getListing(UUID authenticatedUserId, Map<String, Object> arguments) {
        requireArguments(arguments, Set.of("listingId"), Set.of("listingId"));
        UUID listingId = requiredUuid(arguments.get("listingId"), "listingId");
        return listingProjection(listingDetailService.get(authenticatedUserId, listingId));
    }

    private Map<String, Object> getReliability(Map<String, Object> arguments) {
        requireArguments(arguments, Set.of("listingId"), Set.of("listingId"));
        UUID listingId = requiredUuid(arguments.get("listingId"), "listingId");
        return reliabilityProjection(trustService.forPublishedListing(listingId));
    }

    private Map<String, Object> compareListings(
            UUID authenticatedUserId,
            List<UUID> publicCompareListingIds,
            Map<String, Object> arguments) {
        requireArguments(arguments, Set.of("listingIds"), Set.of("listingIds"));
        List<UUID> requestedIds = requiredUuidList(arguments.get("listingIds"), "listingIds");
        if (publicCompareListingIds == null || !publicCompareListingIds.equals(requestedIds)) {
            throw invalid("listingIds");
        }

        List<Map<String, Object>> entries = new ArrayList<>(publicCompareListingIds.size());
        for (UUID listingId : publicCompareListingIds) {
            ListingDetailDto listing = listingDetailService.get(authenticatedUserId, listingId);
            if (listing == null || !listingId.equals(listing.id())) {
                throw invalidResult();
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("listingId", listingId);
            entry.put("values", comparisonValues(listing));
            entries.add(immutableMap(entry));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("entries", List.copyOf(entries));
        return immutableMap(result);
    }

    private static Map<String, Object> searchProjection(SearchResultDto result) {
        requireResult(result);
        List<Map<String, Object>> items = new ArrayList<>(result.items().size());
        for (ListingCardDto card : result.items()) {
            requireResult(card);
            requireType(card.type());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", requireResult(card.id()));
            item.put("title", requireResult(card.title()));
            item.put("type", card.type());
            item.put("priceMonthly", requireResult(card.priceMonthly()));
            item.put("city", requireResult(card.city()));
            item.put("distanceKm", card.distanceKm());
            items.add(immutableMap(item));
        }
        if (result.relaxed() != null && !RELAXED_REASONS.contains(result.relaxed())) {
            throw invalidResult();
        }
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("items", List.copyOf(items));
        projection.put("relaxed", result.relaxed());
        return immutableMap(projection);
    }

    private static Map<String, Object> listingProjection(ListingDetailDto listing) {
        requireResult(listing);
        requireType(listing.type());
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("title", requireResult(listing.title()));
        projection.put("type", listing.type());
        projection.put("priceMonthly", requireResult(listing.priceMonthly()));
        projection.put("city", requireResult(listing.city()));
        projection.put("availableFrom", requireResult(listing.availableFrom()));
        projection.put("chargesIncluded", listing.chargesIncluded());
        projection.put("depositAmount", listing.depositAmount());
        projection.put("surfaceM2", listing.surfaceM2());
        projection.put("bedrooms", listing.bedrooms());
        projection.put("furnished", listing.furnished());
        projection.put("amenities", validatedAmenities(listing.amenities()));
        return immutableMap(projection);
    }

    private static Map<String, Object> comparisonValues(ListingDetailDto listing) {
        requireResult(listing);
        if (listing.type() != null) {
            requireType(listing.type());
        }
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("type", listing.type());
        values.put("priceMonthly", listing.priceMonthly());
        values.put("city", listing.city());
        values.put("availableFrom", listing.availableFrom());
        values.put("chargesIncluded", listing.chargesIncluded());
        values.put("depositAmount", listing.depositAmount());
        values.put("surfaceM2", listing.surfaceM2());
        values.put("bedrooms", listing.bedrooms());
        values.put("furnished", listing.furnished());
        values.put("amenities", validatedAmenities(listing.amenities()));
        return immutableMap(values);
    }

    private static Map<String, Object> reliabilityProjection(TrustDto result) {
        requireResult(result);
        if (!RELIABILITY_LEVELS.contains(result.level())) {
            throw invalidResult();
        }
        Map<String, Object> projection = new LinkedHashMap<>();
        projection.put("riskScore", result.riskScore());
        projection.put("level", result.level());
        projection.put("passedChecks", validatedTextList(result.passedChecks()));
        projection.put("attentionPoints", validatedTextList(result.attentionPoints()));
        return immutableMap(projection);
    }

    private static List<String> validatedAmenities(List<String> values) {
        if (values == null) {
            throw invalidResult();
        }
        for (String value : values) {
            if (!AMENITIES.contains(value)) {
                throw invalidResult();
            }
        }
        return List.copyOf(values);
    }

    private static List<String> validatedTextList(List<String> values) {
        if (values == null) {
            throw invalidResult();
        }
        for (String value : values) {
            if (value == null) {
                throw invalidResult();
            }
        }
        return List.copyOf(values);
    }

    private static List<UUID> validatePublicCompareListingIds(List<UUID> listingIds) {
        if (listingIds == null || listingIds.size() != 3 || listingIds.stream().anyMatch(value -> value == null)
                || new HashSet<>(listingIds).size() != 3) {
            throw invalid("listingIds");
        }
        return List.copyOf(listingIds);
    }

    private static List<UUID> requiredUuidList(Object value, String field) {
        if (!(value instanceof List<?> values) || values.size() != 3) {
            throw invalid(field);
        }
        List<UUID> ids = new ArrayList<>(values.size());
        for (Object item : values) {
            ids.add(requiredUuid(item, field));
        }
        if (new HashSet<>(ids).size() != 3) {
            throw invalid(field);
        }
        return List.copyOf(ids);
    }

    private static UUID requiredUuid(Object value, String field) {
        if (!(value instanceof String text) || !UUID_FORMAT.matcher(text).matches()) {
            throw invalid(field);
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException exception) {
            throw invalid(field);
        }
    }

    private static void requireArguments(Map<String, Object> arguments, Set<String> allowed, Set<String> required) {
        if (arguments == null || !arguments.keySet().containsAll(required)) {
            throw invalid("arguments");
        }
        for (Object key : ((Map<?, ?>) arguments).keySet()) {
            if (!(key instanceof String name) || !allowed.contains(name)) {
                throw invalid("arguments");
            }
        }
    }

    private static BigDecimal optionalDecimal(Map<String, Object> arguments, String field) {
        if (!arguments.containsKey(field)) {
            return null;
        }
        Object value = arguments.get(field);
        if (!(value instanceof Number number)) {
            throw invalid(field);
        }
        if (number instanceof Double doubleValue && !Double.isFinite(doubleValue)
                || number instanceof Float floatValue && !Float.isFinite(floatValue)) {
            throw invalid(field);
        }
        try {
            if (number instanceof BigDecimal decimal) {
                return decimal;
            }
            if (number instanceof BigInteger integer) {
                return new BigDecimal(integer);
            }
            return new BigDecimal(number.toString());
        } catch (NumberFormatException exception) {
            throw invalid(field);
        }
    }

    private static List<String> optionalEnumList(Map<String, Object> arguments, String field, Set<String> allowed) {
        if (!arguments.containsKey(field)) {
            return null;
        }
        Object value = arguments.get(field);
        if (!(value instanceof List<?> values)) {
            throw invalid(field);
        }
        List<String> result = new ArrayList<>(values.size());
        for (Object item : values) {
            result.add(requiredEnum(item, field, allowed));
        }
        return List.copyOf(result);
    }

    private static Boolean optionalBoolean(Map<String, Object> arguments, String field) {
        if (!arguments.containsKey(field)) {
            return null;
        }
        Object value = arguments.get(field);
        if (!(value instanceof Boolean result)) {
            throw invalid(field);
        }
        return result;
    }

    private static LocalDate optionalDate(Map<String, Object> arguments, String field) {
        if (!arguments.containsKey(field)) {
            return null;
        }
        Object value = arguments.get(field);
        if (!(value instanceof String text)) {
            throw invalid(field);
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException exception) {
            throw invalid(field);
        }
    }

    private static String requiredEnum(Object value, String field, Set<String> allowed) {
        if (!(value instanceof String text) || !allowed.contains(text)) {
            throw invalid(field);
        }
        return text;
    }

    private static boolean isAllowed(Operation operation, ToolName tool) {
        return switch (operation) {
            case CHAT -> tool == ToolName.SEARCH_LISTINGS || tool == ToolName.GET_LISTING;
            case ADVICE -> false;
            case COMPARE -> tool == ToolName.COMPARE_LISTINGS;
            case RELIABILITY -> tool == ToolName.GET_RELIABILITY;
        };
    }

    private static UUID authenticatedUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED", "Session invalide");
        }
        UUID userId = CurrentUser.id(authentication);
        boolean hasUserRole = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ROLE_USER::equals);
        if (!hasUserRole) {
            throw ApiException.forbidden("Accès refusé");
        }
        return userId;
    }

    private static void requireType(String type) {
        if (!LISTING_TYPES.contains(type)) {
            throw invalidResult();
        }
    }

    private static <T> T requireResult(T value) {
        if (value == null) {
            throw invalidResult();
        }
        return value;
    }

    private static Map<String, Object> immutableMap(Map<String, Object> value) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }

    private static ApiException invalid(String field) {
        return ApiException.validation(field, "Valeur invalide");
    }

    private static IllegalStateException invalidResult() {
        return new IllegalStateException("Copilot tool result does not match its approved projection");
    }
}