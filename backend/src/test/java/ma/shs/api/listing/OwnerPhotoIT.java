package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** Tests de S2-A2 : photos (envoi, contrôle, ordre, couverture unique, suppression) et soumission. */
class OwnerPhotoIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;

    // ---------- envoi et service du fichier ----------

    @Test
    void add_premierePhoto_estLaCouverture_puisLaSuivanteNon_etLeFichierEstServi() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        byte[] bytes = PhotoImageTest.encode(PhotoImageTest.gradient(false), "jpg");

        String body = mockMvc.perform(upload(owner, listing, "a.jpg", "image/jpeg", bytes))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.position").value(0))
                .andExpect(jsonPath("$.isCover").value(true))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(body, "$.url");
        String id = JsonPath.read(body, "$.id");

        mockMvc.perform(upload(owner, listing, "b.jpg", "image/jpeg", bytes))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.isCover").value(false));

        assertEquals(16, jdbc.queryForObject("SELECT length(phash) FROM listing_photo WHERE id = ?::uuid",
                Integer.class, id));

        // le fichier est servi sans authentification, avec le bon type
        byte[] served = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(bytes, served);
    }

    @Test
    void add_executableRenommeEnJpg_estRefuse400() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0};

        mockMvc.perform(upload(owner, listing, "virus.jpg", "image/jpeg", exe))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assertEquals(0, count(listing));
    }

    @Test
    void add_vraieImageAvecNomExe_estStockeeSousUnNomServeur() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        byte[] png = PhotoImageTest.encode(PhotoImageTest.gradient(true), "png");

        mockMvc.perform(upload(owner, listing, "malware.exe", "application/x-msdownload", png))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.endsWith(".png")))
                .andExpect(jsonPath("$.url").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("malware"))));
    }

    @Test
    void add_tropVolumineux_estRefuse400() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        byte[] big = new byte[5 * 1024 * 1024 + 1];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;

        mockMvc.perform(upload(owner, listing, "gros.jpg", "image/jpeg", big))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void add_onzièmePhoto_estRefusee400() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        byte[] bytes = PhotoImageTest.encode(PhotoImageTest.gradient(false), "jpg");
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(upload(owner, listing, "p.jpg", "image/jpeg", bytes)).andExpect(status().isCreated());
        }
        mockMvc.perform(upload(owner, listing, "p.jpg", "image/jpeg", bytes))
                .andExpect(status().isBadRequest());
        assertEquals(10, count(listing));
    }

    @Test
    void add_accesEtEtat_403_404_409() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        byte[] bytes = PhotoImageTest.encode(PhotoImageTest.gradient(false), "jpg");

        mockMvc.perform(upload(TestUsers.create(jdbc), listing(owner, "DRAFT"), "a.jpg", "image/jpeg", bytes))
                .andExpect(status().isForbidden());
        mockMvc.perform(upload(owner, UUID.randomUUID(), "a.jpg", "image/jpeg", bytes))
                .andExpect(status().isNotFound());
        mockMvc.perform(upload(owner, listing(owner, "UNDER_REVIEW"), "a.jpg", "image/jpeg", bytes))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    // ---------- ordre et couverture unique ----------

    @Test
    void reorder_changeLOrdre_etLaPremiereDevientLaCouvertureUnique() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        String a = addPhoto(owner, listing);
        String b = addPhoto(owner, listing);
        String c = addPhoto(owner, listing);

        mockMvc.perform(put("/me/listings/" + listing + "/photos/order").with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoIds\":[\"" + c + "\",\"" + a + "\",\"" + b + "\"]}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/me/listings/" + listing).with(loggedAs(owner)))
                .andExpect(jsonPath("$.photos[0].id").value(c))
                .andExpect(jsonPath("$.photos[0].isCover").value(true))
                .andExpect(jsonPath("$.photos[1].id").value(a))
                .andExpect(jsonPath("$.photos[2].id").value(b));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM listing_photo WHERE listing_id = ? AND is_cover", Integer.class, listing));
    }

    @Test
    void reorder_listeIncomplete_oudoublon_renvoie400() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        String a = addPhoto(owner, listing);
        addPhoto(owner, listing);

        mockMvc.perform(put("/me/listings/" + listing + "/photos/order").with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"photoIds\":[\"" + a + "\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(put("/me/listings/" + listing + "/photos/order").with(loggedAs(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoIds\":[\"" + a + "\",\"" + a + "\"]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void baseDeDonnees_refuseDeuxCouverturesPourUneMemeAnnonce() {
        UUID listing = listing(TestUsers.create(jdbc), "DRAFT");
        insertPhoto(listing, 0, true);
        assertThrows(DataIntegrityViolationException.class, () -> insertPhoto(listing, 1, true));
    }

    // ---------- suppression ----------

    @Test
    void delete_laCouverture_laSuivanteLaRemplace_etLeFichierDisparait() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "DRAFT");
        String body = mockMvc.perform(upload(owner, listing, "a.jpg", "image/jpeg",
                        PhotoImageTest.encode(PhotoImageTest.gradient(false), "jpg")))
                .andReturn().getResponse().getContentAsString();
        String firstId = JsonPath.read(body, "$.id");
        String firstUrl = JsonPath.read(body, "$.url");
        String second = addPhoto(owner, listing);

        mockMvc.perform(delete("/me/listings/" + listing + "/photos").with(loggedAs(owner))
                        .param("photoId", firstId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/me/listings/" + listing).with(loggedAs(owner)))
                .andExpect(jsonPath("$.photos.length()").value(1))
                .andExpect(jsonPath("$.photos[0].id").value(second))
                .andExpect(jsonPath("$.photos[0].isCover").value(true))
                .andExpect(jsonPath("$.photos[0].position").value(0));
        mockMvc.perform(get(firstUrl)).andExpect(status().isNotFound());
    }

    @Test
    void delete_photoInconnue_404_etDerniereDUneAnnoncePubliee_409() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "PUBLISHED");
        String only = addPhoto(owner, listing);

        mockMvc.perform(delete("/me/listings/" + listing + "/photos").with(loggedAs(owner))
                        .param("photoId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/me/listings/" + listing + "/photos").with(loggedAs(owner))
                        .param("photoId", only))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void media_cheminInvalide_ouFichierInconnu_renvoie404() throws Exception {
        mockMvc.perform(get("/media/listings/" + UUID.randomUUID() + "/" + UUID.randomUUID() + ".jpg"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/media/listings/" + UUID.randomUUID() + "/passwd"))
                .andExpect(status().isNotFound());
    }

    // ---------- soumission ----------

    @Test
    void submit_annonceComplete_passeAUnderReview() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = completeListing(owner, "DRAFT");
        addPhoto(owner, listing);

        mockMvc.perform(post("/me/listings/" + listing + "/submit").with(loggedAs(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
        assertEquals("UNDER_REVIEW", statusOf(listing));
    }

    @Test
    void submit_annonceIncomplete_renvoie422_avecLesChampsManquants_etResteDraft() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title) VALUES (?, 'Seulement un titre') RETURNING id",
                UUID.class, owner);

        mockMvc.perform(post("/me/listings/" + listing + "/submit").with(loggedAs(owner)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.priceMonthly").exists())
                .andExpect(jsonPath("$.details.photos").exists())
                .andExpect(jsonPath("$.details.title").doesNotExist());
        assertEquals("DRAFT", statusOf(listing));
    }

    @Test
    void submit_sansPhoto_renvoie422() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = completeListing(owner, "DRAFT");

        mockMvc.perform(post("/me/listings/" + listing + "/submit").with(loggedAs(owner)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.photos").exists());
    }

    @Test
    void submit_etatsInterdits_renvoie409_etAutreProprietaire403() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        for (String s : new String[] {"UNDER_REVIEW", "PUBLISHED"}) {
            UUID listing = completeListing(owner, s);
            addPhoto(owner, listing, s);
            mockMvc.perform(post("/me/listings/" + listing + "/submit").with(loggedAs(owner)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        }
        mockMvc.perform(post("/me/listings/" + completeListing(owner, "DRAFT") + "/submit")
                        .with(loggedAs(TestUsers.create(jdbc))))
                .andExpect(status().isForbidden());
    }

    @Test
    void submit_depuisOnHoldOuSuspendue_repasseAUnderReview() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        for (String s : new String[] {"ON_HOLD", "SUSPENDED"}) {
            UUID listing = completeListing(owner, s);
            insertPhoto(listing, 0, true);
            mockMvc.perform(post("/me/listings/" + listing + "/submit").with(loggedAs(owner)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
        }
    }

    // ---------- outils ----------

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder upload(
            UUID owner, UUID listing, String filename, String contentType, byte[] bytes) {
        return multipart("/me/listings/" + listing + "/photos")
                .file(new MockMultipartFile("file", filename, contentType, bytes))
                .with(loggedAs(owner));
    }

    private String addPhoto(UUID owner, UUID listing) throws Exception {
        return addPhoto(owner, listing, "DRAFT");
    }

    /** Ajoute une photo par l'API ; pour une annonce non modifiable, passe par la base. */
    private String addPhoto(UUID owner, UUID listing, String status) throws Exception {
        if ("UNDER_REVIEW".equals(status)) {
            insertPhoto(listing, 0, true);
            return null;
        }
        String body = mockMvc.perform(upload(owner, listing, "p.jpg", "image/jpeg",
                        PhotoImageTest.encode(PhotoImageTest.gradient(false), "jpg")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private void insertPhoto(UUID listing, int position, boolean cover) {
        jdbc.update("INSERT INTO listing_photo (listing_id, url, position, is_cover) VALUES (?, 'x', ?, ?)",
                listing, position, cover);
    }

    private UUID listing(UUID owner, String status) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, city, status) "
                        + "VALUES (?, 'Studio test', 'STUDIO', 2000, 'Al Hoceima', ?) RETURNING id",
                UUID.class, owner, status);
    }

    private UUID completeListing(UUID owner, String status) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, description, type, price_monthly, available_from, "
                        + "address_text, city, location, status) VALUES (?, 'Studio', 'Beau studio', 'STUDIO', "
                        + "2000, current_date, 'Rue 1', 'Al Hoceima', "
                        + "ST_SetSRID(ST_MakePoint(-3.86, 35.17), 4326)::geography, ?) RETURNING id",
                UUID.class, owner, status);
    }

    private int count(UUID listing) {
        return jdbc.queryForObject("SELECT count(*) FROM listing_photo WHERE listing_id = ?", Integer.class, listing);
    }

    private String statusOf(UUID listing) {
        return jdbc.queryForObject("SELECT status FROM listing WHERE id = ?", String.class, listing);
    }
}