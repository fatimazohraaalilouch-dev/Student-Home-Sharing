package ma.shs.api.listing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Appels vers le service intelligence (FastAPI, routes /internal/*, non publiques). Les requêtes
 * suivent les noms du service Python (snake_case) ; les réponses sont en camelCase.
 * Toute erreur réseau ou HTTP lève une RestClientException : l'appelant décide (jamais de publication
 * sans résultat).
 */
@Component
public class IntelligenceClient {

    private final RestClient http;

    @Autowired
    public IntelligenceClient(RestClient.Builder builder, @Value("${shs.intelligence-url}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(30_000); // l'OCR peut durer plusieurs secondes
        this.http = builder.baseUrl(baseUrl).requestFactory(factory).build();
    }

    /** Pour les tests : client déjà construit (MockRestServiceServer). */
    IntelligenceClient(RestClient http) {
        this.http = http;
    }

    public ProofVerifyResponse verifyProof(ProofVerifyRequest request) {
        return http.post().uri("/internal/proof/verify")
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .retrieve().body(ProofVerifyResponse.class);
    }

    public TrustResponse trust(UUID listingId) {
        return http.post().uri("/internal/trust")
                .contentType(MediaType.APPLICATION_JSON).body(new TrustRequest(listingId.toString()))
                .retrieve().body(TrustResponse.class);
    }

    public record ProofVerifyRequest(
            @JsonProperty("document_type") String documentType,
            @JsonProperty("file_hash") String fileHash,
            @JsonProperty("image_base64") String imageBase64,
            @JsonProperty("owner_name") String ownerName,
            @JsonProperty("listing_address") String listingAddress) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProofVerifyResponse(String status, String extractedName, String extractedAddress,
                                      BigDecimal consistencyScore, String reason) {
    }

    public record TrustRequest(@JsonProperty("listing_id") String listingId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TrustResponse(int riskScore, String level, List<Object> reasons) {
    }
}
