package ma.shs.api.booking;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Tests des demandes côté propriétaire : liste, acceptation, refus, chevauchement, concurrence. */
class BookingOwnerIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    BookingService bookingService;
    // ---------- job « Terminée » ----------

    @Test
    void completeEnded_passeSeulementLesAccepteesDontLeDepartEstAtteint() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner);
        UUID ended = booking(listing, TestUsers.create(jdbc), in(-30), in(-10), "ACCEPTED");
        UUID endsToday = booking(listing, TestUsers.create(jdbc), in(-9), in(0), "ACCEPTED");
        UUID ongoing = booking(listing, TestUsers.create(jdbc), in(1), in(10), "ACCEPTED");
        UUID oldRequest = booking(listing, TestUsers.create(jdbc), in(-30), in(-10), "REQUESTED");
        UUID refused = booking(listing, TestUsers.create(jdbc), in(-30), in(-10), "REFUSED");

        bookingService.completeEnded(in(0));

        assertEquals("COMPLETED", statusOf(ended));
        assertEquals("COMPLETED", statusOf(endsToday));
        assertEquals("ACCEPTED", statusOf(ongoing));
        assertEquals("REQUESTED", statusOf(oldRequest));
        assertEquals("REFUSED", statusOf(refused));
    }

    // ---------- outils ----------

    private UUID listing(UUID owner) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, city, status) "
                        + "VALUES (?, 'Studio test', 'STUDIO', 2000, 'Al Hoceima', 'PUBLISHED') RETURNING id",
                UUID.class, owner);
    }

    private UUID booking(UUID listing, UUID tenant, LocalDate start, LocalDate end, String status) {
        return jdbc.queryForObject(
                "INSERT INTO booking (reference, listing_id, tenant_id, start_date, end_date, status, "
                        + "monthly_price, total_estimated) VALUES (?, ?, ?, ?, ?, ?, 1000, 1000) RETURNING id",
                UUID.class, "SH-T-" + UUID.randomUUID().toString().substring(0, 8),
                listing, tenant, start, end, status);
    }

    private String statusOf(UUID bookingId) {
        return jdbc.queryForObject("SELECT status FROM booking WHERE id = ?", String.class, bookingId);
    }

    private LocalDate in(int days) {
        return LocalDate.now().plusDays(days);
    }

    // ---------- liste des demandes reçues ----------

    @Test
    void list_montreLesDemandesDeMesAnnonces_RequestedEnPremier_etRienPourUnAutre() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner);
        booking(listing, TestUsers.create(jdbc), in(30), in(40), "ACCEPTED");
        booking(listing, TestUsers.create(jdbc), in(10), in(20), "REQUESTED");

        mockMvc.perform(get("/me/booking-requests").with(loggedAs(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].status").value("REQUESTED"))
                .andExpect(jsonPath("$[1].status").value("ACCEPTED"));

        mockMvc.perform(get("/me/booking-requests").with(loggedAs(TestUsers.create(jdbc))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // ---------- acceptation ----------

    @Test
    void accept_parLeProprietaire_passeAAccepted() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = booking(listing(owner), TestUsers.create(jdbc), in(10), in(20), "REQUESTED");

        mockMvc.perform(post("/bookings/" + id + "/accept").with(loggedAs(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("ACCEPTED", statusOf(id));
    }

    @Test
    void accept_parUnNonProprietaire_renvoie404_etLeStatutNeChangePas() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID id = booking(listing(owner), tenant, in(10), in(20), "REQUESTED");

        mockMvc.perform(post("/bookings/" + id + "/accept").with(loggedAs(tenant)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/bookings/" + id + "/accept").with(loggedAs(TestUsers.create(jdbc))))
                .andExpect(status().isNotFound());
        assertEquals("REQUESTED", statusOf(id));
    }

    @Test
    void accept_demandeDejaTraitee_renvoie409InvalidState() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner);
        UUID refused = booking(listing, TestUsers.create(jdbc), in(10), in(20), "REFUSED");
        UUID cancelled = booking(listing, TestUsers.create(jdbc), in(30), in(40), "CANCELLED");
        UUID accepted = booking(listing, TestUsers.create(jdbc), in(50), in(60), "ACCEPTED");

        for (UUID id : List.of(refused, cancelled, accepted)) {
            mockMvc.perform(post("/bookings/" + id + "/accept").with(loggedAs(owner)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BOOKING_INVALID_STATE"));
        }
    }

    @Test
    void accept_chevauchantUneAcceptee_renvoie409DatesConflict_etResteRequested() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner);
        booking(listing, TestUsers.create(jdbc), in(10), in(20), "ACCEPTED");
        UUID id = booking(listing, TestUsers.create(jdbc), in(20), in(30), "REQUESTED"); // jour de départ commun

        mockMvc.perform(post("/bookings/" + id + "/accept").with(loggedAs(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_DATES_CONFLICT"));
        assertEquals("REQUESTED", statusOf(id));
    }

    // ---------- refus ----------

    @Test
    void refuse_parLeProprietaire_passeARefused_puisNePeutPasEtreRepete() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = booking(listing(owner), TestUsers.create(jdbc), in(10), in(20), "REQUESTED");

        mockMvc.perform(post("/bookings/" + id + "/refuse").with(loggedAs(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSED"));
        mockMvc.perform(post("/bookings/" + id + "/refuse").with(loggedAs(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_INVALID_STATE"));
    }

    @Test
    void refuse_parUnNonProprietaire_renvoie404() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID tenant = TestUsers.create(jdbc);
        UUID id = booking(listing(owner), tenant, in(10), in(20), "REQUESTED");

        mockMvc.perform(post("/bookings/" + id + "/refuse").with(loggedAs(tenant)))
                .andExpect(status().isNotFound());
        assertEquals("REQUESTED", statusOf(id));
    }

    // ---------- concurrence (critère d'acceptation de S2-C2) ----------

    @Test
    void deuxAcceptationsQuiSeChevauchent_enParallele_uneSeuleReussit_l_autreRecoit409() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner);
        UUID a = booking(listing, TestUsers.create(jdbc), in(10), in(20), "REQUESTED");
        UUID b = booking(listing, TestUsers.create(jdbc), in(15), in(25), "REQUESTED");

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Integer> statuses;
        try {
            Future<Integer> fa = pool.submit(acceptStatus(owner, a, start));
            Future<Integer> fb = pool.submit(acceptStatus(owner, b, start));
            start.countDown();
            statuses = new ArrayList<>(List.of(fa.get(), fb.get()));
        } finally {
            pool.shutdownNow();
        }
        Collections.sort(statuses);
        assertEquals(List.of(200, 409), statuses);

        Integer accepted = jdbc.queryForObject(
                "SELECT count(*) FROM booking WHERE listing_id = ? AND status = 'ACCEPTED'",
                Integer.class, listing);
        assertEquals(1, accepted);
    }

    /** Appelle vraiment la route HTTP et renvoie le code de réponse. */
    private Callable<Integer> acceptStatus(UUID owner, UUID bookingId, CountDownLatch start) {
        return () -> {
            start.await();
            return mockMvc.perform(post("/bookings/" + bookingId + "/accept").with(loggedAs(owner)))
                    .andReturn().getResponse().getStatus();
        };
    }
}