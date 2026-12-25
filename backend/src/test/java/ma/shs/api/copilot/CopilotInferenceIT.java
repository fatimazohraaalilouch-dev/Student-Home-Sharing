package ma.shs.api.copilot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.auth.JwtService;
import ma.shs.api.copilot.CopilotLogService.Status;
import ma.shs.api.copilot.CopilotLogService.Tool;
import ma.shs.api.copilot.CopilotProtocol.FinalResponse;
import ma.shs.api.copilot.CopilotProtocol.Operation;
import ma.shs.api.copilot.CopilotProtocol.Request;
import ma.shs.api.copilot.CopilotProtocol.ToolCall;
import ma.shs.api.copilot.CopilotProtocol.ToolCallResponse;
import ma.shs.api.copilot.CopilotProtocol.ToolName;
import ma.shs.api.listing.IntelligenceClient;
import ma.shs.api.listing.IntelligenceClient.RankItem;
import ma.shs.api.listing.IntelligenceClient.RankRequest;
import ma.shs.api.listing.IntelligenceClient.RankResponse;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class CopilotInferenceIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JwtService jwtService;

    @Autowired
    CopilotConsentService consentService;

    @Autowired
    ObjectMapper objectMapper;

    @MockBean
    CopilotIntelligenceClient copilotIntelligence;

    @MockBean
    IntelligenceClient businessIntelligence;

    @SpyBean
    NamedParameterJdbcTemplate namedJdbc;

    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> listingIds = new ArrayList<>();
    private final List<UUID> conversationIds = new ArrayList<>();

    @BeforeEach
    void setUpFictionalClients() {
        reset(copilotIntelligence, businessIntelligence);
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation ->
                finalResponse(invocation.getArgument(0)));
        when(businessIntelligence.rank(any(RankRequest.class))).thenAnswer(invocation -> {
            RankRequest request = invocation.getArgument(0);
            return new RankResponse(request.candidates().stream()
                    .map(candidate -> new RankItem(candidate.id(), 80, List.of(), List.of()))
                    .toList());
        });
    }

    @AfterEach
    void cleanUpFictionalData() {
        conversationIds.forEach(id -> jdbc.update("DELETE FROM conversation WHERE id = ?", id));
        listingIds.forEach(id -> jdbc.update("DELETE FROM listing WHERE id = ?", id));
        userIds.forEach(id -> jdbc.update("DELETE FROM app_user WHERE id = ?", id));
    }

    @Test
    void lesQuatreRoutesUtilisentLeJwtLeMemeProtocoleEtLeursDtosPublics() throws Exception {
        UUID userId = createUser();
        UUID owner = createOwner();
        ConversationFixture conversation = createConversation(userId);
        consentService.grant(userId, CopilotScope.CONVERSATION_ANALYSIS);
        insertMessage(conversation, conversation.ownerId(), "message fictif", OffsetDateTime.now(ZoneOffset.UTC));
        UUID listingOne = createPublishedListing(owner, "Comparaison fictive 1", "description fictive");
        UUID listingTwo = createPublishedListing(owner, "Comparaison fictive 2", "description fictive");
        UUID listingThree = createPublishedListing(owner, "Comparaison fictive 3", "description fictive");
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level, reasons) "
                        + "VALUES (?, 17, 'LOW', '[]'::jsonb)", listingOne);
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            if (request.turn() == 1 && request.operation() == Operation.COMPARE) {
                return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                        UUID.randomUUID(), ToolName.COMPARE_LISTINGS,
                        Map.of("listingIds", List.of(listingOne.toString(), listingTwo.toString(),
                                listingThree.toString()))));
            }
            if (request.turn() == 1 && request.operation() == Operation.RELIABILITY) {
                return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                        UUID.randomUUID(), ToolName.GET_RELIABILITY,
                        Map.of("listingId", listingOne.toString())));
            }
            return finalResponse(request);
        });

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/chat")
                        .contentType("application/json")
                        .content("{\"message\":\"question fictive\",\"userId\":\""
                                + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Réponse fictive"))
                .andExpect(jsonPath("$.certainty").value("MEDIUM"))
                .andExpect(jsonPath("$.disclaimer").value("Avertissement IA fictif"));

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/conversations/"
                        + conversation.conversationId() + "/advice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Résumé fictif"))
                .andExpect(jsonPath("$.certainty").value("LOW"))
                .andExpect(jsonPath("$.suggestedReply").value("Brouillon modifiable"))
                .andExpect(jsonPath("$.disclaimer").value("Avertissement IA fictif"))
                .andExpect(jsonPath("$.options").doesNotExist());

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/compare")
                        .contentType("application/json")
                        .content(compareJson(listingOne, listingTwo, listingThree)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Réponse fictive"));

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/reliability")
                        .contentType("application/json")
                        .content("{\"listingId\":\"" + listingOne + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Réponse fictive"));

        verify(copilotIntelligence, times(6)).run(any(Request.class));
        assertEquals(6, quotaCount(userId));
        assertEquals(0, quotaCount(createUser()));
        assertEquals(2, journalCount(userId));
    }

    @Test
    void lesQuatreRoutesRejettentLesJwtAbsentsEtLesRolesIncorrects() throws Exception {
        UUID userId = createUser();
        List<RequestSpec> requests = List.of(
                new RequestSpec("/copilot/chat", "{\"message\":\"fictif\"}"),
                new RequestSpec("/copilot/conversations/" + UUID.randomUUID() + "/advice", null),
                new RequestSpec("/copilot/compare", compareJson(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())),
                new RequestSpec("/copilot/reliability", "{\"listingId\":\"" + UUID.randomUUID() + "\"}"));

        for (RequestSpec request : requests) {
            MockHttpServletRequestBuilder withoutJwt = post(request.path());
            MockHttpServletRequestBuilder wrongRole = authenticatedPost(userId, "OTHER", request.path());
            if (request.body() != null) {
                withoutJwt.contentType("application/json").content(request.body());
                wrongRole.contentType("application/json").content(request.body());
            }
            mockMvc.perform(withoutJwt)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
            mockMvc.perform(wrongRole)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        verifyNoInteractions(copilotIntelligence);
        assertEquals(0, quotaCount(userId));
    }

    @Test
    void identiteQuotaEtEntreeChatProviennentDuJwtEtDuDto() throws Exception {
        UUID userId = createUser();
        UUID otherUser = createUser();

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/chat")
                        .contentType("application/json")
                        .content("{\"message\":\"texte fictif\",\"userId\":\"" + otherUser + "\"}"))
                .andExpect(status().isOk());

        var captor = org.mockito.ArgumentCaptor.forClass(Request.class);
        verify(copilotIntelligence).run(captor.capture());
        assertEquals(Operation.CHAT, captor.getValue().operation());
        assertEquals(Map.of("message", "texte fictif"), captor.getValue().input());
        assertEquals(1, quotaCount(userId));
        assertEquals(0, quotaCount(otherUser));
    }

    @Test
    void dtoEtCheminSontValidesAvantQuotaOuInvocation() throws Exception {
        UUID userId = createUser();
        UUID repeated = UUID.randomUUID();

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/chat")
                        .contentType("application/json").content("{\"message\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/compare")
                        .contentType("application/json")
                        .content(compareJson(repeated, repeated, UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/reliability")
                        .contentType("application/json")
                        .content("{\"listingId\":\"" + UUID.randomUUID() + "\",\"userId\":\""
                                + UUID.randomUUID() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/conversations/not-a-uuid/advice"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(copilotIntelligence);
        assertEquals(0, quotaCount(userId));
    }

    @Test
    void adviceSansConsentementNonParticipantOuConsentementRevoqueNeLitPasLesMessagesEtNAppellePasLeModele()
            throws Exception {
        UUID tenant = createUser();
        ConversationFixture conversation = createConversation(tenant);
        UUID messageId = insertMessage(conversation, conversation.ownerId(), "contenu confidentiel fictif", null);
        clearInvocations(namedJdbc);

        mockMvc.perform(authenticatedPost(tenant, "USER", "/copilot/conversations/"
                        + conversation.conversationId() + "/advice"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
        verifyAdviceContentQueryNotExecuted();
        assertNullReadAt(messageId);
        verifyNoInteractions(copilotIntelligence);

        UUID outsider = createUser();
        consentService.grant(outsider, CopilotScope.CONVERSATION_ANALYSIS);
        clearInvocations(namedJdbc);
        mockMvc.perform(authenticatedPost(outsider, "USER", "/copilot/conversations/"
                        + conversation.conversationId() + "/advice"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyAdviceContentQueryNotExecuted();
        assertNullReadAt(messageId);
        verifyNoInteractions(copilotIntelligence);

        consentService.grant(tenant, CopilotScope.CONVERSATION_ANALYSIS);
        consentService.revoke(tenant, CopilotScope.CONVERSATION_ANALYSIS);
        clearInvocations(namedJdbc);
        mockMvc.perform(authenticatedPost(tenant, "USER", "/copilot/conversations/"
                        + conversation.conversationId() + "/advice"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
        verifyAdviceContentQueryNotExecuted();
        assertNullReadAt(messageId);
        verifyNoInteractions(copilotIntelligence);
        assertEquals(0, quotaCount(tenant));
    }

    @Test
    void adviceAutoriseEnvoieAuPlusTrenteMessagesOrdonnEsSansIdentifiantDeConversation()
            throws Exception {
        UUID tenant = createUser();
        ConversationFixture conversation = createConversation(tenant);
        consentService.grant(tenant, CopilotScope.CONVERSATION_ANALYSIS);
        OffsetDateTime base = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        for (int index = 1; index <= 35; index++) {
            insertMessage(conversation, index % 2 == 0 ? conversation.ownerId() : tenant,
                    "contenu-fictif-" + index, base.plusSeconds(index));
        }
        clearInvocations(namedJdbc);

        mockMvc.perform(authenticatedPost(tenant, "USER", "/copilot/conversations/"
                        + conversation.conversationId() + "/advice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestedReply").value("Brouillon modifiable"));

        var captor = org.mockito.ArgumentCaptor.forClass(Request.class);
        verify(copilotIntelligence).run(captor.capture());
        Request request = captor.getValue();
        assertEquals(Operation.ADVICE, request.operation());
        assertEquals(Set.of("messages"), request.input().keySet());
        assertFalse(request.input().containsKey("conversationId"));
        assertFalse(request.input().containsKey("userId"));
        List<?> messages = (List<?>) request.input().get("messages");
        assertEquals(30, messages.size());
        assertEquals("contenu-fictif-6", ((Map<?, ?>) messages.getFirst()).get("content"));
        assertEquals("contenu-fictif-35", ((Map<?, ?>) messages.getLast()).get("content"));
        assertTrue(((Map<?, ?>) messages.getFirst()).containsKey("sentAt"));
        assertEquals(Set.of("senderRole", "content", "sentAt"), ((Map<?, ?>) messages.getFirst()).keySet());
        verify(namedJdbc, times(1)).query(
                contains("SELECT sender_role"), anyMap(), any(RowMapper.class));
        assertEquals(0, journalCount(tenant));
        assertEquals(1, quotaCount(tenant));
    }

    @Test
    void chatRechercheParLeDispatcherEtNeTransmetQueLaProjectionApprouveeSurLesToursSuivants()
            throws Exception {
        UUID tenant = createUser();
        UUID owner = createOwner();
        UUID listingId = createPublishedListing(owner, "Titre fictif", "description-sensible-factice");
        jdbc.update("INSERT INTO listing_photo (listing_id, url, position, is_cover) "
                        + "VALUES (?, 'https://example.invalid/private-photo.jpg', 0, true)", listingId);
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            if (request.turn() == 1) {
                return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                        UUID.randomUUID(), ToolName.SEARCH_LISTINGS,
                        Map.of("budgetMin", 1800, "budgetMax", 1800)));
            }
            if (request.turn() == 2) {
                return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                        UUID.randomUUID(), ToolName.GET_LISTING,
                        Map.of("listingId", listingId.toString())));
            }
            return finalResponse(request);
        });

        mockMvc.perform(authenticatedPost(tenant, "USER", "/copilot/chat")
                        .contentType("application/json").content("{\"message\":\"cherche un studio fictif\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Réponse fictive"));

        var captor = org.mockito.ArgumentCaptor.forClass(Request.class);
        verify(copilotIntelligence, times(3)).run(captor.capture());
        Request secondTurn = captor.getAllValues().get(1);
        Request thirdTurn = captor.getAllValues().get(2);
        assertEquals(1, secondTurn.toolResults().size());
        assertEquals(2, thirdTurn.toolResults().size());
        Map<?, ?> firstToolResult = secondTurn.toolResults().getFirst().result();
        assertEquals(Set.of("items", "relaxed"), firstToolResult.keySet());
        List<?> cards = (List<?>) firstToolResult.get("items");
        Map<?, ?> card = cards.stream().map(CopilotInferenceIT::asMap)
                .filter(item -> listingId.equals(item.get("id")))
                .findFirst().orElseThrow();
        assertEquals(Set.of("id", "title", "type", "priceMonthly", "city", "distanceKm"), card.keySet());
        String serializedToolResult = objectMapper.writeValueAsString(firstToolResult);
        assertFalse(serializedToolResult.contains("description-sensible-factice"));
        assertFalse(serializedToolResult.contains("private-photo.jpg"));
        assertFalse(card.containsKey("latitude"));
        assertFalse(card.containsKey("longitude"));
        Map<?, ?> detailResult = thirdTurn.toolResults().get(1).result();
        assertEquals(Set.of("title", "type", "priceMonthly", "city", "availableFrom", "chargesIncluded",
                "depositAmount", "surfaceM2", "bedrooms", "furnished", "amenities"), detailResult.keySet());
        assertEquals(Boolean.TRUE, detailResult.get("chargesIncluded"));
        assertEquals(Boolean.TRUE, detailResult.get("furnished"));
        String serializedDetail = objectMapper.writeValueAsString(detailResult);
        assertFalse(serializedDetail.contains("description-sensible-factice"));
        assertFalse(serializedDetail.contains("private-photo.jpg"));
        assertEquals(3, quotaCount(tenant));
        assertEquals(2, journalCount(tenant));
        assertEquals(1, journalCount(tenant, Tool.SEARCH_LISTINGS, Status.SUCCESS));
        assertEquals(1, journalCount(tenant, Tool.GET_LISTING, Status.SUCCESS));
    }

    @Test
    void compareGardeLOrdreEtNeRetourneAucunResultatPartiel() throws Exception {
        UUID tenant = createUser();
        UUID owner = createOwner();
        UUID first = createPublishedListing(owner, "Première annonce", "description-factice");
        UUID second = createPublishedListing(owner, "Deuxième annonce", "description-factice");
        UUID third = createPublishedListing(owner, "Troisième annonce", "description-factice");
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            if (request.turn() == 1) {
                return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                        UUID.randomUUID(), ToolName.COMPARE_LISTINGS,
                        Map.of("listingIds", List.of(first.toString(), second.toString(), third.toString()))));
            }
            return finalResponse(request);
        });

        mockMvc.perform(authenticatedPost(tenant, "USER", "/copilot/compare")
                        .contentType("application/json").content(compareJson(first, second, third)))
                .andExpect(status().isOk());

        var captor = org.mockito.ArgumentCaptor.forClass(Request.class);
        verify(copilotIntelligence, times(2)).run(captor.capture());
        List<?> entries = (List<?>) captor.getAllValues().get(1).toolResults().getFirst().result().get("entries");
        assertEquals(List.of(first, second, third), entries.stream()
                .map(CopilotInferenceIT::asMap).map(entry -> entry.get("listingId")).toList());
        Map<?, ?> values = asMap(asMap(entries.getFirst()).get("values"));
        assertEquals(Set.of("type", "priceMonthly", "city", "availableFrom", "chargesIncluded",
                "depositAmount", "surfaceM2", "bedrooms", "furnished", "amenities"), values.keySet());
        assertFalse(values.containsKey("description"));
        assertFalse(values.containsKey("coverUrl"));
        assertEquals(1, journalCount(tenant, Tool.COMPARE_LISTINGS, Status.SUCCESS));
    }

    @Test
    void compareAvecUneAnnonceNonPublieeEchoueSansPartielEtJournaliseNotFound() throws Exception {
        UUID tenant = createUser();
        UUID owner = createOwner();
        UUID first = createPublishedListing(owner, "Annonce publiée", "description-factice");
        UUID second = createPublishedListing(owner, "Annonce publiée deux", "description-factice");
        UUID draft = createListing(owner, "Annonce brouillon", "description-factice", "DRAFT");
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                    UUID.randomUUID(), ToolName.COMPARE_LISTINGS,
                    Map.of("listingIds", List.of(first.toString(), second.toString(), draft.toString()))));
        });

        mockMvc.perform(authenticatedPost(tenant, "USER", "/copilot/compare")
                        .contentType("application/json").content(compareJson(first, second, draft)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        verify(copilotIntelligence).run(any(Request.class));
        assertEquals(1, journalCount(tenant, Tool.COMPARE_LISTINGS, Status.NOT_FOUND));
        assertEquals(1, quotaCount(tenant));
    }

    @Test
    void compareEtReliabilityNePeuventPasReussirSansLeurResultatMetierAutorise() throws Exception {
        UUID compareUser = createUser();
        UUID reliabilityUser = createUser();

        mockMvc.perform(authenticatedPost(compareUser, "USER", "/copilot/compare")
                        .contentType("application/json")
                        .content(compareJson(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SERVER_ERROR"));
        mockMvc.perform(authenticatedPost(reliabilityUser, "USER", "/copilot/reliability")
                        .contentType("application/json")
                        .content("{\"listingId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SERVER_ERROR"));

        verify(copilotIntelligence, times(2)).run(any(Request.class));
        assertEquals(1, quotaCount(compareUser));
        assertEquals(1, quotaCount(reliabilityUser));
        assertEquals(0, journalCount(compareUser));
        assertEquals(0, journalCount(reliabilityUser));
    }

    @Test
    void reliabilityPasseParGetReliabilityEtNeTransmetPasComputedAt() throws Exception {
        UUID userId = createUser();
        UUID owner = createOwner();
        UUID listing = createPublishedListing(owner, "Annonce fiabilité", "description-factice");
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level, reasons) "
                        + "VALUES (?, 17, 'LOW', '[{\"code\":\"CHECK\",\"passed\":true,\"text\":\"Signal fictif\"}]'::jsonb)",
                listing);
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            if (request.turn() == 1) {
                return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                        UUID.randomUUID(), ToolName.GET_RELIABILITY, Map.of("listingId", listing.toString())));
            }
            return finalResponse(request);
        });

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/reliability")
                        .contentType("application/json").content("{\"listingId\":\"" + listing + "\"}"))
                .andExpect(status().isOk());

        var captor = org.mockito.ArgumentCaptor.forClass(Request.class);
        verify(copilotIntelligence, times(2)).run(captor.capture());
        Map<?, ?> result = captor.getAllValues().get(1).toolResults().getFirst().result();
        assertEquals(Set.of("riskScore", "level", "passedChecks", "attentionPoints"), result.keySet());
        assertFalse(result.containsKey("computedAt"));
        assertEquals(1, journalCount(userId, Tool.GET_RELIABILITY, Status.SUCCESS));
    }

    @Test
    void adviceNePeutPasExecuterUnOutilMetier() throws Exception {
        UUID tenant = createUser();
        ConversationFixture conversation = createConversation(tenant);
        consentService.grant(tenant, CopilotScope.CONVERSATION_ANALYSIS);
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return new ToolCallResponse(request.requestId(), request.turn(), new ToolCall(
                    UUID.randomUUID(), ToolName.SEARCH_LISTINGS, Map.of()));
        });

        mockMvc.perform(authenticatedPost(tenant, "USER", "/copilot/conversations/"
                        + conversation.conversationId() + "/advice"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verify(copilotIntelligence).run(any(Request.class));
        verify(businessIntelligence, never()).rank(any(RankRequest.class));
        assertEquals(1, journalCount(tenant, Tool.SEARCH_LISTINGS, Status.REJECTED));
        assertEquals(1, quotaCount(tenant));
    }

    @Test
    void quotaRateLimitAndErreursModeleRestentDesErreursApiEtPasDesSucces() throws Exception {
        UUID userId = createUser();
        OffsetDateTime windowStart = java.time.LocalDate.now(ZoneOffset.UTC)
                .atStartOfDay().atOffset(ZoneOffset.UTC);
        jdbc.update("INSERT INTO copilot_usage (user_id, window_start, request_count) VALUES (?, ?, 20)",
                userId, windowStart);

        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/chat")
                        .contentType("application/json").content("{\"message\":\"question fictive\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("COPILOT_RATE_LIMIT"));
        verifyNoInteractions(copilotIntelligence);

        UUID otherUser = createUser();
        when(copilotIntelligence.run(any(Request.class))).thenReturn(new FinalResponse(
                UUID.randomUUID(), 1, replyResult()));
        mockMvc.perform(authenticatedPost(otherUser, "USER", "/copilot/chat")
                        .contentType("application/json").content("{\"message\":\"question fictive\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SERVER_ERROR"));
    }

    @Test
    void reponseModeleInvalideOuCartesNonSourceesNeDeviennentPasDesReponsesPubliques() throws Exception {
        UUID userId = createUser();
        Map<String, Object> missingDisclaimer = new HashMap<>(replyResult());
        missingDisclaimer.remove("disclaimer");
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return new FinalResponse(request.requestId(), request.turn(), missingDisclaimer);
        });
        mockMvc.perform(authenticatedPost(userId, "USER", "/copilot/chat")
                        .contentType("application/json").content("{\"message\":\"question fictive\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SERVER_ERROR"));

        UUID otherUser = createUser();
        Map<String, Object> inventedCard = Map.of(
                "id", UUID.randomUUID().toString(), "title", "Carte inventée", "type", "ROOM");
        Map<String, Object> withInventedCard = new HashMap<>(replyResult());
        withInventedCard.put("listings", List.of(inventedCard));
        when(copilotIntelligence.run(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            return new FinalResponse(request.requestId(), request.turn(), withInventedCard);
        });
        MvcResult result = mockMvc.perform(authenticatedPost(otherUser, "USER", "/copilot/chat")
                        .contentType("application/json").content("{\"message\":\"question fictive\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SERVER_ERROR"))
                .andReturn();
        assertFalse(result.getResponse().getContentAsString().contains("Carte inventée"));
    }

    private void verifyAdviceContentQueryNotExecuted() {
        verify(namedJdbc, never()).query(contains("SELECT sender_role"), anyMap(), any(RowMapper.class));
    }

    private void assertNullReadAt(UUID messageId) {
        assertNull(jdbc.queryForObject("SELECT read_at FROM message WHERE id = ?",
                OffsetDateTime.class, messageId));
    }

    private UUID createUser() {
        UUID userId = TestUsers.create(jdbc);
        userIds.add(userId);
        return userId;
    }

    private UUID createOwner() {
        UUID ownerId = createUser();
        jdbc.update("UPDATE app_user SET active_space = 'OWNER' WHERE id = ?", ownerId);
        jdbc.update("INSERT INTO user_space (user_id, space) VALUES (?, 'OWNER')", ownerId);
        return ownerId;
    }

    private UUID createPublishedListing(UUID ownerId, String title, String description) {
        return createListing(ownerId, title, description, "PUBLISHED");
    }

    private UUID createListing(UUID ownerId, String title, String description, String status) {
        UUID listingId = UUID.randomUUID();
        jdbc.update("INSERT INTO listing (id, owner_id, title, description, type, price_monthly, "
                        + "charges_included, deposit_amount, city, surface_m2, bedrooms, furnished, available_from, "
                        + "status, published_at, location) VALUES (?, ?, ?, ?, 'STUDIO', 1800, true, 1800, 'Rabat', "
                        + "24.5, 1, true, '2027-01-15', ?, now(), "
                        + "ST_SetSRID(ST_MakePoint(-6.8, 34.0), 4326)::geography)",
                listingId, ownerId, title, description, status);
        listingIds.add(listingId);
        return listingId;
    }

    private ConversationFixture createConversation(UUID tenantId) {
        UUID ownerId = createOwner();
        UUID listingId = createPublishedListing(ownerId, "Annonce de conversation", "description fictive");
        UUID conversationId = jdbc.queryForObject(
                "INSERT INTO conversation (listing_id, tenant_id, owner_id) VALUES (?, ?, ?) RETURNING id",
                UUID.class, listingId, tenantId, ownerId);
        conversationIds.add(conversationId);
        return new ConversationFixture(tenantId, ownerId, conversationId);
    }

    private UUID insertMessage(ConversationFixture conversation, UUID senderId, String content, OffsetDateTime sentAt) {
        if (sentAt == null) {
            return jdbc.queryForObject(
                    "INSERT INTO message (conversation_id, sender_id, content) VALUES (?, ?, ?) RETURNING id",
                    UUID.class, conversation.conversationId(), senderId, content);
        }
        return jdbc.queryForObject(
                "INSERT INTO message (conversation_id, sender_id, content, sent_at) "
                        + "VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, conversation.conversationId(), senderId, content, sentAt);
    }

    private MockHttpServletRequestBuilder authenticatedPost(UUID userId, String role, String path) {
        return post(path).header("Authorization", "Bearer "
                + jwtService.createAccessToken(userId.toString(), role));
    }

    private int quotaCount(UUID userId) {
        List<Integer> counts = jdbc.query("SELECT request_count FROM copilot_usage WHERE user_id = ?",
                (rs, row) -> rs.getInt("request_count"), userId);
        return counts.isEmpty() ? 0 : counts.getFirst();
    }

    private int journalCount(UUID userId) {
        return jdbc.queryForObject("SELECT count(*) FROM copilot_log WHERE user_id = ?", Integer.class, userId);
    }

    private int journalCount(UUID userId, Tool tool, Status status) {
        return jdbc.queryForObject("SELECT count(*) FROM copilot_log WHERE user_id = ? "
                        + "AND tool_name = ? AND status = ?", Integer.class,
                userId, tool.databaseValue(), status.name());
    }

    private static FinalResponse finalResponse(Request request) {
        Map<String, Object> result = request.operation() == Operation.ADVICE ? adviceResult() : replyResult();
        return new FinalResponse(request.requestId(), request.turn(), result);
    }

    private static Map<String, Object> replyResult() {
        return Map.of("text", "Réponse fictive", "certainty", "MEDIUM", "disclaimer", "Avertissement IA fictif");
    }

    private static Map<String, Object> adviceResult() {
        return Map.of("summary", "Résumé fictif", "certainty", "LOW", "suggestedReply",
                "Brouillon modifiable", "disclaimer", "Avertissement IA fictif");
    }

    private static String compareJson(UUID first, UUID second, UUID third) {
        return "{\"listingIds\":[\"" + first + "\",\"" + second + "\",\"" + third + "\"]}";
    }

    private static Map<?, ?> asMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new AssertionError("Expected a map result");
        }
        return map;
    }

    private record RequestSpec(String path, String body) {
    }

    private record ConversationFixture(UUID tenantId, UUID ownerId, UUID conversationId) {
    }
}