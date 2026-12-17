package ma.shs.api.listing;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import ma.shs.api.listing.IntelligenceClient.RankCandidate;
import ma.shs.api.listing.IntelligenceClient.RankCriteria;
import ma.shs.api.listing.IntelligenceClient.RankImportances;
import ma.shs.api.listing.IntelligenceClient.RankItem;
import ma.shs.api.listing.IntelligenceClient.RankRequest;
import ma.shs.api.listing.IntelligenceClient.RankResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Compatibilité d'annonces avec le profil du locataire (S3-B1) : réunit les données des annonces,
 * demande le score au service intelligence (POST /internal/rank), puis applique l'effet du risque
 * (facteur 0,9 pour MEDIUM). Le service ne voit jamais d'identité : seulement des chiffres et des codes.
 *
 * <p>Si le service intelligence est indisponible, {@link #match} renvoie une table vide : la recherche
 * reste utilisable (score provisoire, ordre par date) au lieu de tomber en panne.
 */
@Component
public class ListingMatcher {

    private static final Logger LOG = LoggerFactory.getLogger(ListingMatcher.class);

    /** Valeurs par défaut de la table tenant_profile, quand le locataire n'a pas encore de profil. */
    private static final RankImportances DEFAULT_IMPORTANCES = new RankImportances(90, 75, 70, 40);

    private final NamedParameterJdbcTemplate jdbc;
    private final ListingCards cards;
    private final IntelligenceClient intelligence;

    public ListingMatcher(NamedParameterJdbcTemplate jdbc, ListingCards cards, IntelligenceClient intelligence) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.intelligence = intelligence;
    }

    /**
     * Compatibilité (score déjà ajusté au risque) de chaque annonce de {@code listingIds}.
     * Les paramètres de recherche, quand ils sont fournis, remplacent ceux du profil.
     * Une annonce absente du résultat n'a pas pu être notée.
     */
    public Map<UUID, MatchDto> match(UUID userId, Collection<UUID> listingIds,
                                     BigDecimal budgetMax, BigDecimal maxDistanceKm, List<String> amenities) {
        Map<UUID, MatchDto> out = new HashMap<>();
        if (listingIds.isEmpty()) {
            return out;
        }
        Profile profile = profile(userId);
        double[] ref = cards.establishmentPoint(userId);

        List<Row> rows = candidates(listingIds, ref);
        if (rows.isEmpty()) {
            return out;
        }
        LinkedHashSet<String> wanted = new LinkedHashSet<>();
        if (amenities != null) {
            wanted.addAll(amenities);
        }
        wanted.addAll(profile.requiredAmenities());
        RankCriteria criteria = new RankCriteria(
                budgetMax != null ? budgetMax : profile.budgetMax(),
                maxDistanceKm != null ? maxDistanceKm : profile.maxDistanceKm(),
                List.copyOf(wanted));
        RankRequest request = new RankRequest(
                rows.stream().map(Row::candidate).toList(), profile.importances(), criteria);

        RankResponse response;
        try {
            response = intelligence.rank(request);
        } catch (RestClientException e) {
            // Aucune donnée personnelle dans le journal : seulement le type d'erreur
            LOG.warn("Classement indisponible ({}) : score provisoire", e.getClass().getSimpleName());
            return out;
        }
        if (response == null || response.items() == null) {
            return out;
        }
        Map<String, String> riskById = new HashMap<>();
        rows.forEach(r -> riskById.put(r.candidate().id(), r.riskLevel()));
        for (RankItem item : response.items()) {
            if (item.listingId() == null || !riskById.containsKey(item.listingId())) {
                continue;
            }
            int percent = MatchRules.adjust(
                    Math.max(0, Math.min(100, item.compatibilityPercent())), riskById.get(item.listingId()));
            out.put(UUID.fromString(item.listingId()), new MatchDto(percent,
                    item.strengths() == null ? List.of() : item.strengths(),
                    item.cautions() == null ? List.of() : item.cautions()));
        }
        return out;
    }

    /** GET /listings/{id}/match : 404 si l'annonce n'est pas PUBLISHED, 503 si le calcul est indisponible. */
    public MatchDto forListing(UUID userId, UUID listingId) {
        Integer published = jdbc.queryForObject(
                "SELECT count(*) FROM listing l WHERE l.id = :id AND l.status = 'PUBLISHED'",
                Map.of("id", listingId), Integer.class);
        if (published == null || published == 0) {
            throw ApiException.notFound("Annonce introuvable");
        }
        MatchDto match = match(userId, List.of(listingId), null, null, null).get(listingId);
        if (match == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SERVER_ERROR",
                    "Calcul de compatibilité indisponible pour le moment");
        }
        return match;
    }

    private Profile profile(UUID userId) {
        List<Profile> rows = jdbc.query(
                "SELECT budget_max, max_distance_km, required_amenities, importance_budget, "
                        + "importance_distance, importance_amenities, importance_rating "
                        + "FROM tenant_profile WHERE user_id = :id",
                Map.of("id", userId),
                (rs, i) -> new Profile(
                        rs.getBigDecimal("budget_max"),
                        rs.getBigDecimal("max_distance_km"),
                        textArray(rs.getArray("required_amenities")),
                        new RankImportances(
                                rs.getInt("importance_budget"), rs.getInt("importance_distance"),
                                rs.getInt("importance_amenities"), rs.getInt("importance_rating"))));
        return rows.isEmpty() ? new Profile(null, null, List.of(), DEFAULT_IMPORTANCES) : rows.get(0);
    }

    private List<Row> candidates(Collection<UUID> listingIds, double[] ref) {
        MapSqlParameterSource p = new MapSqlParameterSource("ids", listingIds);
        if (ref != null) {
            p.addValue("refLng", ref[0]).addValue("refLat", ref[1]);
        }
        return jdbc.query(
                "SELECT l.id, l.price_monthly, " + ListingCards.distanceExpr(ref != null) + ", "
                        + "l.rating_avg, l.review_count, "
                        + "COALESCE((SELECT array_agg(a.amenity_code::text) FROM listing_amenity a "
                        + "WHERE a.listing_id = l.id), ARRAY[]::text[]) AS amenities, "
                        + "(SELECT ts.level FROM trust_score ts WHERE ts.listing_id = l.id "
                        + "ORDER BY ts.computed_at DESC LIMIT 1) AS risk_level "
                        + "FROM listing l WHERE l.id IN (:ids)",
                p,
                (rs, i) -> new Row(
                        new RankCandidate(
                                rs.getObject("id", UUID.class).toString(),
                                rs.getBigDecimal("price_monthly"),
                                rs.getBigDecimal("distance_km"),
                                textArray(rs.getArray("amenities")),
                                rs.getBigDecimal("rating_avg"),
                                rs.getInt("review_count")),
                        rs.getString("risk_level")));
    }

    private static List<String> textArray(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        return List.of((String[]) array.getArray());
    }

    private record Profile(BigDecimal budgetMax, BigDecimal maxDistanceKm, List<String> requiredAmenities,
                           RankImportances importances) {
    }

    private record Row(RankCandidate candidate, String riskLevel) {
    }
}
