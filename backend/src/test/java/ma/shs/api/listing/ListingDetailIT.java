package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Tests de GET /listings/{id} et des favoris (S2-B2). Les annonces de chaque test sont effacées ensuite. */
class ListingDetailIT extends IntegrationTestBase {

    private static final double LNG = -3.861684;
    private static final double LAT = 35.172465;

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

    private UUID listing(String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO listing (id, owner_id, title, description, type, price_monthly, "
                        + "charges_included, deposit_amount, address_text, city, surface_m2, bedrooms, furnished, "
                        + "available_from, status, rating_avg, review_count, published_at, location) "
                        + "VALUES (?, ?, 'Studio près de l''école', 'Calme et lumineux', 'STUDIO', 1800, true, "
                        + "1800, '12 rue secrète', 'Al Hoceima', 24.5, 1, true, '2027-01-15', ?, 4.5, 7, now(), "
                        + "ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography)",
                id, owner, status, LNG, LAT + 0.018);
        return id;
    }

    private void profileWithEstablishment() {
        UUID establishment = jdbc.queryForObject(
                "SELECT id FROM establishment WHERE name LIKE '%ENSAH%'", UUID.class);
        jdbc.update("INSERT INTO tenant_profile (user_id, establishment_id) VALUES (?, ?)",
                tenant, establishment);
    }

    // ---------- GET /listings/{id} ----------

    @Test
    void detail_sansJeton_401() throws Exception {
        mockMvc.perform(get("/listings/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void detail_annoncePubliee_champsPhotosEtEquipements() throws Exception {
        UUID id = listing("PUBLISHED");
        jdbc.update("INSERT INTO listing_amenity (listing_id, amenity_code) VALUES (?, 'DESK'), (?, 'WIFI')", id, id);
        jdbc.update("INSERT INTO listing_photo (listing_id, url, position, is_cover) "
                + "VALUES (?, 'https://example.invalid/2.jpg', 1, false), (?, 'https://example.invalid/1.jpg', 0, true)", id, id);
        jdbc.update("INSERT INTO owner_proof (listing_id, owner_id, document_type, file_ref, file_hash, status) "
                + "VALUES (?, ?, 'TITLE_DEED', 'ref', 'hash', 'VERIFIED')", id, owner);
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level) VALUES (?, 10, 'LOW')", id);
        profileWithEstablishment();

        mockMvc.perform(get("/listings/" + id).with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.title").value("Studio près de l'école"))
                .andExpect(jsonPath("$.type").value("STUDIO"))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.priceMonthly").value(1800.0))
                .andExpect(jsonPath("$.description").value("Calme et lumineux"))
                .andExpect(jsonPath("$.chargesIncluded").value(true))
                .andExpect(jsonPath("$.depositAmount").value(1800.0))
                .andExpect(jsonPath("$.availableFrom").value("2027-01-15"))
                .andExpect(jsonPath("$.surfaceM2").value(24.5))
                .andExpect(jsonPath("$.bedrooms").value(1))
                .andExpect(jsonPath("$.furnished").value(true))
                .andExpect(jsonPath("$.ratingAvg").value(4.5))
                .andExpect(jsonPath("$.reviewCount").value(7))
                .andExpect(jsonPath("$.amenities", contains("WIFI", "DESK")))
                .andExpect(jsonPath("$.photos.length()").value(2))
                .andExpect(jsonPath("$.photos[0].url").value("https://example.invalid/1.jpg"))
                .andExpect(jsonPath("$.photos[0].isCover").value(true))
                .andExpect(jsonPath("$.photos[0].position").value(0))
                .andExpect(jsonPath("$.coverUrl").value("https://example.invalid/1.jpg"))
                .andExpect(jsonPath("$.proofStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.riskLevel").value("LOW"))
                .andExpect(jsonPath("$.compatibilityPercent").value(80))
                .andExpect(jsonPath("$.rank").value(nullValue()))
                .andExpect(jsonPath("$.distanceKm").value(closeTo(2.0, 0.1)))
                // l'adresse exacte n'est jamais exposée
                .andExpect(jsonPath("$.addressText").doesNotExist());
    }

    @Test
    void detail_sansEtablissementDansLeProfil_distanceNull() throws Exception {
        UUID id = listing("PUBLISHED");

        mockMvc.perform(get("/listings/" + id).with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.distanceKm").value(nullValue()))
                .andExpect(jsonPath("$.amenities.length()").value(0))
                .andExpect(jsonPath("$.photos.length()").value(0));
    }

    @Test
    void detail_annonceNonPubliee_404() throws Exception {
        for (String status : new String[] {"DRAFT", "UNDER_REVIEW", "ON_HOLD", "SUSPENDED"}) {
            UUID id = listing(status);
            mockMvc.perform(get("/listings/" + id).with(loggedAs(tenant)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    @Test
    void detail_annonceNonPubliee_404MemePourSonProprietaire() throws Exception {
        UUID id = listing("DRAFT");

        mockMvc.perform(get("/listings/" + id).with(loggedAs(owner))).andExpect(status().isNotFound());
    }

    @Test
    void detail_identifiantInconnuOuInvalide() throws Exception {
        mockMvc.perform(get("/listings/" + UUID.randomUUID()).with(loggedAs(tenant)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get("/listings/pas-un-uuid").with(loggedAs(tenant)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ---------- favoris ----------

    @Test
    void favoris_sansJeton_401() throws Exception {
        mockMvc.perform(get("/favorites")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/favorites/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/favorites/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void favoris_ajouterEstIdempotent_etApparaitDansLaListe() throws Exception {
        UUID id = listing("PUBLISHED");

        mockMvc.perform(put("/favorites/" + id).with(loggedAs(tenant))).andExpect(status().isNoContent());
        mockMvc.perform(put("/favorites/" + id).with(loggedAs(tenant))).andExpect(status().isNoContent());

        mockMvc.perform(get("/favorites").with(loggedAs(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].rank").value(1))
                .andExpect(jsonPath("$[0].compatibilityPercent").value(80));
        Integer rows = jdbc.queryForObject(
                "SELECT count(*) FROM favorite WHERE user_id = ? AND listing_id = ?", Integer.class, tenant, id);
        org.junit.jupiter.api.Assertions.assertEquals(1, rows);
    }

    @Test
    void favoris_retirerEstIdempotent() throws Exception {
        UUID id = listing("PUBLISHED");
        mockMvc.perform(put("/favorites/" + id).with(loggedAs(tenant))).andExpect(status().isNoContent());

        mockMvc.perform(delete("/favorites/" + id).with(loggedAs(tenant))).andExpect(status().isNoContent());
        mockMvc.perform(delete("/favorites/" + id).with(loggedAs(tenant))).andExpect(status().isNoContent());
        mockMvc.perform(delete("/favorites/" + UUID.randomUUID()).with(loggedAs(tenant)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/favorites").with(loggedAs(tenant)))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void favoris_annonceNonPublieeOuInconnue_404() throws Exception {
        UUID draft = listing("DRAFT");

        mockMvc.perform(put("/favorites/" + draft).with(loggedAs(tenant))).andExpect(status().isNotFound());
        mockMvc.perform(put("/favorites/" + UUID.randomUUID()).with(loggedAs(tenant)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/favorites/pas-un-uuid").with(loggedAs(tenant)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void favoris_chaqueLocataireVoitLesSiens_plusRecentsDAbord() throws Exception {
        UUID other = TestUsers.create(jdbc);
        UUID first = listing("PUBLISHED");
        UUID second = listing("PUBLISHED");
        mockMvc.perform(put("/favorites/" + first).with(loggedAs(tenant))).andExpect(status().isNoContent());
        Thread.sleep(20);
        mockMvc.perform(put("/favorites/" + second).with(loggedAs(tenant))).andExpect(status().isNoContent());
        mockMvc.perform(put("/favorites/" + first).with(loggedAs(other))).andExpect(status().isNoContent());

        mockMvc.perform(get("/favorites").with(loggedAs(tenant)))
                .andExpect(jsonPath("$[*].id", contains(second.toString(), first.toString())))
                .andExpect(jsonPath("$[1].rank").value(2));
        mockMvc.perform(get("/favorites").with(loggedAs(other)))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void favoris_uneAnnonceDevenueNonPublieeDisparaitDeLaListe() throws Exception {
        UUID id = listing("PUBLISHED");
        mockMvc.perform(put("/favorites/" + id).with(loggedAs(tenant))).andExpect(status().isNoContent());
        jdbc.update("UPDATE listing SET status = 'SUSPENDED' WHERE id = ?", id);

        mockMvc.perform(get("/favorites").with(loggedAs(tenant)))
                .andExpect(jsonPath("$.length()").value(0));
        // le retrait reste possible
        mockMvc.perform(delete("/favorites/" + id).with(loggedAs(tenant))).andExpect(status().isNoContent());
    }
}
