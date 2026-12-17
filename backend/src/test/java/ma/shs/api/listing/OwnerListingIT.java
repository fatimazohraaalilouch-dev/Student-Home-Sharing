package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.common.ApiException;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Tests de S2-A1 : brouillon, CRUD propriétaire, étapes, machine d'états. */
class OwnerListingIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    OwnerListingService service;

    // ---------- création et lecture ----------
    
    private void verifiedProof(UUID listing, UUID owner) {
        jdbc.update("INSERT INTO owner_proof (listing_id, owner_id, document_type, file_ref, file_hash, status, "
                + "verified_at) VALUES (?, ?, 'TITLE_DEED', 'test.bin', 'hash', 'VERIFIED', now())", listing, owner);
    }
    
    @Test
    void create_brouillonVide_renvoie201_statusDraft_etapeUn() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        mockMvc.perform(post("/me/listings").with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.draftStep").value(1))
                .andExpect(jsonPath("$.amenities.length()").value(0));
    }

    @Test
    void create_avecChampsEtEquipements_puisGetLesRenvoie() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        String id = create(owner, "{\"title\":\"Studio centre\",\"type\":\"STUDIO\",\"priceMonthly\":1800,"
                + "\"city\":\"Al Hoceima\",\"latitude\":35.2517,\"longitude\":-3.9372,"
                + "\"amenities\":[\"WIFI\",\"DESK\"],\"draftStep\":3}");

        mockMvc.perform(get("/me/listings/" + id).with(loggedAs(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Studio centre"))
                .andExpect(jsonPath("$.type").value("STUDIO"))
                .andExpect(jsonPath("$.priceMonthly").value(1800.0))
                .andExpect(jsonPath("$.draftStep").value(3))
                .andExpect(jsonPath("$.latitude").value(35.2517))
                .andExpect(jsonPath("$.longitude").value(-3.9372))
                .andExpect(jsonPath("$.amenities[0]").value("WIFI"))
                .andExpect(jsonPath("$.amenities[1]").value("DESK"));
    }

    @Test
    void create_donneesInvalides_renvoie400ValidationError() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        for (String json : new String[] {
                "{\"priceMonthly\":-5}",
                "{\"type\":\"VILLA\"}",
                "{\"amenities\":[\"PISCINE\"]}",
                "{\"latitude\":35.2}",
                "{\"draftStep\":9}"}) {
            mockMvc.perform(post("/me/listings").with(loggedAs(owner))
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void list_neMontreQueMesAnnonces_touteEtapeConfondue() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        listing(owner, "DRAFT");
        listing(owner, "PUBLISHED");
        listing(TestUsers.create(jdbc), "PUBLISHED");

        mockMvc.perform(get("/me/listings").with(loggedAs(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    // ---------- propriétaire uniquement ----------

    @Test
    void annonceD_unAutre_renvoie403Forbidden_surGetPatchDelete() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID other = TestUsers.create(jdbc);
        UUID id = listing(owner, "DRAFT");

        mockMvc.perform(get("/me/listings/" + id).with(loggedAs(other)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(patch("/me/listings/" + id).with(loggedAs(other))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Pirate\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/me/listings/" + id).with(loggedAs(other)))
                .andExpect(status().isForbidden());
        assertEquals("Studio test", jdbc.queryForObject("SELECT title FROM listing WHERE id = ?", String.class, id));
    }

    @Test
    void annonceInconnue_renvoie404() throws Exception {
        mockMvc.perform(get("/me/listings/" + UUID.randomUUID()).with(loggedAs(TestUsers.create(jdbc))))
                .andExpect(status().isNotFound());
    }

    // ---------- étapes de publication (PATCH) ----------

    @Test
    void patch_enregistreParEtape_etLeStatutResteDraft() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        String id = create(owner, "{\"title\":\"Chambre\",\"draftStep\":1}");

        mockMvc.perform(patch("/me/listings/" + id).with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priceMonthly\":900,\"draftStep\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Chambre"))
                .andExpect(jsonPath("$.priceMonthly").value(900.0))
                .andExpect(jsonPath("$.draftStep").value(2))
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void patch_neChangeJamaisLeStatut_memeSiLeCorpsContientStatus() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "DRAFT");

        mockMvc.perform(patch("/me/listings/" + id).with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PUBLISHED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void patch_surAnnoncePubliee_laLaisseePublished() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "PUBLISHED");

        mockMvc.perform(patch("/me/listings/" + id).with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"priceMonthly\":2500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.priceMonthly").value(2500.0));
    }

    @Test
    void patch_pendantLeControle_renvoie409InvalidState() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "UNDER_REVIEW");

        mockMvc.perform(patch("/me/listings/" + id).with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"X\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    // ---------- suppression ----------

    @Test
    void delete_brouillon_renvoie204_puisGetRenvoie404() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "DRAFT");

        mockMvc.perform(delete("/me/listings/" + id).with(loggedAs(owner))).andExpect(status().isNoContent());
        mockMvc.perform(get("/me/listings/" + id).with(loggedAs(owner))).andExpect(status().isNotFound());
    }

    @Test
    void delete_avecReservationAccepteeAVenir_renvoie409_etLAnnonceRestePresente() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "PUBLISHED");
        booking(id, TestUsers.create(jdbc), LocalDate.now().plusDays(10), LocalDate.now().plusDays(40), "ACCEPTED");

        mockMvc.perform(delete("/me/listings/" + id).with(loggedAs(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LISTING_HAS_UPCOMING_BOOKING"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM listing WHERE id = ?", Integer.class, id));
    }

    @Test
    void delete_publieeSansReservation_renvoie204() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "PUBLISHED");
        mockMvc.perform(delete("/me/listings/" + id).with(loggedAs(owner))).andExpect(status().isNoContent());
    }

    @Test
    void delete_enControleOuSuspendue_renvoie409InvalidState() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        for (String s : new String[] {"UNDER_REVIEW", "ON_HOLD", "SUSPENDED"}) {
            mockMvc.perform(delete("/me/listings/" + listing(owner, s)).with(loggedAs(owner)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        }
    }

    @Test
    void delete_avecHistoriqueDeReservations_renvoie409_sansErreur500() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "PUBLISHED");
        booking(id, TestUsers.create(jdbc), LocalDate.now().minusDays(40), LocalDate.now().minusDays(10), "COMPLETED");

        mockMvc.perform(delete("/me/listings/" + id).with(loggedAs(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    // ---------- machine d'états ----------

    @Test
    void changeStatus_parcoursCompletDeDocs06() {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "DRAFT");
        verifiedProof(id, owner); // S3-A2 : PUBLISHED exige un justificatif vérifié
        for (ListingStatus next : new ListingStatus[] {
                ListingStatus.UNDER_REVIEW, ListingStatus.PUBLISHED, ListingStatus.SUSPENDED,
                ListingStatus.UNDER_REVIEW, ListingStatus.ON_HOLD, ListingStatus.UNDER_REVIEW}) {
            service.changeStatus(id, next);
            assertEquals(next.name(), statusOf(id));
        }
    }

    @Test
    void changeStatus_renseignePublishedAtALaPremierePublication() {
        UUID owner = TestUsers.create(jdbc);
        UUID id = listing(owner, "UNDER_REVIEW");
        verifiedProof(id, owner);
        service.changeStatus(id, ListingStatus.PUBLISHED);
        assertNotNull(jdbc.queryForObject("SELECT published_at FROM listing WHERE id = ?",
                java.sql.Timestamp.class, id));
    }

    @Test
    void changeStatus_transitionInterdite_renvoieInvalidState_etLeStatutNeBougePas() {
        assertForbidden("DRAFT", ListingStatus.PUBLISHED);
        assertForbidden("DRAFT", ListingStatus.ON_HOLD);
        assertForbidden("UNDER_REVIEW", ListingStatus.DRAFT);
        assertForbidden("PUBLISHED", ListingStatus.UNDER_REVIEW);
        assertForbidden("ON_HOLD", ListingStatus.PUBLISHED);
        assertForbidden("SUSPENDED", ListingStatus.PUBLISHED);
    }

    // ---------- outils ----------

    private void assertForbidden(String from, ListingStatus to) {
        UUID id = listing(TestUsers.create(jdbc), from);
        ApiException e = assertThrows(ApiException.class, () -> service.changeStatus(id, to));
        assertEquals("INVALID_STATE", e.code());
        assertEquals(from, statusOf(id));
    }

    private String create(UUID owner, String json) throws Exception {
        String body = mockMvc.perform(post("/me/listings").with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private UUID listing(UUID owner, String status) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, city, status) "
                        + "VALUES (?, 'Studio test', 'STUDIO', 2000, 'Al Hoceima', ?) RETURNING id",
                UUID.class, owner, status);
    }

    private void booking(UUID listing, UUID tenant, LocalDate start, LocalDate end, String status) {
        jdbc.update("INSERT INTO booking (reference, listing_id, tenant_id, start_date, end_date, status, "
                        + "monthly_price, total_estimated) VALUES (?, ?, ?, ?, ?, ?, 1000, 1000)",
                "SH-T-" + UUID.randomUUID().toString().substring(0, 8), listing, tenant, start, end, status);
    }

    private String statusOf(UUID id) {
        return jdbc.queryForObject("SELECT status FROM listing WHERE id = ?", String.class, id);
    }
}