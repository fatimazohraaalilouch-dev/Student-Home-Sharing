package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Tests de GET /listings/search (S2-B1) : un test par filtre, la pagination, les tris, les erreurs
 * de validation et le temps de réponse. La base est partagée avec les autres tests : chaque test
 * crée ses annonces autour de l'ENSAH, les efface ensuite, et limite la recherche à la zone
 * d'Al Hoceima avec {@code bbox} pour ne pas voir les annonces sans position des autres tests.
 */
class ListingSearchIT extends IntegrationTestBase {

    /** ENSAH (migration V3). */
    private static final double LNG = -3.861684;
    private static final double LAT = 35.172465;
    /** 0,009° de latitude ≈ 1 km. */
    private static final double KM = 0.009;
    private static final String ZONE = "-4.2,34.9,-3.6,35.4";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;

    UUID owner;
    UUID tenant;

    @BeforeEach
    void setUp() {
        owner = TestUsers.create(jdbc);
        tenant = TestUsers.create(jdbc);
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

    /** Annonce à {@code km} kilomètres au nord de l'ENSAH. */
    private UUID listing(String status, String type, String price, double km) {
        return listing(status, type, price, km, true, null, 0);
    }

    private UUID listing(String status, String type, String price, double km, boolean furnished,
                         LocalDate availableFrom, int publishedMinutesAgo) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO listing (id, owner_id, title, type, price_monthly, city, status, "
                        + "furnished, available_from, published_at, location) "
                        + "VALUES (?, ?, 'Annonce de test', ?, ?::numeric, 'Al Hoceima', ?, ?, ?, "
                        + "now() - make_interval(mins => ?), "
                        + "ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography)",
                id, owner, type, price, status, furnished,
                availableFrom == null ? null : java.sql.Date.valueOf(availableFrom),
                publishedMinutesAgo, LNG, LAT + km * KM);
        return id;
    }

    private void amenities(UUID listing, String... codes) {
        for (String code : codes) {
            jdbc.update("INSERT INTO listing_amenity (listing_id, amenity_code) VALUES (?, ?)",
                    listing, code);
        }
    }

    private MockHttpServletRequestBuilder search() {
        return get("/listings/search").with(loggedAs(tenant)).param("bbox", ZONE);
    }

    private ResultActions ok(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andExpect(status().isOk());
    }

    private void assertValidationError(MockHttpServletRequestBuilder request, String field) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details." + field).exists());
    }

    // ---------- accès ----------

    @Test
    void sansJeton_401() throws Exception {
        mockMvc.perform(get("/listings/search")).andExpect(status().isUnauthorized());
    }

    // ---------- statut PUBLISHED ----------

    @Test
    void seulesLesAnnoncesPubliees_sontRenvoyees() throws Exception {
        UUID published = listing("PUBLISHED", "ROOM", "1500", 1);
        listing("DRAFT", "ROOM", "1500", 1);
        listing("UNDER_REVIEW", "ROOM", "1500", 1);
        listing("ON_HOLD", "ROOM", "1500", 1);
        listing("SUSPENDED", "ROOM", "1500", 1);

        ok(search())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[*].id", contains(published.toString())))
                .andExpect(jsonPath("$.items[0].status").value("PUBLISHED"));
    }

    // ---------- budget ----------

    @Test
    void budget_minEtMax_bornesIncluses() throws Exception {
        listing("PUBLISHED", "ROOM", "999", 1);
        UUID a = listing("PUBLISHED", "ROOM", "1000", 1);
        UUID b = listing("PUBLISHED", "ROOM", "1500", 1);
        UUID c = listing("PUBLISHED", "ROOM", "2000", 1);
        listing("PUBLISHED", "ROOM", "2001", 1);

        ok(search().param("budgetMin", "1000").param("budgetMax", "2000"))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[*].id",
                        containsInAnyOrder(a.toString(), b.toString(), c.toString())));
    }

    @Test
    void budget_maxSeul() throws Exception {
        UUID cheap = listing("PUBLISHED", "ROOM", "800", 1);
        listing("PUBLISHED", "ROOM", "3000", 1);

        ok(search().param("budgetMax", "1000"))
                .andExpect(jsonPath("$.items[*].id", contains(cheap.toString())));
    }

    // ---------- distance (PostGIS) ----------

    @Test
    void distance_maxDistanceKm_depuisLEtablissementDuProfil() throws Exception {
        profileWithEstablishment();
        UUID near = listing("PUBLISHED", "ROOM", "1500", 1);
        UUID middle = listing("PUBLISHED", "ROOM", "1500", 2.5);
        listing("PUBLISHED", "ROOM", "1500", 6);

        ok(search().param("maxDistanceKm", "3"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(near.toString(), middle.toString())));
    }

    @Test
    void distance_distanceKmEstRenseigne() throws Exception {
        profileWithEstablishment();
        listing("PUBLISHED", "ROOM", "1500", 2);

        ok(search())
                .andExpect(jsonPath("$.items[0].distanceKm").value(closeTo(2.0, 0.1)));
    }

    @Test
    void distance_sansEtablissementDansLeProfil_400() throws Exception {
        assertValidationError(search().param("maxDistanceKm", "3"), "maxDistanceKm");
        assertValidationError(search().param("sort", "DISTANCE"), "sort");
    }

    @Test
    void distance_sansDistanceDemandee_leProfilVideNEstPasRequis() throws Exception {
        UUID a = listing("PUBLISHED", "ROOM", "1500", 1);

        ok(search())
                .andExpect(jsonPath("$.items[*].id", contains(a.toString())))
                .andExpect(jsonPath("$.items[0].distanceKm").value(nullValue()));
    }

    // ---------- types ----------

    @Test
    void type_unOuPlusieursTypes() throws Exception {
        UUID room = listing("PUBLISHED", "ROOM", "1500", 1);
        UUID studio = listing("PUBLISHED", "STUDIO", "1500", 1);
        listing("PUBLISHED", "APARTMENT", "1500", 1);
        listing("PUBLISHED", "SHARED_ROOM", "1500", 1);

        ok(search().param("type", "ROOM"))
                .andExpect(jsonPath("$.items[*].id", contains(room.toString())));
        ok(search().param("type", "ROOM").param("type", "STUDIO"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(room.toString(), studio.toString())));
        ok(search().param("type", "ROOM,STUDIO"))
                .andExpect(jsonPath("$.total").value(2));
    }

    // ---------- équipements ----------

    @Test
    void amenities_tousLesEquipementsDemandesDoiventEtrePresents() throws Exception {
        UUID both = listing("PUBLISHED", "ROOM", "1500", 1);
        amenities(both, "WIFI", "KITCHEN", "DESK");
        UUID onlyWifi = listing("PUBLISHED", "ROOM", "1500", 1);
        amenities(onlyWifi, "WIFI");
        listing("PUBLISHED", "ROOM", "1500", 1);

        ok(search().param("amenities", "WIFI").param("amenities", "KITCHEN"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[*].id", contains(both.toString())));
        ok(search().param("amenities", "WIFI"))
                .andExpect(jsonPath("$.total").value(2));
    }

    // ---------- meublé, disponibilité, carte ----------

    @Test
    void furnished_filtre() throws Exception {
        UUID furnished = listing("PUBLISHED", "ROOM", "1500", 1, true, null, 0);
        listing("PUBLISHED", "ROOM", "1500", 1, false, null, 0);

        ok(search().param("furnished", "true"))
                .andExpect(jsonPath("$.items[*].id", contains(furnished.toString())));
    }

    @Test
    void availableFrom_disponibleALaDateDemandee() throws Exception {
        LocalDate today = LocalDate.now();
        UUID now = listing("PUBLISHED", "ROOM", "1500", 1, true, today, 0);
        UUID unknown = listing("PUBLISHED", "ROOM", "1500", 1, true, null, 0);
        listing("PUBLISHED", "ROOM", "1500", 1, true, today.plusDays(60), 0);

        ok(search().param("availableFrom", today.plusDays(10).toString()))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(now.toString(), unknown.toString())));
    }

    @Test
    void bbox_garde_les_annonces_de_la_zone() throws Exception {
        UUID inside = listing("PUBLISHED", "ROOM", "1500", 1);
        listing("PUBLISHED", "ROOM", "1500", 30); // ≈ 33 km plus au nord

        ok(get("/listings/search").with(loggedAs(tenant))
                .param("bbox", (LNG - 0.05) + "," + (LAT - 0.05) + "," + (LNG + 0.05) + "," + (LAT + 0.05)))
                .andExpect(jsonPath("$.items[*].id", contains(inside.toString())));
    }

    // ---------- pagination et tris ----------

    @Test
    void pagination_pageEtSize_totalEtRang() throws Exception {
        for (int i = 0; i < 5; i++) {
            listing("PUBLISHED", "ROOM", "1500", 1, true, null, i);
        }

        ok(search().param("size", "2").param("page", "0"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].rank").value(1))
                .andExpect(jsonPath("$.items[1].rank").value(2));
        ok(search().param("size", "2").param("page", "2"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].rank").value(5));
        ok(search().param("size", "2").param("page", "3"))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.total").value(5));
    }

    @Test
    void pagination_valeursParDefaut() throws Exception {
        ok(search()).andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20));
    }

    @Test
    void tri_prix_croissant() throws Exception {
        UUID high = listing("PUBLISHED", "ROOM", "2000", 1);
        UUID low = listing("PUBLISHED", "ROOM", "900", 1);
        UUID mid = listing("PUBLISHED", "ROOM", "1400", 1);

        ok(search().param("sort", "PRICE"))
                .andExpect(jsonPath("$.items[*].id", contains(low.toString(), mid.toString(), high.toString())));
    }

    @Test
    void tri_distance_croissante() throws Exception {
        profileWithEstablishment();
        UUID far = listing("PUBLISHED", "ROOM", "1500", 4);
        UUID near = listing("PUBLISHED", "ROOM", "1500", 1);
        UUID mid = listing("PUBLISHED", "ROOM", "1500", 2);

        ok(search().param("sort", "DISTANCE"))
                .andExpect(jsonPath("$.items[*].id", contains(near.toString(), mid.toString(), far.toString())));
    }

    @Test
    void tri_parDefaut_plusRecentesDAbord() throws Exception {
        UUID old = listing("PUBLISHED", "ROOM", "1500", 1, true, null, 300);
        UUID recent = listing("PUBLISHED", "ROOM", "1500", 1, true, null, 5);

        ok(search())
                .andExpect(jsonPath("$.items[*].id", contains(recent.toString(), old.toString())));
    }

    // ---------- contenu d'une carte ----------

    @Test
    void carte_champsDuContrat_etScoreProvisoire() throws Exception {
        UUID id = listing("PUBLISHED", "STUDIO", "1750", 1);
        jdbc.update("INSERT INTO listing_photo (listing_id, url, position, is_cover) VALUES (?, 'https://example.invalid/b.jpg', 1, false)", id);
        jdbc.update("INSERT INTO listing_photo (listing_id, url, position, is_cover) VALUES (?, 'https://example.invalid/a.jpg', 0, true)", id);
        jdbc.update("INSERT INTO owner_proof (listing_id, owner_id, document_type, file_ref, file_hash, status) "
                + "VALUES (?, ?, 'TITLE_DEED', 'ref', 'hash', 'VERIFIED')", id, owner);
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level) VALUES (?, 12, 'LOW')", id);

        ok(search())
                .andExpect(jsonPath("$.relaxed").value(nullValue()))
                .andExpect(jsonPath("$.items[0].id").value(id.toString()))
                .andExpect(jsonPath("$.items[0].title").value("Annonce de test"))
                .andExpect(jsonPath("$.items[0].type").value("STUDIO"))
                .andExpect(jsonPath("$.items[0].priceMonthly").value(1750.0))
                .andExpect(jsonPath("$.items[0].city").value("Al Hoceima"))
                .andExpect(jsonPath("$.items[0].coverUrl").value("https://example.invalid/a.jpg"))
                .andExpect(jsonPath("$.items[0].proofStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.items[0].riskLevel").value("LOW"))
                .andExpect(jsonPath("$.items[0].compatibilityPercent").value(80))
                .andExpect(jsonPath("$.items[0].rank").value(1))
                .andExpect(jsonPath("$.items[0].reviewCount").value(0));
    }

    // ---------- validation ----------

    @Test
    void parametresInvalides_400() throws Exception {
        assertValidationError(search().param("size", "0"), "size");
        assertValidationError(search().param("size", "101"), "size");
        assertValidationError(search().param("page", "-1"), "page");
        assertValidationError(search().param("sort", "NOPE"), "sort");
        assertValidationError(search().param("type", "CASTLE"), "type");
        assertValidationError(search().param("amenities", "POOL"), "amenities");
        assertValidationError(search().param("budgetMin", "2000").param("budgetMax", "1000"), "budgetMin");
        assertValidationError(search().param("budgetMin", "-5"), "budgetMin");
        assertValidationError(search().param("maxDistanceKm", "0"), "maxDistanceKm");
        mockMvc.perform(get("/listings/search").with(loggedAs(tenant)).param("bbox", "1,2,3"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/listings/search").with(loggedAs(tenant)).param("bbox", "5,0,1,10"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(search().param("page", "abc")).andExpect(status().isBadRequest());
        mockMvc.perform(search().param("availableFrom", "demain")).andExpect(status().isBadRequest());
    }

    // ---------- performance ----------

    @Test
    void performance_moinsDe300msSurUnJeuDeMilleAnnonces() throws Exception {
        profileWithEstablishment();
        jdbc.update("INSERT INTO listing (owner_id, title, type, price_monthly, city, status, furnished, "
                + "published_at, location) "
                + "SELECT ?, 'Perf ' || n, (ARRAY['ROOM','STUDIO','APARTMENT','SHARED_ROOM'])[1 + n % 4], "
                + "700 + (n * 13) % 2500, 'Al Hoceima', 'PUBLISHED', n % 2 = 0, now() - make_interval(mins => n), "
                + "ST_SetSRID(ST_MakePoint(?::float8 + ((n * 37) % 100 - 50) / 500.0, "
                + "?::float8 + ((n * 53) % 100 - 50) / 500.0), 4326)::geography "
                + "FROM generate_series(1, 1000) AS n", owner, LNG, LAT);
        jdbc.update("INSERT INTO listing_amenity (listing_id, amenity_code) "
                + "SELECT id, 'WIFI' FROM listing WHERE owner_id = ?", owner);

        MockHttpServletRequestBuilder filtered = search()
                .param("budgetMin", "800").param("budgetMax", "2500").param("maxDistanceKm", "8")
                .param("type", "ROOM").param("type", "STUDIO").param("amenities", "WIFI")
                .param("sort", "DISTANCE").param("size", "20");
        ok(filtered); // échauffement : plan de requête, connexions, sérialisation

        long start = System.nanoTime();
        ok(filtered).andExpect(jsonPath("$.items.length()").value(20));
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertTrue(millis < 300, "La recherche a pris " + millis + " ms (limite : 300 ms)");
    }
}
