package ma.shs.api.review;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Avis vérifiés et signalements (S3-B2). */
class ReviewIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;

    UUID owner;
    UUID tenant;
    UUID listing;

    @BeforeEach
    void setUp() {
        owner = TestUsers.create(jdbc);
        tenant = TestUsers.create(jdbc);
        listing = listing("PUBLISHED");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM review WHERE listing_id IN (SELECT id FROM listing WHERE owner_id = ?)", owner);
        jdbc.update("DELETE FROM booking WHERE listing_id IN (SELECT id FROM listing WHERE owner_id = ?)", owner);
        jdbc.update("DELETE FROM listing WHERE owner_id = ?", owner);
    }

    // ---------- outils ----------

    private UUID listing(String status) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, city, status) "
                        + "VALUES (?, 'Studio test', 'STUDIO', 1000, 'Al Hoceima', ?) RETURNING id",
                UUID.class, owner, status);
    }

    private UUID booking(UUID forTenant, String status) {
        return booking(listing, forTenant, status);
    }

    private UUID booking(UUID forListing, UUID forTenant, String status) {
        return jdbc.queryForObject(
                "INSERT INTO booking (reference, listing_id, tenant_id, start_date, end_date, status, "
                        + "monthly_price, total_estimated) VALUES (?, ?, ?, ?, ?, ?, 1000, 1000) RETURNING id",
                UUID.class, "SH-T-" + UUID.randomUUID().toString().substring(0, 8), forListing, forTenant,
                LocalDate.now().minusDays(60), LocalDate.now().minusDays(30), status);
    }

    private ResultActions review(UUID user, UUID booking, String json) throws Exception {
        return mockMvc.perform(post("/bookings/" + booking + "/review").with(loggedAs(user))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions report(UUID user, UUID forListing, String json) throws Exception {
        return mockMvc.perform(post("/listings/" + forListing + "/reports").with(loggedAs(user))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private BigDecimal ratingAvg() {
        return jdbc.queryForObject("SELECT rating_avg FROM listing WHERE id = ?", BigDecimal.class, listing);
    }

    private int reviewCount() {
        return jdbc.queryForObject("SELECT review_count FROM listing WHERE id = ?", Integer.class, listing);
    }

    // ---------- POST /bookings/{id}/review ----------

    @Test
    void avisSurSejourTermine_201_etNoteDeLAnnonceMiseAJour() throws Exception {
        UUID b = booking(tenant, "COMPLETED");

        review(tenant, b, "{\"rating\":4,\"comment\":\"Très bien situé\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rating").value(4))
                .andExpect(jsonPath("$.comment").value("Très bien situé"))
                .andExpect(jsonPath("$.authorName").value("Salma T."))
                .andExpect(jsonPath("$.id").exists());

        assertEquals(1, reviewCount());
        assertEquals(0, new BigDecimal("4.00").compareTo(ratingAvg()));
    }

    @Test
    void moyenneRecalculeeAvecPlusieursAvis() throws Exception {
        UUID other = TestUsers.create(jdbc);
        review(tenant, booking(tenant, "COMPLETED"), "{\"rating\":5}").andExpect(status().isCreated());
        review(other, booking(other, "COMPLETED"), "{\"rating\":2}").andExpect(status().isCreated());

        assertEquals(2, reviewCount());
        assertEquals(0, new BigDecimal("3.50").compareTo(ratingAvg()));
    }

    @Test
    void commentaireFacultatif() throws Exception {
        review(tenant, booking(tenant, "COMPLETED"), "{\"rating\":3}").andExpect(status().isCreated());
    }

    @Test
    void avisHorsSejourTermine_422_etRienEnregistre() throws Exception {
        for (String s : new String[] {"REQUESTED", "ACCEPTED", "REFUSED", "CANCELLED"}) {
            UUID b = booking(tenant, s);
            review(tenant, b, "{\"rating\":5}")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        }
        assertEquals(0, reviewCount());
        assertEquals(0, new BigDecimal("0").compareTo(ratingAvg()));
    }

    @Test
    void unAvisParReservation_secondEnvoi422() throws Exception {
        UUID b = booking(tenant, "COMPLETED");
        review(tenant, b, "{\"rating\":5}").andExpect(status().isCreated());

        review(tenant, b, "{\"rating\":1}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        assertEquals(1, reviewCount());
        assertEquals(0, new BigDecimal("5.00").compareTo(ratingAvg()));
    }

    @Test
    void reservationDUnAutreLocataire_404() throws Exception {
        UUID b = booking(tenant, "COMPLETED");
        UUID stranger = TestUsers.create(jdbc);

        review(stranger, b, "{\"rating\":5}").andExpect(status().isNotFound());
        assertEquals(0, reviewCount());
    }

    @Test
    void reservationInconnue_404() throws Exception {
        review(tenant, UUID.randomUUID(), "{\"rating\":5}").andExpect(status().isNotFound());
    }

    @Test
    void noteInvalide_400() throws Exception {
        UUID b = booking(tenant, "COMPLETED");
        review(tenant, b, "{\"rating\":0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.rating").exists());
        review(tenant, b, "{\"rating\":6}").andExpect(status().isBadRequest());
        review(tenant, b, "{}").andExpect(status().isBadRequest());
        review(tenant, b, "{\"rating\":3,\"comment\":\"" + "x".repeat(1001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.comment").exists());
        assertEquals(0, reviewCount());
    }

    @Test
    void reservationDevientNonReviewable_canReviewFalse() throws Exception {
        UUID b = booking(tenant, "COMPLETED");
        mockMvc.perform(get("/bookings/" + b).with(loggedAs(tenant)))
                .andExpect(jsonPath("$.canReview").value(true));
        review(tenant, b, "{\"rating\":5}").andExpect(status().isCreated());
        mockMvc.perform(get("/bookings/" + b).with(loggedAs(tenant)))
                .andExpect(jsonPath("$.canReview").value(false));
    }

    @Test
    void sansJeton_401() throws Exception {
        mockMvc.perform(post("/bookings/" + UUID.randomUUID() + "/review")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":5}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- GET /listings/{id}/reviews ----------

    @Test
    void listeDesAvis_plusRecentsEnPremier_sansDonneesPersonnelles() throws Exception {
        UUID other = TestUsers.create(jdbc);
        review(tenant, booking(tenant, "COMPLETED"), "{\"rating\":5,\"comment\":\"Ancien\"}");
        review(other, booking(other, "COMPLETED"), "{\"rating\":2,\"comment\":\"Récent\"}");
        jdbc.update("UPDATE review SET created_at = now() - interval '2 days' WHERE author_id = ?", tenant);

        mockMvc.perform(get("/listings/" + listing + "/reviews").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].comment", contains("Récent", "Ancien")))
                .andExpect(jsonPath("$[0].authorName").value("Salma T."))
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].authorId").doesNotExist());
    }

    @Test
    void listeDesAvis_pagination() throws Exception {
        for (int i = 0; i < 3; i++) {
            UUID u = TestUsers.create(jdbc);
            review(u, booking(u, "COMPLETED"), "{\"rating\":4}");
        }
        mockMvc.perform(get("/listings/" + listing + "/reviews").with(loggedAs(tenant)).param("size", "2"))
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/listings/" + listing + "/reviews").with(loggedAs(tenant))
                        .param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void annonceSansAvis_listeVide() throws Exception {
        mockMvc.perform(get("/listings/" + listing + "/reviews").with(loggedAs(tenant)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void annonceNonPublieeOuInconnue_404() throws Exception {
        UUID draft = listing("DRAFT");
        mockMvc.perform(get("/listings/" + draft + "/reviews").with(loggedAs(tenant)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/listings/" + UUID.randomUUID() + "/reviews").with(loggedAs(tenant)))
                .andExpect(status().isNotFound());
    }

    // ---------- POST /listings/{id}/reports ----------

    @Test
    void signalement_201() throws Exception {
        report(tenant, listing, "{\"reason\":\"FAKE_PHOTOS\",\"details\":\"Photos d'un autre logement\"}")
                .andExpect(status().isCreated());

        assertEquals("FAKE_PHOTOS", jdbc.queryForObject(
                "SELECT reason FROM report WHERE listing_id = ? AND reporter_id = ?",
                String.class, listing, tenant));
    }

    @Test
    void signalement_detailsFacultatifs() throws Exception {
        report(tenant, listing, "{\"reason\":\"OTHER\"}").andExpect(status().isCreated());
    }

    @Test
    void unSignalementParUtilisateurEtAnnonce_409() throws Exception {
        report(tenant, listing, "{\"reason\":\"DUPLICATE\"}").andExpect(status().isCreated());

        report(tenant, listing, "{\"reason\":\"OTHER\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REPORTED"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM report WHERE listing_id = ?",
                Integer.class, listing));
    }

    @Test
    void deuxUtilisateursPeuventSignalerLaMemeAnnonce() throws Exception {
        UUID other = TestUsers.create(jdbc);
        report(tenant, listing, "{\"reason\":\"DUPLICATE\"}").andExpect(status().isCreated());
        report(other, listing, "{\"reason\":\"DUPLICATE\"}").andExpect(status().isCreated());
    }

    @Test
    void signalerSaPropreAnnonce_403() throws Exception {
        report(owner, listing, "{\"reason\":\"OTHER\"}").andExpect(status().isForbidden());
    }

    @Test
    void motifInconnuOuAbsent_400() throws Exception {
        report(tenant, listing, "{\"reason\":\"PAS_UN_MOTIF\"}").andExpect(status().isBadRequest());
        report(tenant, listing, "{}").andExpect(status().isBadRequest());
        report(tenant, listing, "{\"reason\":\"OTHER\",\"details\":\"" + "x".repeat(1001) + "\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void signalerAnnonceNonPublieeOuInconnue_404() throws Exception {
        report(tenant, listing("DRAFT"), "{\"reason\":\"OTHER\"}").andExpect(status().isNotFound());
        report(tenant, UUID.randomUUID(), "{\"reason\":\"OTHER\"}").andExpect(status().isNotFound());
    }
}
