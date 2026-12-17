package ma.shs.api.listing;

import static ma.shs.api.user.TestUsers.loggedAs;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import ma.shs.api.IntegrationTestBase;
import ma.shs.api.common.ApiException;
import ma.shs.api.listing.IntelligenceClient.ProofVerifyRequest;
import ma.shs.api.listing.IntelligenceClient.ProofVerifyResponse;
import ma.shs.api.listing.IntelligenceClient.TrustResponse;
import ma.shs.api.user.TestUsers;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.ResourceAccessException;

/**
 * Tests de S3-A2 : dépôt chiffré du justificatif, vérification asynchrone (service intelligence
 * simulé par Mockito), règle de statut de l'annonce, PROOF_REQUIRED. Aucune donnée réelle : tout est fictif.
 */
class ProofIT extends IntegrationTestBase {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    OwnerListingService listings;
    @Autowired
    ProofVerifier verifier;
    @Autowired
    ProofStorage storage;
    @Autowired
    ProofCrypto crypto;
    @MockBean
    IntelligenceClient intelligence;

    // ---------- parcours nominal ----------

    @Test
    void depot_renvoie202Pending_puisVerified_annoncePublished_fichierChiffre_conservation12Mois() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "UNDER_REVIEW");
        intelligenceReturns("VERIFIED", "LOW");
        byte[] file = png();

        String body = mockMvc.perform(deposit(owner, listing, "TITLE_DEED", file))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.submittedAt").exists())
                .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("fileRef") || body.contains("file_ref") || body.contains("fileHash"),
                "file_ref et file_hash ne sortent jamais de l'API");

        awaitProof(listing, "VERIFIED");
        assertEquals("PUBLISHED", statusOf(listing));
        mockMvc.perform(get("/me/listings/" + listing + "/proof").with(loggedAs(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"))
                .andExpect(jsonPath("$.verifiedAt").exists());

        // le fichier sur le volume est illisible sans la clé, mais se déchiffre en mémoire
        String ref = jdbc.queryForObject("SELECT file_ref FROM owner_proof WHERE listing_id = ?", String.class, listing);
        byte[] stored = storage.read(ref);
        assertFalse(Arrays.equals(file, stored));
        assertEquals(file.length + 12 + 16, stored.length);
        assertArrayEquals(file, crypto.decrypt(stored));
        // le hash est celui du fichier EN CLAIR
        assertEquals(ProofFile.sha256Hex(file),
                jdbc.queryForObject("SELECT file_hash FROM owner_proof WHERE listing_id = ?", String.class, listing));
        // retention_until = dépôt + 12 mois (décision 45)
        assertEquals(Boolean.TRUE, jdbc.queryForObject(
                "SELECT retention_until BETWEEN now() + interval '11 months 28 days' "
                        + "AND now() + interval '12 months 1 day' FROM owner_proof WHERE listing_id = ?",
                Boolean.class, listing));
        // l'indice de risque est enregistré
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM trust_score WHERE listing_id = ?",
                Integer.class, listing));
    }

    @Test
    void verification_envoieAuServiceLeFichierEnClair_leNomEtLAdresse() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "UNDER_REVIEW");
        intelligenceReturns("VERIFIED", "LOW");
        byte[] file = png();

        mockMvc.perform(deposit(owner, listing, "PURCHASE_CONTRACT", file)).andExpect(status().isAccepted());

        ArgumentCaptor<ProofVerifyRequest> sent = ArgumentCaptor.forClass(ProofVerifyRequest.class);
        verify(intelligence, timeout(10_000)).verifyProof(sent.capture());
        ProofVerifyRequest r = sent.getValue();
        assertEquals("PURCHASE_CONTRACT", r.documentType());
        assertEquals(ProofFile.sha256Hex(file), r.fileHash());
        assertArrayEquals(file, Base64.getDecoder().decode(r.imageBase64()));
        assertEquals(jdbc.queryForObject("SELECT full_name FROM app_user WHERE id = ?", String.class, owner),
                r.ownerName());
        assertTrue(r.listingAddress().contains("Rue Test 12") && r.listingAddress().contains("Al Hoceima"));
        awaitProof(listing, "VERIFIED");
    }

    // ---------- règle de statut de l'annonce ----------

    @Test
    void resultat_regleDeStatutDeLAnnonce() throws Exception {
        check("VERIFIED", "LOW", "VERIFIED", "PUBLISHED");
        check("VERIFIED", "MEDIUM", "VERIFIED", "PUBLISHED");
        check("VERIFIED", "HIGH", "VERIFIED", "ON_HOLD");
        check("INCONSISTENT", "LOW", "INCONSISTENT", "ON_HOLD");
        check("TO_COMPLETE", "LOW", "TO_COMPLETE", "ON_HOLD");
    }

    private void check(String proof, String risk, String expectedProof, String expectedListing) throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "UNDER_REVIEW");
        intelligenceReturns(proof, risk);
        mockMvc.perform(deposit(owner, listing, "TITLE_DEED", png())).andExpect(status().isAccepted());
        awaitProof(listing, expectedProof);
        assertEquals(expectedListing, statusOf(listing), proof + " + risque " + risk);
        mockMvc.perform(get("/me/listings/" + listing + "/proof").with(loggedAs(owner)))
                .andExpect(jsonPath("$.status").value(expectedProof));
    }

    @Test
    void nouveauDepotSurAnnoncePubliee_incoherent_suspend_maisAComplete_laisseEnLigne() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID incoherent = listing(owner, "PUBLISHED");
        intelligenceReturns("INCONSISTENT", "LOW");
        mockMvc.perform(deposit(owner, incoherent, "TITLE_DEED", png())).andExpect(status().isAccepted());
        awaitProof(incoherent, "INCONSISTENT");
        assertEquals("SUSPENDED", statusOf(incoherent));

        UUID aCompleter = listing(owner, "PUBLISHED");
        intelligenceReturns("TO_COMPLETE", "LOW");
        mockMvc.perform(deposit(owner, aCompleter, "TITLE_DEED", png())).andExpect(status().isAccepted());
        awaitProof(aCompleter, "TO_COMPLETE");
        assertEquals("PUBLISHED", statusOf(aCompleter));
    }

    // ---------- service intelligence indisponible ----------

    @Test
    void serviceIndisponible_leJustificatifResteEnAttente_jamaisPublie_puisReprise() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "UNDER_REVIEW");
        doThrow(new ResourceAccessException("service arrêté")).when(intelligence).verifyProof(any());

        mockMvc.perform(deposit(owner, listing, "TITLE_DEED", png())).andExpect(status().isAccepted());

        verify(intelligence, timeout(10_000).atLeast(3)).verifyProof(any()); // 3 essais
        assertEquals("PENDING", proofStatusOf(listing));
        assertEquals("UNDER_REVIEW", statusOf(listing));
        mockMvc.perform(get("/me/listings/" + listing + "/proof").with(loggedAs(owner)))
                .andExpect(jsonPath("$.status").value("PENDING"));

        // le service revient : la reprise planifiée appelle verify() et termine le travail
        intelligenceReturns("VERIFIED", "LOW");
        UUID proofId = jdbc.queryForObject("SELECT id FROM owner_proof WHERE listing_id = ?", UUID.class, listing);
        assertTrue(verifier.verify(proofId));
        assertEquals("VERIFIED", proofStatusOf(listing));
        assertEquals("PUBLISHED", statusOf(listing));
    }

    // ---------- nouveau dépôt ----------

    @Test
    void nouveauDepot_remplaceLePrecedent_supprimeSonFichier_etRepasseLAnnonceEnControle() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "ON_HOLD");
        UUID oldId = UUID.randomUUID();
        String oldRef = storage.store(oldId, crypto.encrypt(png()));
        insertProof(oldId, listing, owner, "INCONSISTENT", oldRef);

        // le service intelligence attend : on observe l'état juste après le dépôt
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(inv -> {
            release.await(10, TimeUnit.SECONDS);
            return new ProofVerifyResponse("VERIFIED", "Nom", "Adresse", new BigDecimal("0.95"), "ok");
        }).when(intelligence).verifyProof(any());
        doReturn(new TrustResponse(15, "LOW", List.of())).when(intelligence).trust(any());

        mockMvc.perform(deposit(owner, listing, "TITLE_DEED", png())).andExpect(status().isAccepted());

        assertEquals("UNDER_REVIEW", statusOf(listing));
        assertEquals("PENDING", proofStatusOf(listing));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM owner_proof WHERE listing_id = ?",
                Integer.class, listing));
        assertFalse(storage.exists(oldRef), "l'ancien fichier chiffré est supprimé");

        release.countDown();
        awaitProof(listing, "VERIFIED");
        assertEquals("PUBLISHED", statusOf(listing));
    }

    // ---------- accès, état, validation ----------

    @Test
    void depot_accesEtEtat_403_404_409() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        byte[] file = png();

        mockMvc.perform(deposit(TestUsers.create(jdbc), listing(owner, "UNDER_REVIEW"), "TITLE_DEED", file))
                .andExpect(status().isForbidden());
        mockMvc.perform(deposit(owner, UUID.randomUUID(), "TITLE_DEED", file))
                .andExpect(status().isNotFound());
        UUID draft = listing(owner, "DRAFT");
        mockMvc.perform(deposit(owner, draft, "TITLE_DEED", file))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM owner_proof WHERE listing_id = ?",
                Integer.class, draft));
        verifyNoInteractions(intelligence);
    }

    @Test
    void depot_donneesInvalides_400() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "UNDER_REVIEW");
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0};
        byte[] tooBig = new byte[(int) ProofFile.MAX_BYTES + 1];
        System.arraycopy(png(), 0, tooBig, 0, 8);

        mockMvc.perform(deposit(owner, listing, "PASSEPORT", png()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.documentType").exists());
        mockMvc.perform(multipart("/me/listings/" + listing + "/proof")
                        .file(new MockMultipartFile("file", "a.png", "image/png", png())).with(loggedAs(owner)))
                .andExpect(status().isBadRequest()); // documentType absent
        mockMvc.perform(deposit(owner, listing, "TITLE_DEED", exe)).andExpect(status().isBadRequest());
        mockMvc.perform(deposit(owner, listing, "TITLE_DEED", new byte[0])).andExpect(status().isBadRequest());
        mockMvc.perform(deposit(owner, listing, "TITLE_DEED", tooBig))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM owner_proof WHERE listing_id = ?",
                Integer.class, listing));
        verifyNoInteractions(intelligence);
    }

    @Test
    void statut_404SansDepot_403AutreProprietaire_404AnnonceInconnue() throws Exception {
        UUID owner = TestUsers.create(jdbc);
        UUID listing = listing(owner, "UNDER_REVIEW");

        mockMvc.perform(get("/me/listings/" + listing + "/proof").with(loggedAs(owner)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/me/listings/" + listing + "/proof").with(loggedAs(TestUsers.create(jdbc))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/me/listings/" + UUID.randomUUID() + "/proof").with(loggedAs(owner)))
                .andExpect(status().isNotFound());
    }

    // ---------- PROOF_REQUIRED ----------

    @Test
    void publicationSansJustificatifVerifie_estRefusee_422ProofRequired() {
        UUID owner = TestUsers.create(jdbc);

        UUID sans = listing(owner, "UNDER_REVIEW");
        assertProofRequired(sans);

        for (String state : new String[] {"PENDING", "TO_COMPLETE", "INCONSISTENT"}) {
            UUID l = listing(owner, "UNDER_REVIEW");
            insertProof(UUID.randomUUID(), l, owner, state, "x.bin");
            assertProofRequired(l);
        }

        UUID ok = listing(owner, "UNDER_REVIEW");
        insertProof(UUID.randomUUID(), ok, owner, "VERIFIED", "x.bin");
        listings.changeStatus(ok, ListingStatus.PUBLISHED);
        assertEquals("PUBLISHED", statusOf(ok));
    }

    private void assertProofRequired(UUID listing) {
        ApiException e = assertThrows(ApiException.class,
                () -> listings.changeStatus(listing, ListingStatus.PUBLISHED));
        assertEquals("PROOF_REQUIRED", e.code());
        assertEquals(422, e.status().value());
        assertEquals("UNDER_REVIEW", statusOf(listing));
    }

    // ---------- outils ----------

    private MockHttpServletRequestBuilder deposit(UUID owner, UUID listing, String type, byte[] bytes) {
        return multipart("/me/listings/" + listing + "/proof")
                .file(new MockMultipartFile("file", "titre.png", "image/png", bytes))
                .param("documentType", type)
                .with(loggedAs(owner));
    }

    private void intelligenceReturns(String proofStatus, String riskLevel) {
        doReturn(new ProofVerifyResponse(proofStatus, "Nom Extrait", "12 Rue Test", new BigDecimal("0.95"), "raison"))
                .when(intelligence).verifyProof(any());
        doReturn(new TrustResponse(20, riskLevel, List.of())).when(intelligence).trust(any());
    }

    private void awaitProof(UUID listing, String expected) {
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> assertEquals(expected, proofStatusOf(listing)));
    }

    private String proofStatusOf(UUID listing) {
        return jdbc.queryForObject(
                "SELECT status FROM owner_proof WHERE listing_id = ? ORDER BY submitted_at DESC LIMIT 1",
                String.class, listing);
    }

    private String statusOf(UUID listing) {
        return jdbc.queryForObject("SELECT status FROM listing WHERE id = ?", String.class, listing);
    }

    private void insertProof(UUID id, UUID listing, UUID owner, String status, String fileRef) {
        jdbc.update("INSERT INTO owner_proof (id, listing_id, owner_id, document_type, file_ref, file_hash, status) "
                + "VALUES (?, ?, ?, 'TITLE_DEED', ?, 'hash', ?)", id, listing, owner, fileRef, status);
    }

    private UUID listing(UUID owner, String status) {
        return jdbc.queryForObject(
                "INSERT INTO listing (owner_id, title, type, price_monthly, address_text, city, status) "
                        + "VALUES (?, 'Studio test', 'STUDIO', 2000, 'Rue Test 12', 'Al Hoceima', ?) RETURNING id",
                UUID.class, owner, status);
    }

    /** Vraie petite image PNG, fabriquée ici : aucun document réel dans le dépôt. */
    private static byte[] png() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
}
