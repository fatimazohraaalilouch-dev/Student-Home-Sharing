package ma.shs.api.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.List;
import ma.shs.api.listing.IntelligenceClient.ProofVerifyRequest;
import ma.shs.api.listing.IntelligenceClient.ProofVerifyResponse;
import ma.shs.api.listing.IntelligenceClient.RankCandidate;
import ma.shs.api.listing.IntelligenceClient.RankCriteria;
import ma.shs.api.listing.IntelligenceClient.RankImportances;
import ma.shs.api.listing.IntelligenceClient.RankRequest;
import ma.shs.api.listing.IntelligenceClient.RankResponse;
import ma.shs.api.listing.IntelligenceClient.TrustResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Contrat HTTP avec le service intelligence (intelligence/main.py), sans réseau : MockRestServiceServer. */
class IntelligenceClientTest {

    private MockRestServiceServer server;
    private IntelligenceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://intelligence:8000");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new IntelligenceClient(builder.build());
    }

    @Test
    void verifyProof_envoieLesChampsAttendusParLeServicePython_etLitLaReponse() {
        server.expect(requestTo("http://intelligence:8000/internal/proof/verify"))
                .andExpect(method(POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.document_type").value("TITLE_DEED"))
                .andExpect(jsonPath("$.file_hash").value("abc123"))
                .andExpect(jsonPath("$.image_base64").value("QUJD"))
                .andExpect(jsonPath("$.owner_name").value("Youssef El Fassi"))
                .andExpect(jsonPath("$.listing_address").value("12 Rue des Orangers, Rabat"))
                .andRespond(withSuccess("{\"status\":\"VERIFIED\",\"extractedName\":\"Youssef El Fassi\","
                        + "\"extractedAddress\":\"12 Rue des Orangers\",\"consistencyScore\":0.97,"
                        + "\"reason\":\"Document cohérent\",\"champInconnu\":true}", MediaType.APPLICATION_JSON));

        ProofVerifyResponse r = client.verifyProof(new ProofVerifyRequest("TITLE_DEED", "abc123", "QUJD",
                "Youssef El Fassi", "12 Rue des Orangers, Rabat"));

        assertEquals("VERIFIED", r.status());
        assertEquals("Youssef El Fassi", r.extractedName());
        assertEquals(0, new BigDecimal("0.97").compareTo(r.consistencyScore()));
        server.verify();
    }

    @Test
    void trust_envoieListingId_etLitLeNiveauDeRisque_enIgnorantSimulated() {
        UUID listing = UUID.randomUUID();
        server.expect(requestTo("http://intelligence:8000/internal/trust"))
                .andExpect(method(POST))
                .andExpect(jsonPath("$.listing_id").value(listing.toString()))
                .andRespond(withSuccess("{\"riskScore\":20,\"level\":\"LOW\",\"reasons\":[],\"simulated\":true}",
                        MediaType.APPLICATION_JSON));

        TrustResponse t = client.trust(listing);

        assertEquals(20, t.riskScore());
        assertEquals("LOW", t.level());
        server.verify();
    }

    @Test
    void erreurServeur_leveUneRestClientException() {
        server.expect(requestTo("http://intelligence:8000/internal/proof/verify")).andRespond(withServerError());
        assertThrows(RestClientException.class, () -> client.verifyProof(
                new ProofVerifyRequest("TITLE_DEED", "h", "QUJD", "Nom", "Adresse")));
    }

    @Test
    void rank_envoieLesNomsSnakeCaseDuServicePython_etLitLesScores() {
        server.expect(requestTo("http://intelligence:8000/internal/rank"))
                .andExpect(method(POST))
                .andExpect(jsonPath("$.candidates[0].id").value("a1"))
                .andExpect(jsonPath("$.candidates[0].price_monthly").value(1800))
                .andExpect(jsonPath("$.candidates[0].distance_km").value(1.2))
                .andExpect(jsonPath("$.candidates[0].amenities[0]").value("WIFI"))
                .andExpect(jsonPath("$.candidates[0].rating_avg").value(4.5))
                .andExpect(jsonPath("$.candidates[0].review_count").value(3))
                .andExpect(jsonPath("$.importances.budget").value(90))
                .andExpect(jsonPath("$.importances.rating").value(40))
                .andExpect(jsonPath("$.criteria.budget_max").value(2000))
                .andExpect(jsonPath("$.criteria.max_distance_km").value(3))
                .andExpect(jsonPath("$.criteria.amenities[0]").value("WIFI"))
                .andRespond(withSuccess("{\"items\":[{\"listingId\":\"a1\",\"compatibilityPercent\":72,"
                        + "\"strengths\":[\"Dans votre budget\"],\"cautions\":[],\"champInconnu\":1}]}",
                        MediaType.APPLICATION_JSON));

        RankResponse r = client.rank(new RankRequest(
                List.of(new RankCandidate("a1", new BigDecimal("1800"), new BigDecimal("1.2"),
                        List.of("WIFI"), new BigDecimal("4.5"), 3)),
                new RankImportances(90, 75, 70, 40),
                new RankCriteria(new BigDecimal("2000"), new BigDecimal("3"), List.of("WIFI"))));

        assertEquals(1, r.items().size());
        assertEquals("a1", r.items().get(0).listingId());
        assertEquals(72, r.items().get(0).compatibilityPercent());
        assertEquals(List.of("Dans votre budget"), r.items().get(0).strengths());
        server.verify();
    }

    @Test
    void rank_erreurServeur_leveUneRestClientException() {
        server.expect(requestTo("http://intelligence:8000/internal/rank")).andRespond(withServerError());

        assertThrows(RestClientException.class, () -> client.rank(new RankRequest(
                List.of(), new RankImportances(90, 75, 70, 40), new RankCriteria(null, null, List.of()))));
    }
}
