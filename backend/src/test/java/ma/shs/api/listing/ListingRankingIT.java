package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.listing.IntelligenceClient.RankItem;
import ma.shs.api.listing.IntelligenceClient.RankRequest;
import ma.shs.api.listing.IntelligenceClient.RankResponse;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.ResourceAccessException;

/**
 * Classement multicritère et assouplissement (S3-B1). Le service intelligence est simulé : on vérifie
 * ce que fait l'API autour du score (tri, risque, assouplissement, repli), pas le calcul du score
 * (testé en pytest). Mêmes conventions que {@link ListingSearchIT} : zone d'Al Hoceima, nettoyage final.
 */
class ListingRankingIT extends IntegrationTestBase {

    private static final double LNG = -3.861684;
    private static final double LAT = 35.172465;
    private static final double KM = 0.009;
    private static final String ZONE = "-4.2,34.9,-3.6,35.4";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @MockBean
    IntelligenceClient intelligence;

    UUID owner;
    UUID tenant;
    /** Score que renvoie le service simulé pour chaque annonce (50 par défaut). */
    final Map<String, Integer> percents = new HashMap<>();

    @BeforeEach
    void setUp() {
        owner = TestUsers.create(jdbc);
        tenant = TestUsers.create(jdbc);
        percents.clear();
        when(intelligence.rank(any())).thenAnswer(call -> {
            RankRequest request = call.getArgument(0);
            return new RankResponse(request.candidates().stream()
                    .map(c -> new RankItem(c.id(), percents.getOrDefault(c.id(), 50),
                            List.of("Dans votre budget"), List.of()))
                    .toList());
        });
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM listing WHERE owner_id = ?", owner);
    }

    // ---------- outils ----------

    private void profileWithEstablishment() {
        UUID establishment = jdbc.queryForObject(
                "SELECT id FROM establishment WHERE name LIKE '%ENSAH%'", UUID.class);
        jdbc.update("INSERT INTO tenant_profile (user_id, establishment_id) VALUES (?, ?)",
                tenant, establishment);
    }

    private UUID listing(String price, double km, int publishedMinutesAgo, int score) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO listing (id, owner_id, title, type, price_monthly, city, status, "
                        + "furnished, published_at, location) "
                        + "VALUES (?, ?, 'Annonce de test', 'ROOM', ?::numeric, 'Al Hoceima', 'PUBLISHED', true, "
                        + "now() - make_interval(mins => ?), ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography)",
                id, owner, price, publishedMinutesAgo, LNG, LAT + km * KM);
        percents.put(id.toString(), score);
        return id;
    }

    private void risk(UUID listing, String level) {
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level) VALUES (?, 50, ?)", listing, level);
    }

    private MockHttpServletRequestBuilder search() {
        return get("/listings/search").with(loggedAs(tenant)).param("bbox", ZONE);
    }

    private ResultActions ok(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andExpect(status().isOk());
    }

    // ---------- tri et pourcentage ----------

    @Test
    void triParCompatibilite_scoreDecroissant_pourcentageEtRangRenvoyes() throws Exception {
        UUID a = listing("1500", 1, 10, 60);
        UUID b = listing("1500", 1, 20, 90);
        UUID c = listing("1500", 1, 30, 75);

        ok(search())
                .andExpect(jsonPath("$.items[*].id", contains(b.toString(), c.toString(), a.toString())))
                .andExpect(jsonPath("$.items[0].compatibilityPercent").value(90))
                .andExpect(jsonPath("$.items[1].compatibilityPercent").value(75))
                .andExpect(jsonPath("$.items[2].compatibilityPercent").value(60))
                .andExpect(jsonPath("$.items[*].rank", contains(1, 2, 3)))
                .andExpect(jsonPath("$.relaxed").value(nullValue()));
    }

    @Test
    void scoresEgaux_ordreStable_plusRecenteDAbord() throws Exception {
        UUID old = listing("1500", 1, 300, 70);
        UUID recent = listing("1500", 1, 5, 70);

        ok(search()).andExpect(jsonPath("$.items[*].id", contains(recent.toString(), old.toString())));
        ok(search()).andExpect(jsonPath("$.items[*].id", contains(recent.toString(), old.toString())));
    }

    @Test
    void paginationApresLeClassement_pageDeuxPrendLesMoinsBons() throws Exception {
        UUID best = listing("1500", 1, 30, 95);
        UUID middle = listing("1500", 1, 20, 80);
        UUID worst = listing("1500", 1, 10, 40);

        ok(search().param("size", "2").param("page", "0"))
                .andExpect(jsonPath("$.items[*].id", contains(best.toString(), middle.toString())))
                .andExpect(jsonPath("$.total").value(3));
        ok(search().param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.items[*].id", contains(worst.toString())))
                .andExpect(jsonPath("$.items[0].rank").value(3));
    }

    @Test
    void triParPrix_garde_l_ordre_du_prix_mais_renvoie_le_vrai_score() throws Exception {
        UUID dear = listing("2000", 1, 10, 95);
        UUID cheap = listing("900", 1, 20, 55);

        ok(search().param("sort", "PRICE"))
                .andExpect(jsonPath("$.items[*].id", contains(cheap.toString(), dear.toString())))
                .andExpect(jsonPath("$.items[0].compatibilityPercent").value(55))
                .andExpect(jsonPath("$.items[1].compatibilityPercent").value(95));
    }

    // ---------- risque ----------

    @Test
    void risqueEleve_annonceExclue() throws Exception {
        UUID fine = listing("1500", 1, 10, 80);
        UUID dangerous = listing("1500", 1, 20, 99);
        risk(dangerous, "HIGH");

        ok(search())
                .andExpect(jsonPath("$.items[*].id", contains(fine.toString())))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void risqueMoyen_scoreMultiplieParZeroVirguleNeuf_etRangeEnConsequence() throws Exception {
        UUID medium = listing("1500", 1, 10, 80);
        risk(medium, "MEDIUM");
        UUID low = listing("1500", 1, 20, 75);
        risk(low, "LOW");

        // 80 x 0,9 = 72 : l'annonce à risque moyen passe derrière celle à 75
        ok(search())
                .andExpect(jsonPath("$.items[*].id", contains(low.toString(), medium.toString())))
                .andExpect(jsonPath("$.items[0].compatibilityPercent").value(75))
                .andExpect(jsonPath("$.items[1].compatibilityPercent").value(72));
    }

    @Test
    void seulLeDernierIndiceDeRisqueCompte() throws Exception {
        UUID id = listing("1500", 1, 10, 80);
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level, computed_at) "
                + "VALUES (?, 80, 'HIGH', now() - interval '2 days')", id);
        risk(id, "LOW");

        ok(search()).andExpect(jsonPath("$.items[*].id", contains(id.toString())));
    }

    // ---------- assouplissement ----------

    @Test
    void aucunResultat_budgetAssoupliDe10Pourcent_relaxedBUDGET() throws Exception {
        UUID slightlyOver = listing("2100", 1, 10, 70);

        ok(search().param("budgetMax", "2000"))
                .andExpect(jsonPath("$.items[*].id", contains(slightlyOver.toString())))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.relaxed").value("BUDGET"));
    }

    @Test
    void budgetAssoupli_neVaPasAuDelaDe10Pourcent() throws Exception {
        listing("2300", 1, 10, 70);

        ok(search().param("budgetMax", "2000"))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.relaxed").value(nullValue()));
    }

    @Test
    void budgetSuffisant_pasDAssouplissement() throws Exception {
        listing("1900", 1, 10, 70);
        listing("2100", 1, 20, 70);

        ok(search().param("budgetMax", "2000"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.relaxed").value(nullValue()));
    }

    @Test
    void budgetPuisDistance_relaxedDISTANCE() throws Exception {
        profileWithEstablishment();
        // 4 km : hors de 3 km, mais dans 4,5 km (3 km + 50 %) ; 2 100 MAD : dans 2 200 MAD (2 000 + 10 %)
        UUID id = listing("2100", 4, 10, 65);

        ok(search().param("budgetMax", "2000").param("maxDistanceKm", "3"))
                .andExpect(jsonPath("$.items[*].id", contains(id.toString())))
                .andExpect(jsonPath("$.relaxed").value("DISTANCE"));
    }

    @Test
    void distanceSeule_assouplieDe50Pourcent() throws Exception {
        profileWithEstablishment();
        UUID id = listing("1500", 4, 10, 65);

        ok(search().param("maxDistanceKm", "3"))
                .andExpect(jsonPath("$.items[*].id", contains(id.toString())))
                .andExpect(jsonPath("$.relaxed").value("DISTANCE"));
    }

    @Test
    void sansBudgetNiDistance_rienAAssouplir() throws Exception {
        ok(search().param("furnished", "false"))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.relaxed").value(nullValue()));
    }

    // ---------- données envoyées au classement ----------

    @Test
    void leProfilFournitLesImportancesEtLesCriteres_laRechercheLesRemplaceQuandElleLesDonne() throws Exception {
        jdbc.update("INSERT INTO tenant_profile (user_id, budget_max, max_distance_km, required_amenities, "
                + "importance_budget, importance_distance, importance_amenities, importance_rating) "
                + "VALUES (?, 1800, 2.5, ARRAY['WIFI'], 10, 20, 30, 40)", tenant);
        listing("1500", 1, 10, 70);

        ok(search().param("budgetMax", "1700"));

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(intelligence).rank(captor.capture());
        RankRequest sent = captor.getValue();
        assertEquals(10, sent.importances().budget());
        assertEquals(20, sent.importances().distance());
        assertEquals(30, sent.importances().amenities());
        assertEquals(40, sent.importances().rating());
        assertEquals(0, new java.math.BigDecimal("1700").compareTo(sent.criteria().budgetMax()));
        assertEquals(0, new java.math.BigDecimal("2.5").compareTo(sent.criteria().maxDistanceKm()));
        assertEquals(List.of("WIFI"), sent.criteria().amenities());
    }

    @Test
    void sansProfil_importancesParDefaut() throws Exception {
        listing("1500", 1, 10, 70);

        ok(search());

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(intelligence).rank(captor.capture());
        assertEquals(90, captor.getValue().importances().budget());
        assertEquals(40, captor.getValue().importances().rating());
    }

    // ---------- service intelligence indisponible ----------

    @Test
    void classementIndisponible_scoreProvisoire80_ordreParDate_recherchePasEnPanne() throws Exception {
        doThrow(new ResourceAccessException("service arrêté")).when(intelligence).rank(any());
        UUID old = listing("1500", 1, 300, 99);
        UUID recent = listing("1500", 1, 5, 10);

        ok(search())
                .andExpect(jsonPath("$.items[*].id", contains(recent.toString(), old.toString())))
                .andExpect(jsonPath("$.items[0].compatibilityPercent").value(80))
                .andExpect(jsonPath("$.items[1].compatibilityPercent").value(80));
    }

    // ---------- GET /listings/{id}/match ----------

    @Test
    void match_renvoieScoreEtRaisons() throws Exception {
        UUID id = listing("1500", 1, 10, 88);

        ok(get("/listings/" + id + "/match").with(loggedAs(tenant)))
                .andExpect(jsonPath("$.compatibilityPercent").value(88))
                .andExpect(jsonPath("$.strengths[0]").value("Dans votre budget"))
                .andExpect(jsonPath("$.cautions.length()").value(0));
    }

    @Test
    void match_risqueMoyen_memeFacteurQueLaRecherche() throws Exception {
        UUID id = listing("1500", 1, 10, 80);
        risk(id, "MEDIUM");

        ok(get("/listings/" + id + "/match").with(loggedAs(tenant)))
                .andExpect(jsonPath("$.compatibilityPercent").value(72));
    }

    @Test
    void match_annonceNonPubliee_404() throws Exception {
        UUID id = listing("1500", 1, 10, 88);
        jdbc.update("UPDATE listing SET status = 'DRAFT' WHERE id = ?", id);

        mockMvc.perform(get("/listings/" + id + "/match").with(loggedAs(tenant)))
                .andExpect(status().isNotFound());
    }

    @Test
    void match_classementIndisponible_503() throws Exception {
        doThrow(new ResourceAccessException("service arrêté")).when(intelligence).rank(any());
        UUID id = listing("1500", 1, 10, 88);

        mockMvc.perform(get("/listings/" + id + "/match").with(loggedAs(tenant)))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void match_sansJeton_401() throws Exception {
        mockMvc.perform(get("/listings/" + UUID.randomUUID() + "/match")).andExpect(status().isUnauthorized());
    }

    // ---------- cohérence détail et favoris ----------

    @Test
    void detailEtFavoris_affichentLeMemeScoreQueLaRecherche() throws Exception {
        UUID id = listing("1500", 1, 10, 91);
        jdbc.update("INSERT INTO favorite (user_id, listing_id) VALUES (?, ?)", tenant, id);

        ok(get("/listings/" + id).with(loggedAs(tenant)))
                .andExpect(jsonPath("$.compatibilityPercent").value(91));
        ok(get("/favorites").with(loggedAs(tenant)))
                .andExpect(jsonPath("$[0].compatibilityPercent").value(91));
    }
}
