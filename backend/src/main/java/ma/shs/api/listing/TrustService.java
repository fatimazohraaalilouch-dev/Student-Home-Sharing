package ma.shs.api.listing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import ma.shs.api.listing.IntelligenceClient.TrustOther;
import ma.shs.api.listing.IntelligenceClient.TrustReason;
import ma.shs.api.listing.IntelligenceClient.TrustRequest;
import ma.shs.api.listing.IntelligenceClient.TrustResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

/**
 * Indice de risque d'une annonce (S3-A3). Réunit les données à comparer, demande le calcul au service
 * intelligence (POST /internal/trust), et lit le dernier résultat de {@code trust_score}.
 *
 * <p>Le service intelligence ne voit jamais d'identité : ni propriétaire, ni adresse, ni nom. Les
 * annonces comparées sont celles d'AUTRES propriétaires (un propriétaire qui publie deux logements
 * semblables dans le même immeuble n'est pas un signal). Le contenu des descriptions n'est jamais
 * journalisé.
 */
@Service
public class TrustService {

    private static final Logger LOG = LoggerFactory.getLogger(TrustService.class);

    static final int MAX_OTHERS = 300;
    static final int MAX_ZONE_PRICES = 200;
    static final double ZONE_RADIUS_METERS = 5_000;
    static final int MAX_DESCRIPTION = 5_000;
    static final int MAX_OTHER_DESCRIPTION = 2_000;
    private static final Set<String> LEVELS = Set.of("LOW", "MEDIUM", "HIGH");

    private final NamedParameterJdbcTemplate jdbc;
    private final IntelligenceClient intelligence;
    private final ObjectMapper json;

    public TrustService(NamedParameterJdbcTemplate jdbc, IntelligenceClient intelligence, ObjectMapper json) {
        this.jdbc = jdbc;
        this.intelligence = intelligence;
        this.json = json;
    }

    /**
     * Calcule l'indice d'une annonce (sans l'enregistrer). Toute erreur réseau ou HTTP lève une
     * RestClientException : l'appelant décide (le justificatif reste PENDING, la route répond 503).
     */
    public TrustResponse compute(UUID listingId) {
        return intelligence.trust(buildRequest(listingId));
    }

    /** GET /listings/{id}/trust : annonces PUBLISHED seulement (404 sinon), comme le détail et /match. */
    public TrustDto forPublishedListing(UUID listingId) {
        Integer published = jdbc.queryForObject(
                "SELECT count(*) FROM listing l WHERE l.id = :id AND l.status = 'PUBLISHED'",
                Map.of("id", listingId), Integer.class);
        if (published == null || published == 0) {
            throw ApiException.notFound("Annonce introuvable");
        }
        TrustDto stored = latest(listingId);
        if (stored != null) {
            return stored;
        }
        // Aucun indice enregistré (annonce antérieure à S3-A3) : on le calcule une fois et on le garde.
        TrustResponse computed;
        try {
            computed = compute(listingId);
        } catch (RestClientException e) {
            LOG.warn("Indice de risque indisponible ({})", e.getClass().getSimpleName());
            throw unavailable();
        }
        if (computed == null || computed.level() == null || !LEVELS.contains(computed.level())) {
            throw unavailable();
        }
        jdbc.update("INSERT INTO trust_score (listing_id, risk_score, level, reasons) "
                        + "VALUES (:l, :score, :level, CAST(:reasons AS jsonb))",
                new MapSqlParameterSource().addValue("l", listingId)
                        .addValue("score", clamp(computed.riskScore())).addValue("level", computed.level())
                        .addValue("reasons", reasonsJson(computed.reasons())));
        TrustDto saved = latest(listingId);
        if (saved == null) {
            throw unavailable();
        }
        return saved;
    }

    /** Contenu de la colonne trust_score.reasons : la liste des raisons (code, passed, text). */
    public String reasonsJson(List<TrustReason> reasons) {
        try {
            return json.writeValueAsString(reasons == null ? List.of() : reasons);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    static int clamp(int score) {
        return Math.max(0, Math.min(100, score));
    }

    // ---------- lecture de trust_score ----------

    private TrustDto latest(UUID listingId) {
        List<TrustDto> rows = jdbc.query(
                "SELECT risk_score, level, reasons::text AS reasons, computed_at FROM trust_score "
                        + "WHERE listing_id = :id ORDER BY computed_at DESC LIMIT 1",
                Map.of("id", listingId),
                (rs, i) -> {
                    List<String> passed = new ArrayList<>();
                    List<String> attention = new ArrayList<>();
                    for (TrustReason r : parseReasons(rs.getString("reasons"))) {
                        if (r.text() == null || r.text().isBlank()) {
                            continue;
                        }
                        (r.passed() ? passed : attention).add(r.text());
                    }
                    return new TrustDto(rs.getInt("risk_score"), rs.getString("level"), passed, attention,
                            rs.getObject("computed_at", OffsetDateTime.class).toInstant());
                });
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Lecture tolérante : une ligne ancienne (liste vide, ancien format) donne simplement aucune raison. */
    private List<TrustReason> parseReasons(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(text, new TypeReference<List<TrustReason>>() {
            });
        } catch (JsonProcessingException | RuntimeException e) {
            return List.of();
        }
    }

    // ---------- données envoyées au service ----------

    TrustRequest buildRequest(UUID listingId) {
        List<Target> targets = jdbc.query(
                "SELECT description, price_monthly FROM listing WHERE id = :id",
                Map.of("id", listingId),
                (rs, i) -> new Target(cut(rs.getString("description"), MAX_DESCRIPTION),
                        rs.getBigDecimal("price_monthly")));
        if (targets.isEmpty()) {
            throw ApiException.notFound("Annonce introuvable");
        }
        Target target = targets.get(0);

        List<String> hashes = new ArrayList<>();
        int[] photoCount = {0};
        jdbc.query("SELECT phash::text AS phash FROM listing_photo WHERE listing_id = :id ORDER BY position, id",
                Map.of("id", listingId),
                rs -> {
                    photoCount[0]++;
                    String h = rs.getString("phash");
                    if (h != null) {
                        hashes.add(h.trim());
                    }
                });

        // Annonces d'autres propriétaires, hors brouillons (incomplets). Les annonces déjà suspendues ou
        // en attente restent comparées : ce sont justement celles où une copie se repère.
        List<TrustOther> others = jdbc.query(
                "SELECT l2.id, l2.description, "
                        + "COALESCE((SELECT array_agg(p.phash::text) FROM listing_photo p "
                        + "WHERE p.listing_id = l2.id AND p.phash IS NOT NULL), ARRAY[]::text[]) AS hashes "
                        + "FROM listing l JOIN listing l2 ON l2.id <> l.id AND l2.owner_id <> l.owner_id "
                        + "AND l2.status IN ('UNDER_REVIEW','PUBLISHED','ON_HOLD','SUSPENDED') "
                        + "WHERE l.id = :id ORDER BY l2.updated_at DESC, l2.id LIMIT :max",
                new MapSqlParameterSource().addValue("id", listingId).addValue("max", MAX_OTHERS),
                (rs, i) -> new TrustOther(rs.getObject("id", UUID.class).toString(),
                        cut(rs.getString("description"), MAX_OTHER_DESCRIPTION), textArray(rs.getArray("hashes"))));

        // Loyers des annonces PUBLISHED voisines (5 km) et de même type ; sans position : aucune comparaison.
        List<BigDecimal> zonePrices = jdbc.queryForList(
                "SELECT l2.price_monthly FROM listing l JOIN listing l2 ON l2.id <> l.id "
                        + "AND l2.status = 'PUBLISHED' AND l2.type = l.type AND l2.price_monthly IS NOT NULL "
                        + "AND ST_DWithin(l.location, l2.location, :radius) "
                        + "WHERE l.id = :id AND l.location IS NOT NULL "
                        + "ORDER BY l2.published_at DESC NULLS LAST, l2.id LIMIT :max",
                new MapSqlParameterSource().addValue("id", listingId).addValue("radius", ZONE_RADIUS_METERS)
                        .addValue("max", MAX_ZONE_PRICES),
                BigDecimal.class);

        return new TrustRequest(listingId.toString(), target.description(), target.price(), photoCount[0],
                hashes, others, zonePrices);
    }

    private static List<String> textArray(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        return List.of((String[]) array.getArray());
    }

    private static String cut(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SERVER_ERROR",
                "Indice de risque indisponible pour le moment");
    }

    private record Target(String description, BigDecimal price) {
    }
}
