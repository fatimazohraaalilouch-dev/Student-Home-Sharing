package ma.shs.api.booking;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Tests des réservations côté locataire : demande, conflit de dates, lecture, liste, annulation. */
class BookingIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;

    // ---------- outils ----------

    private UUID listing(UUID owner, String status, String price) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, city, status) "
                        + "VALUES (?, 'Studio test', 'STUDIO', ?::numeric, 'Al Hoceima', ?) RETURNING id",
                UUID.class, owner, price, status);
    }

    private UUID booking(UUID listing, UUID tenant, LocalDate start, LocalDate end, String status) {
        return jdbc.queryForObject(
                "INSERT INTO booking (reference, listing_id, tenant_id, start_date, end_date, status, "
                        + "monthly_price, total_estimated) VALUES (?, ?, ?, ?, ?, ?, 1000, 1000) RETURNING id",
                UUID.class, "SH-T-" + UUID.randomUUID().toString().substring(0, 8),
                listing, tenant, start, end, status);
    }

    private String body(LocalDate start, LocalDate end) {
        return "{\"startDate\":\"" + start + "\",\"endDate\":\"" + end + "\"}";
    }

    private LocalDate in(int days) {
        return LocalDate.now().plusDays(days);
    }

    // ---------- création ----------

    @Test
    void create_nominal_renvoie201AvecReferenceEtTotal() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "3000");

        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(10), in(40))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(jsonPath("$.reference").value(matchesPattern("SH-\\d{4}-\\d{4,}")))
                .andExpect(jsonPath("$.serviceFee").value(0))
                .andExpect(jsonPath("$.monthlyPrice").value(3000.0))
                .andExpect(jsonPath("$.totalEstimated").value(3000.0))
                .andExpect(jsonPath("$.listing.id").value(listing.toString()));
    }

    @Test
    void create_chevauchantUneReservationAcceptee_renvoie409() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");
        booking(listing, TestUsers.create(jdbc), in(10), in(20), "ACCEPTED");

        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(15), in(25))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_DATES_CONFLICT"));
    }

    @Test
    void create_commencantLeJourDeDepartDUneAcceptee_renvoie409_bornesIncluses() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");
        booking(listing, TestUsers.create(jdbc), in(10), in(20), "ACCEPTED");

        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(20), in(30))))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(21), in(30))))
                .andExpect(status().isCreated());
    }

    @Test
    void create_chevauchantSeulementUneDemande_estAccepte() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");
        booking(listing, TestUsers.create(jdbc), in(10), in(20), "REQUESTED");

        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(TestUsers.create(jdbc)))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(12), in(22))))
                .andExpect(status().isCreated());
    }

    @Test
    void create_datesInvalides_renvoie400AvecLeChamp() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");

        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(20), in(10))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.endDate").exists());
        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(-5), in(10))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.startDate").exists());
        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.startDate").exists());
    }

    @Test
    void create_annonceNonPublieeOuInconnue_renvoie404() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID draft = listing(owner, "DRAFT", "2000");

        mockMvc.perform(post("/listings/" + draft + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(10), in(20))))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/listings/" + UUID.randomUUID() + "/bookings").with(loggedAs(tenant))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(10), in(20))))
                .andExpect(status().isNotFound());
    }

    @Test
    void create_surSaPropreAnnonce_renvoie403() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");

        mockMvc.perform(post("/listings/" + listing + "/bookings").with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(body(in(10), in(20))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    // ---------- lecture ----------

    @Test
    void get_visiblePourLeLocataireEtLeProprietaire_pas_pourUnTiers() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID stranger = TestUsers.create(jdbc);
        UUID id = booking(listing(owner, "PUBLISHED", "2000"), tenant, in(10), in(20), "REQUESTED");

        mockMvc.perform(get("/bookings/" + id).with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()));
        mockMvc.perform(get("/bookings/" + id).with(loggedAs(owner)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/bookings/" + id).with(loggedAs(stranger)))
                .andExpect(status().isNotFound());
    }

    @Test
    void list_activeEtHistory_separentLesStatuts() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");
        booking(listing, tenant, in(10), in(20), "REQUESTED");
        booking(listing, tenant, in(30), in(40), "ACCEPTED");
        booking(listing, tenant, in(50), in(60), "CANCELLED");

        mockMvc.perform(get("/me/bookings").param("scope", "active").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/me/bookings").param("scope", "history").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"));
        mockMvc.perform(get("/me/bookings").param("scope", "autre").with(loggedAs(tenant)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.scope").exists());
    }

    // ---------- annulation ----------

    @Test
    void cancel_demandeEnCours_passeAAnnuleeEtNePeutPasEtreRepetee() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID id = booking(listing(owner, "PUBLISHED", "2000"), tenant, in(10), in(20), "REQUESTED");

        mockMvc.perform(post("/bookings/" + id + "/cancel").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(post("/bookings/" + id + "/cancel").with(loggedAs(tenant)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_INVALID_STATE"));
    }

    @Test
    void cancel_acceptee_avantLeDebut_ok_et_apresLeDebut_refusee() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");
        UUID future = booking(listing, tenant, in(10), in(20), "ACCEPTED");
        UUID started = booking(listing, tenant, in(-1), in(5), "ACCEPTED");

        mockMvc.perform(post("/bookings/" + future + "/cancel").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(post("/bookings/" + started + "/cancel").with(loggedAs(tenant)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_INVALID_STATE"));
    }

    @Test
    void cancel_reservationDUnAutreLocataire_renvoie404() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID id = booking(listing(owner, "PUBLISHED", "2000"), tenant, in(10), in(20), "REQUESTED");

        mockMvc.perform(post("/bookings/" + id + "/cancel").with(loggedAs(TestUsers.create(jdbc))))
                .andExpect(status().isNotFound());
    }

    // ---------- concurrence (critère d'acceptation) ----------

    @Test
    void deuxAcceptationsQuiSeChevauchent_enParallele_uneSeuleReussit() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED", "2000");
        UUID a = booking(listing, TestUsers.create(jdbc), in(10), in(20), "REQUESTED");
        UUID b = booking(listing, TestUsers.create(jdbc), in(15), in(25), "REQUESTED");

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> acceptA = accept(a, start);
            Callable<Boolean> acceptB = accept(b, start);
            Future<Boolean> fa = pool.submit(acceptA);
            Future<Boolean> fb = pool.submit(acceptB);
            start.countDown();

            int successes = (fa.get() ? 1 : 0) + (fb.get() ? 1 : 0);
            assertEquals(1, successes, "une seule acceptation doit réussir");
        } finally {
            pool.shutdownNow();
        }

        Integer accepted = jdbc.queryForObject(
                "SELECT count(*) FROM booking WHERE listing_id = ? AND status = 'ACCEPTED'",
                Integer.class, listing);
        assertEquals(1, accepted);
    }

    /** Tente de passer la réservation à ACCEPTED ; renvoie false si la base refuse le chevauchement. */
    private Callable<Boolean> accept(UUID bookingId, CountDownLatch start) {
        return () -> {
            start.await();
            try {
                jdbc.update("UPDATE booking SET status = 'ACCEPTED' WHERE id = ?", bookingId);
                return true;
            } catch (Exception e) {
                return false;
            }
        };
    }
}