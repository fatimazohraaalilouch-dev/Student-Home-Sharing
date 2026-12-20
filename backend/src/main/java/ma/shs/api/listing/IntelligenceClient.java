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

    /** Score de compatibilité (S3-B1) : une entrée par candidat, dans l'ordre envoyé. */
    public RankResponse rank(RankRequest request) {
        return http.post().uri("/internal/rank")
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .retrieve().body(RankResponse.class);
    }

    /** Indice de risque (S3-A3) : le service ne lit pas la base, il reçoit les données à comparer. */
    public TrustResponse trust(TrustRequest request) {
        return http.post().uri("/internal/trust")
                .contentType(MediaType.APPLICATION_JSON).body(request)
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

    /**
     * Annonce analysée, annonces d'AUTRES propriétaires à comparer (texte et empreintes de photos
     * seulement, aucune identité) et loyers des annonces voisines de même type.
     */
    public record TrustRequest(
            @JsonProperty("listing_id") String listingId,
            String description,
            @JsonProperty("price_monthly") BigDecimal priceMonthly,
            @JsonProperty("photo_count") int photoCount,
            @JsonProperty("photo_hashes") List<String> photoHashes,
            List<TrustOther> others,
            @JsonProperty("zone_prices") List<BigDecimal> zonePrices) {
    }

    public record TrustOther(String id, String description, @JsonProperty("photo_hashes") List<String> photoHashes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TrustResponse(int riskScore, String level, List<TrustReason> reasons) {
    }

    /** Une raison lisible : passed = contrôle réussi, sinon point d'attention. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TrustReason(String code, boolean passed, String text) {
    }

    /** Candidats, importances du profil (0 à 100) et critères de la recherche, pour /internal/rank. */
    public record RankRequest(List<RankCandidate> candidates, RankImportances importances, RankCriteria criteria) {
    }

    public record RankCandidate(
            String id,
            @JsonProperty("price_monthly") BigDecimal priceMonthly,
            @JsonProperty("distance_km") BigDecimal distanceKm,
            List<String> amenities,
            @JsonProperty("rating_avg") BigDecimal ratingAvg,
            @JsonProperty("review_count") int reviewCount) {
    }

    public record RankImportances(int budget, int distance, int amenities, int rating) {
    }

    public record RankCriteria(
            @JsonProperty("budget_max") BigDecimal budgetMax,
            @JsonProperty("max_distance_km") BigDecimal maxDistanceKm,
            List<String> amenities) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RankResponse(List<RankItem> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RankItem(String listingId, int compatibilityPercent, List<String> strengths, List<String> cautions) {
    }
}
