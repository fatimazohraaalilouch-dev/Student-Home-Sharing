package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiException;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class CopilotToolDispatcherTest {

    private ListingSearchService listingSearchService;
    private ListingDetailService listingDetailService;
    private TrustService trustService;
    private CopilotToolDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        listingSearchService = mock(ListingSearchService.class);
        listingDetailService = mock(ListingDetailService.class);
        trustService = mock(TrustService.class);
        dispatcher = new CopilotToolDispatcher(listingSearchService, listingDetailService, trustService);
    }

    @Test
    void rechercheValideLesFiltresAppliqueLesDefautsEtProjetteUniquementLesChampsApprouves() {
        UUID userId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        ListingSearchCriteria expectedCriteria = new ListingSearchCriteria(
                new BigDecimal("250"), null, null, List.of("ROOM"), List.of("WIFI"), true,
                LocalDate.parse("2026-09-01"), "PRICE", null, 0, 20);
        ListingCardDto card = new ListingCardDto(
                listingId, "Annonce fictive", "ROOM", new BigDecimal("400"), "Rabat", null,
                "https://example.invalid/photo", "PUBLISHED", "VERIFIED", "LOW", 82, 1,
                new BigDecimal("4.5"), 2, new BigDecimal("34.0"), new BigDecimal("-6.8"));
        when(listingSearchService.search(userId, expectedCriteria))
                .thenReturn(new SearchResultDto(List.of(card), 0, 20, 1, "BUDGET"));

        Map<String, Object> result = dispatcher.handlerFor(authentication(userId), Operation.CHAT, null)
                .execute(tool(ToolName.SEARCH_LISTINGS, Map.of(
                        "budgetMin", new BigDecimal("250"),
                        "type", List.of("ROOM"),
                        "amenities", List.of("WIFI"),
                        "furnished", true,
                        "availableFrom", "2026-09-01",
                        "sort", "PRICE")));

        verify(listingSearchService).search(userId, expectedCriteria);
        assertEquals(Set.of("items", "relaxed"), result.keySet());
        assertEquals("BUDGET", result.get("relaxed"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(1, items.size());
        Map<String, Object> projectedCard = items.get(0);
        assertEquals(Set.of("id", "title", "type", "priceMonthly", "city", "distanceKm"),
                projectedCard.keySet());
        assertEquals(listingId, projectedCard.get("id"));
        assertNull(projectedCard.get("distanceKm"));
        assertFalse(projectedCard.containsKey("coverUrl"));
        assertFalse(projectedCard.containsKey("latitude"));
        assertFalse(projectedCard.containsKey("longitude"));
    }

    @Test
    void rechercheSansFiltresUtiliseLeTriEtLaPaginationParDefaut() {
        UUID userId = UUID.randomUUID();
        ListingSearchCriteria expectedCriteria = new ListingSearchCriteria(
                null, null, null, null, null, null, null, "COMPATIBILITY", null, 0, 20);
        when(listingSearchService.search(userId, expectedCriteria))
                .thenReturn(new SearchResultDto(List.of(), 0, 20, 0, null));

        Map<String, Object> result = dispatcher.handlerFor(authentication(userId), Operation.CHAT, null)
                .execute(tool(ToolName.SEARCH_LISTINGS, Map.of()));

        verify(listingSearchService).search(userId, expectedCriteria);
        assertEquals(Set.of("items", "relaxed"), result.keySet());
        assertEquals(List.of(), result.get("items"));
        assertNull(result.get("relaxed"));
    }

    @Test
    void rechercheRejetteChampsEtValeursInvalidesAvantLeService() {
        UUID userId = UUID.randomUUID();
        CopilotOrchestrator.ToolCallHandler handler = dispatcher.handlerFor(authentication(userId), Operation.CHAT, null);
        List<Map<String, Object>> invalidArguments = List.of(
                Map.of("bbox", "-7,33,-6,34"),
                Map.of("userId", UUID.randomUUID().toString()),
                Map.of("budgetMin", -1),
                Map.of("budgetMax", 100, "budgetMin", 101),
                Map.of("maxDistanceKm", BigDecimal.ZERO),
                Map.of("type", List.of("HOUSE")),
                Map.of("amenities", List.of("POOL")),
                Map.of("furnished", "true"),
                Map.of("availableFrom", "2026-13-40"),
                Map.of("sort", "UNKNOWN"),
                Collections.singletonMap("budgetMin", null));

        for (Map<String, Object> arguments : invalidArguments) {
            assertThrows(ApiException.class,
                    () -> handler.execute(tool(ToolName.SEARCH_LISTINGS, arguments)));
        }

        verifyNoInteractions(listingSearchService, listingDetailService, trustService);
    }

    @Test
    void detailReutiliseLeServiceEtConserveLaNullabiliteSansExposerLesChampsExclus() {
        UUID userId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        ListingDetailDto detail = listing(listingId, List.of());
        when(listingDetailService.get(userId, listingId)).thenReturn(detail);

        Map<String, Object> result = dispatcher.handlerFor(authentication(userId), Operation.CHAT, null)
                .execute(tool(ToolName.GET_LISTING, Map.of("listingId", listingId.toString())));

        verify(listingDetailService).get(userId, listingId);
        assertEquals(Set.of("title", "type", "priceMonthly", "city", "availableFrom", "chargesIncluded",
                "depositAmount", "surfaceM2", "bedrooms", "furnished", "amenities"), result.keySet());
        assertNull(result.get("chargesIncluded"));
        assertNull(result.get("depositAmount"));
        assertNull(result.get("surfaceM2"));
        assertNull(result.get("bedrooms"));
        assertNull(result.get("furnished"));
        assertEquals(List.of(), result.get("amenities"));
        assertFalse(result.containsKey("id"));
        assertFalse(result.containsKey("description"));
        assertFalse(result.containsKey("coverUrl"));
        assertFalse(result.containsKey("photos"));
        assertFalse(result.containsKey("distanceKm"));
        assertFalse(result.containsKey("latitude"));
        assertFalse(result.containsKey("longitude"));
    }

    @Test
    void fiabiliteReutiliseTrustServiceEtExclutComputedAt() {
        UUID userId = UUID.randomUUID();
        UUID listingId = UUID.randomUUID();
        TrustDto trust = new TrustDto(61, "MEDIUM", List.of("Contrôle fictif"), List.of("Point fictif"),
                Instant.parse("2026-01-02T03:04:05Z"));
        when(trustService.forPublishedListing(listingId)).thenReturn(trust);

        Map<String, Object> result = dispatcher.handlerFor(authentication(userId), Operation.RELIABILITY, null)
                .execute(tool(ToolName.GET_RELIABILITY, Map.of("listingId", listingId.toString())));

        verify(trustService).forPublishedListing(listingId);
        assertEquals(Set.of("riskScore", "level", "passedChecks", "attentionPoints"), result.keySet());
        assertEquals(61, result.get("riskScore"));
        assertEquals("MEDIUM", result.get("level"));
        assertFalse(result.containsKey("computedAt"));
    }

    @Test
    void compareReprendLeTripletPublicImmuableEtProjetteDansSonOrdreSansResultatSuperflu() {
        UUID userId = UUID.randomUUID();
        List<UUID> originalIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        List<UUID> mutablePublicIds = new ArrayList<>(originalIds);
        for (UUID id : originalIds) {
            when(listingDetailService.get(userId, id)).thenReturn(listing(id, List.of("WIFI")));
        }
        CopilotOrchestrator.ToolCallHandler handler = dispatcher.handlerFor(
                authentication(userId), Operation.COMPARE, mutablePublicIds);
        mutablePublicIds.set(0, UUID.randomUUID());

        Map<String, Object> result = handler.execute(tool(ToolName.COMPARE_LISTINGS,
                Map.of("listingIds", originalIds.stream().map(UUID::toString).toList())));

        InOrder order = inOrder(listingDetailService);
        for (UUID id : originalIds) {
            order.verify(listingDetailService).get(userId, id);
        }
        assertEquals(Set.of("entries"), result.keySet());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> entries = (List<Map<String, Object>>) result.get("entries");
        assertEquals(3, entries.size());
        assertEquals(originalIds, entries.stream().map(entry -> entry.get("listingId")).toList());
        for (Map<String, Object> entry : entries) {
            assertEquals(Set.of("listingId", "values"), entry.keySet());
            @SuppressWarnings("unchecked")
            Map<String, Object> values = (Map<String, Object>) entry.get("values");
            assertEquals(Set.of("type", "priceMonthly", "city", "availableFrom", "chargesIncluded",
                    "depositAmount", "surfaceM2", "bedrooms", "furnished", "amenities"), values.keySet());
            assertNull(values.get("depositAmount"));
            assertFalse(values.containsKey("title"));
            assertFalse(values.containsKey("description"));
            assertFalse(values.containsKey("photos"));
            assertFalse(values.containsKey("coverUrl"));
            assertFalse(values.containsKey("distanceKm"));
            assertEquals(List.of("WIFI"), values.get("amenities"));
        }
    }

    @Test
    void compareRejetteIdsRepeteesInvalidesOuDifferentsDuTripletPublicAvantLecture() {
        UUID userId = UUID.randomUUID();
        List<UUID> publicIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        CopilotOrchestrator.ToolCallHandler handler = dispatcher.handlerFor(
                authentication(userId), Operation.COMPARE, publicIds);

        assertThrows(ApiException.class, () -> handler.execute(tool(ToolName.COMPARE_LISTINGS,
                Map.of("listingIds", List.of(publicIds.get(0).toString(), publicIds.get(1).toString(),
                        publicIds.get(1).toString())))));
        assertThrows(ApiException.class, () -> handler.execute(tool(ToolName.COMPARE_LISTINGS,
                Map.of("listingIds", List.of(publicIds.get(0).toString(), publicIds.get(1).toString(),
                        UUID.randomUUID().toString())))));
        assertThrows(ApiException.class, () -> handler.execute(tool(ToolName.COMPARE_LISTINGS,
                Map.of("listingIds", List.of("1-1-1-1-1", publicIds.get(1).toString(), publicIds.get(2).toString())))));
        assertThrows(ApiException.class, () -> handler.execute(tool(ToolName.COMPARE_LISTINGS,
                Map.of("listingIds", List.of(publicIds.get(0).toString(), publicIds.get(1).toString())))));
        assertThrows(ApiException.class,
                () -> dispatcher.handlerFor(authentication(userId), Operation.COMPARE, List.of(publicIds.get(0))));
        assertThrows(ApiException.class, () -> dispatcher.handlerFor(authentication(userId), Operation.COMPARE,
                List.of(publicIds.get(0), publicIds.get(0), publicIds.get(2))));

        verifyNoInteractions(listingDetailService);
    }

    @Test
    void annonceInaccessibleFaitEchouerCompareSansRetourPartiel() {
        UUID userId = UUID.randomUUID();
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(listingDetailService.get(userId, ids.get(0))).thenReturn(listing(ids.get(0), List.of()));
        when(listingDetailService.get(userId, ids.get(1))).thenThrow(ApiException.notFound("Annonce introuvable"));
        CopilotOrchestrator.ToolCallHandler handler = dispatcher.handlerFor(
                authentication(userId), Operation.COMPARE, ids);

        ApiException error = assertThrows(ApiException.class, () -> handler.execute(tool(ToolName.COMPARE_LISTINGS,
                Map.of("listingIds", ids.stream().map(UUID::toString).toList()))));

        assertEquals(HttpStatus.NOT_FOUND, error.status());
        verify(listingDetailService).get(userId, ids.get(0));
        verify(listingDetailService).get(userId, ids.get(1));
        org.mockito.Mockito.verifyNoMoreInteractions(listingDetailService);
    }

    @Test
    void rejetteToutCoupleOperationOutilHorsMatriceAvantLeDispatch() {
        UUID userId = UUID.randomUUID();
        List<UUID> compareIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        for (Operation operation : Operation.values()) {
            List<UUID> ids = operation == Operation.COMPARE ? compareIds : null;
            for (ToolName name : ToolName.values()) {
                if (!allowed(operation, name)) {
                    CopilotOrchestrator.ToolCallHandler handler = dispatcher.handlerFor(
                            authentication(userId), operation, ids);
                    assertThrows(ApiException.class, () -> handler.execute(tool(name, Map.of())));
                }
            }
        }
        verifyNoInteractions(listingSearchService, listingDetailService, trustService);
    }

    @Test
    void exigeRoleUserEtDeriveIdentiteDepuisLeSujetAuthentifie() {
        UUID userId = UUID.randomUUID();
        Authentication wrongRole = new UsernamePasswordAuthenticationToken(userId.toString(), null, List.of());
        ApiException forbidden = assertThrows(ApiException.class,
                () -> dispatcher.handlerFor(wrongRole, Operation.CHAT, null));
        assertEquals(HttpStatus.FORBIDDEN, forbidden.status());

        Authentication unauthenticated = new UsernamePasswordAuthenticationToken(userId.toString(), null);
        ApiException unauthorized = assertThrows(ApiException.class,
                () -> dispatcher.handlerFor(unauthenticated, Operation.CHAT, null));
        assertEquals(HttpStatus.UNAUTHORIZED, unauthorized.status());
        verifyNoInteractions(listingSearchService, listingDetailService, trustService);
    }

    @Test
    void rejetteIdentifiantsOuChampsSupplementairesSansExposerDeValeurs() {
        UUID userId = UUID.randomUUID();
        CopilotOrchestrator.ToolCallHandler handler = dispatcher.handlerFor(authentication(userId), Operation.CHAT, null);
        ApiException invalidUuid = assertThrows(ApiException.class, () -> handler.execute(
                tool(ToolName.GET_LISTING, Map.of("listingId", "not-a-uuid"))));
        assertThrows(ApiException.class, () -> handler.execute(tool(ToolName.GET_LISTING, Map.of())));
        assertThrows(ApiException.class, () -> dispatcher.handlerFor(authentication(userId), Operation.RELIABILITY, null)
                .execute(tool(ToolName.GET_RELIABILITY, Map.of())));
        ApiException extraField = assertThrows(ApiException.class, () -> handler.execute(tool(
                ToolName.GET_LISTING,
                Map.of("listingId", UUID.randomUUID().toString(), "userId", UUID.randomUUID().toString()))));

        assertEquals("Données invalides", invalidUuid.getMessage());
        assertEquals("Données invalides", extraField.getMessage());
        assertTrue(invalidUuid.details().containsKey("listingId"));
        verifyNoInteractions(listingDetailService);
    }

    private static Authentication authentication(UUID userId) {
        return new UsernamePasswordAuthenticationToken(userId.toString(), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private static ToolCall tool(ToolName name, Map<String, Object> arguments) {
        return new ToolCall(UUID.randomUUID(), name, arguments);
    }

    private static ListingDetailDto listing(UUID id, List<String> amenities) {
        return new ListingDetailDto(id, "Annonce fictive", "ROOM", new BigDecimal("450"), "Rabat",
                new BigDecimal("2.5"), "https://example.invalid/photo", "PUBLISHED", "VERIFIED", "LOW",
                80, null, new BigDecimal("4.5"), 3, "Description fictive non transmise", null, null,
                LocalDate.parse("2026-09-01"), null, null, null, amenities, List.of());
    }

    private static boolean allowed(Operation operation, ToolName tool) {
        return switch (operation) {
            case CHAT -> tool == ToolName.SEARCH_LISTINGS || tool == ToolName.GET_LISTING;
            case ADVICE -> false;
            case COMPARE -> tool == ToolName.COMPARE_LISTINGS;
            case RELIABILITY -> tool == ToolName.GET_RELIABILITY;
        };
    }
}