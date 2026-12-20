package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.listing.IntelligenceClient.TrustOther;
import ma.shs.api.listing.IntelligenceClient.TrustReason;
import ma.shs.api.listing.IntelligenceClient.TrustRequest;
import ma.shs.api.listing.IntelligenceClient.TrustResponse;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;

/**
 * Indice de risque (S3-A3). Le service intelligence est simulé : on vérifie ce que fait l'API autour du
 * calcul (données envoyées, lecture, stockage, erreurs), pas les règles elles-mêmes (testées en pytest).
 * Données fictives ; prix distinctifs pour ne pas se confondre avec les annonces de démonstration.
 */
class TrustIT extends IntegrationTestBase {

    private static final double LNG = -3.861684;
    private static final double LAT = 35.172465;
    private static final double KM = 0.009;
    private static final String MEDIUM_JSON = "[{\"code\":\"ENOUGH_PHOTOS\",\"passed\":true,"
            + "\"text\":\"3 photos ou plus.\"},{\"code\":\"PRICE_FAR_BELOW_ZONE\",\"passed\":false,"
            + "\"text\":\"Loyer bas\"}]";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TrustService trusts;
    @MockBean
    IntelligenceClient intelligence;

    UUID owner;
    UUID other;
    UUID tenant;

    @BeforeEach
    void setUp() {
        owner = TestUsers.create(jdbc);
        other = TestUsers.create(jdbc);
        tenant = TestUsers.create(jdbc);
        when(intelligence.trust(any())).thenReturn(new TrustResponse(35, "MEDIUM", List.of(
                new TrustReason("ENOUGH_PHOTOS", true, "3 photos ou plus."),
                new TrustReason("PRICE_FAR_BELOW_ZONE", false, "Loyer bas"))));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM listing WHERE owner_id IN (?, ?)", owner, other);
    }

    // ---------- outils ----------

    private UUID listing(UUID ownerId, String status, String type, String price, double km, String description) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, description, type, price_monthly, city, status, "
                        + "published_at, location) "
                        + "VALUES (?, 'Annonce de test', ?, ?, ?::numeric, 'Al Hoceima', ?, now(), "
                        + "ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography) RETURNING id",
                UUID.class, ownerId, description, type, price, status, LNG, LAT + km * KM);
    }

    private void photo(UUID listing, int position, String phash) {
        jdbc.update("INSERT INTO listing_photo (listing_id, url, position, is_cover, phash) "
                + "VALUES (?, '/media/test.png', ?, ?, ?)", listing, position, position == 0, phash);
    }

    private void score(UUID listing, int score, String level, String reasons, String age) {
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level, reasons, computed_at) "
                + "VALUES (?, ?, ?, ?::jsonb, now() - ?::interval)", listing, score, level, reasons, age);
    }

    private static boolean hasPrice(List<BigDecimal> prices, String value) {
        return prices.stream().anyMatch(p -> p.compareTo(new BigDecimal(value)) == 0);
    }

    // ---------- GET /listings/{id}/trust ----------

    @Test
    void trust_renvoieLeDernierIndice_controlesReussisEtPointsDAttentionSepares() throws Exception {
        UUID id = listing(owner, "PUBLISHED", "ROOM", "1234", 1, "Description");
        score(id, 80, "HIGH", "[]", "2 days");
        score(id, 42, "MEDIUM", MEDIUM_JSON, "0 seconds");

        mockMvc.perform(get("/listings/" + id + "/trust").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskScore").value(42))
                .andExpect(jsonPath("$.level").value("MEDIUM"))
                .andExpect(jsonPath("$.passedChecks.length()").value(1))
                .andExpect(jsonPath("$.passedChecks[0]").value("3 photos ou plus."))
                .andExpect(jsonPath("$.attentionPoints.length()").value(1))
                .andExpect(jsonPath("$.attentionPoints[0]").value("Loyer bas"))
                .andExpect(jsonPath("$.computedAt").exists());
        verifyNoInteractions(intelligence);
    }

    @Test
    void trust_ancienFormatDeRaisons_listesVides_sansErreur() throws Exception {
        UUID empty = listing(owner, "PUBLISHED", "ROOM", "1234", 1, "Description");
        score(empty, 10, "LOW", "[]", "0 seconds");
        UUID old = listing(owner, "PUBLISHED", "ROOM", "1234", 1, "Description");
        score(old, 10, "LOW", "[\"ancien texte\"]", "0 seconds");

        for (UUID id : List.of(empty, old)) {
            mockMvc.perform(get("/listings/" + id + "/trust").with(loggedAs(tenant)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.level").value("LOW"))
                    .andExpect(jsonPath("$.passedChecks.length()").value(0))
                    .andExpect(jsonPath("$.attentionPoints.length()").value(0));
        }
    }

    @Test
    void trust_sansIndiceEnregistre_leCalculeUneFois_puisLeGarde() throws Exception {
        UUID id = listing(owner, "PUBLISHED", "ROOM", "1234", 1, "Description");

        mockMvc.perform(get("/listings/" + id + "/trust").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskScore").value(35))
                .andExpect(jsonPath("$.level").value("MEDIUM"))
                .andExpect(jsonPath("$.passedChecks[0]").value("3 photos ou plus."))
                .andExpect(jsonPath("$.attentionPoints[0]").value("Loyer bas"));
        mockMvc.perform(get("/listings/" + id + "/trust").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskScore").value(35));

        verify(intelligence, times(1)).trust(any());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM trust_score WHERE listing_id = ?",
                Integer.class, id));
    }

    @Test
    void trust_serviceIndisponible_503_etRienNEstEnregistre() throws Exception {
        doThrow(new ResourceAccessException("service arrêté")).when(intelligence).trust(any());
        UUID id = listing(owner, "PUBLISHED", "ROOM", "1234", 1, "Description");

        mockMvc.perform(get("/listings/" + id + "/trust").with(loggedAs(tenant)))
                .andExpect(status().isServiceUnavailable());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM trust_score WHERE listing_id = ?",
                Integer.class, id));
    }

    @Test
    void trust_niveauInconnuDuService_503_etRienNEstEnregistre() throws Exception {
        when(intelligence.trust(any())).thenReturn(new TrustResponse(10, "BIZARRE", List.of()));
        UUID id = listing(owner, "PUBLISHED", "ROOM", "1234", 1, "Description");

        mockMvc.perform(get("/listings/" + id + "/trust").with(loggedAs(tenant)))
                .andExpect(status().isServiceUnavailable());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM trust_score WHERE listing_id = ?",
                Integer.class, id));
    }

    @Test
    void trust_annonceNonPubliee_ouInconnue_404() throws Exception {
        UUID draft = listing(owner, "DRAFT", "ROOM", "1234", 1, "Description");
        UUID review = listing(owner, "UNDER_REVIEW", "ROOM", "1234", 1, "Description");

        for (UUID id : List.of(draft, review, UUID.randomUUID())) {
            mockMvc.perform(get("/listings/" + id + "/trust").with(loggedAs(tenant)))
                    .andExpect(status().isNotFound());
        }
        verifyNoInteractions(intelligence);
    }

    @Test
    void trust_sansJeton_401() throws Exception {
        mockMvc.perform(get("/listings/" + UUID.randomUUID() + "/trust")).andExpect(status().isUnauthorized());
    }

    // ---------- données envoyées au service ----------

    @Test
    void requete_annoncePhotosAutresAnnoncesEtPrixDeLaZone() {
        UUID target = listing(owner, "UNDER_REVIEW", "ROOM", "1500", 1, "Ma description");
        photo(target, 0, "ffff0000ffff0000");
        photo(target, 1, null); // photo sans empreinte : comptée, mais sans empreinte à comparer
        UUID copy = listing(other, "PUBLISHED", "ROOM", "1234", 2, "Texte d'une autre annonce");
        photo(copy, 0, "0123456789abcdef");
        UUID sameOwner = listing(owner, "PUBLISHED", "ROOM", "1235", 2, "Même propriétaire");
        UUID draft = listing(other, "DRAFT", "ROOM", "1236", 1, "Brouillon");
        UUID studio = listing(other, "PUBLISHED", "STUDIO", "2987", 1, "Un studio");
        UUID faraway = listing(other, "PUBLISHED", "ROOM", "876", 30, "Une annonce lointaine");

        TrustRequest r = trusts.buildRequest(target);

        assertEquals(target.toString(), r.listingId());
        assertEquals("Ma description", r.description());
        assertEquals(0, new BigDecimal("1500").compareTo(r.priceMonthly()));
        assertEquals(2, r.photoCount());
        assertEquals(List.of("ffff0000ffff0000"), r.photoHashes());

        Set<String> ids = r.others().stream().map(TrustOther::id).collect(Collectors.toSet());
        assertTrue(ids.contains(copy.toString()));
        assertTrue(ids.contains(studio.toString()));
        assertTrue(ids.contains(faraway.toString()));
        assertFalse(ids.contains(sameOwner.toString()), "même propriétaire : pas un signal");
        assertFalse(ids.contains(draft.toString()), "brouillon exclu");
        assertFalse(ids.contains(target.toString()));
        TrustOther copyData = r.others().stream().filter(o -> o.id().equals(copy.toString())).findFirst().get();
        assertEquals("Texte d'une autre annonce", copyData.description());
        assertEquals(List.of("0123456789abcdef"), copyData.photoHashes());

        // zone : PUBLISHED, même type, à moins de 5 km
        assertTrue(hasPrice(r.zonePrices(), "1234"));
        assertTrue(hasPrice(r.zonePrices(), "1235"));
        assertFalse(hasPrice(r.zonePrices(), "1236"), "brouillon exclu");
        assertFalse(hasPrice(r.zonePrices(), "2987"), "autre type exclu");
        assertFalse(hasPrice(r.zonePrices(), "876"), "hors de 5 km exclu");
    }

    @Test
    void requete_annonceSansPosition_aucunPrixDeZone_etDescriptionLongueTronquee() {
        UUID target = jdbc.queryForObject(
                "INSERT INTO listing (owner_id, description, type, price_monthly, status) "
                        + "VALUES (?, ?, 'ROOM', 1500, 'UNDER_REVIEW') RETURNING id",
                UUID.class, owner, "a".repeat(6_000));

        TrustRequest r = trusts.buildRequest(target);

        assertEquals(TrustService.MAX_DESCRIPTION, r.description().length());
        assertTrue(r.zonePrices().isEmpty());
        assertEquals(0, r.photoCount());
        assertTrue(r.photoHashes().isEmpty());
    }

    @Test
    void requete_annonceInconnue_404() {
        org.junit.jupiter.api.Assertions.assertThrows(ma.shs.api.common.ApiException.class,
                () -> trusts.buildRequest(UUID.randomUUID()));
    }

    @Test
    void raisonsEnJson_codePassedEtTexte() {
        String json = trusts.reasonsJson(List.of(new TrustReason("A", true, "Texte")));
        assertTrue(json.contains("\"code\":\"A\"") && json.contains("\"passed\":true")
                && json.contains("\"text\":\"Texte\""));
        assertEquals("[]", trusts.reasonsJson(null));
    }
}
