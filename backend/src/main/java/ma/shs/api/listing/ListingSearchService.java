package ma.shs.api.listing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recherche stricte d'annonces (S2-B1) : seules les annonces PUBLISHED, filtrées en SQL (budget,
 * distance PostGIS, types, équipements...). Pas de classement intelligent : le score est provisoire
 * (80, comme le service simulé) et l'assouplissement des critères ({@code relaxed}) arrive en S3.
 */
@Service
public class ListingSearchService {

    private static final int MAX_SIZE = 100;
    private static final Set<String> TYPES = Set.of("ROOM", "STUDIO", "APARTMENT", "SHARED_ROOM");
    private static final Set<String> AMENITIES =
            Set.of("WIFI", "HOT_WATER", "KITCHEN", "WASHER", "DESK", "AIR_CONDITIONING");
    private static final Set<String> SORTS = Set.of("COMPATIBILITY", "PRICE", "DISTANCE");

    private final NamedParameterJdbcTemplate jdbc;
    private final ListingCards cards;

    public ListingSearchService(NamedParameterJdbcTemplate jdbc, ListingCards cards) {
        this.jdbc = jdbc;
        this.cards = cards;
    }

    @Transactional(readOnly = true)
    public SearchResultDto search(UUID userId, ListingSearchCriteria c) {
        validate(c);
        double[] ref = cards.establishmentPoint(userId);
        boolean needsRef = c.maxDistanceKm() != null || "DISTANCE".equals(c.sort());
        if (needsRef && ref == null) {
            throw ApiException.validation(c.maxDistanceKm() != null ? "maxDistanceKm" : "sort",
                    "Choisis d'abord ton établissement dans ton profil de recherche");
        }

        MapSqlParameterSource p = new MapSqlParameterSource();
        List<String> where = new ArrayList<>();
        where.add("l.status = 'PUBLISHED'");
        if (c.budgetMin() != null) {
            where.add("l.price_monthly >= :budgetMin");
            p.addValue("budgetMin", c.budgetMin());
        }
        if (c.budgetMax() != null) {
            where.add("l.price_monthly <= :budgetMax");
            p.addValue("budgetMax", c.budgetMax());
        }
        if (c.types() != null && !c.types().isEmpty()) {
            where.add("l.type IN (:types)");
            p.addValue("types", c.types());
        }
        if (c.amenities() != null && !c.amenities().isEmpty()) {
            // Tous les équipements demandés doivent être présents.
            where.add("l.id IN (SELECT a.listing_id FROM listing_amenity a "
                    + "WHERE a.amenity_code IN (:amenities) "
                    + "GROUP BY a.listing_id HAVING count(DISTINCT a.amenity_code) = :amenityCount)");
            p.addValue("amenities", c.amenities());
            p.addValue("amenityCount", (int) c.amenities().stream().distinct().count());
        }
        if (c.furnished() != null) {
            where.add("l.furnished = :furnished");
            p.addValue("furnished", c.furnished());
        }
        if (c.availableFrom() != null) {
            // Disponible à la date demandée : disponible dès cette date ou avant.
            where.add("(l.available_from IS NULL OR l.available_from <= :availableFrom)");
            p.addValue("availableFrom", c.availableFrom());
        }
        if (ref != null) {
            p.addValue("refLng", ref[0]);
            p.addValue("refLat", ref[1]);
        }
        if (c.maxDistanceKm() != null) {
            where.add("ST_DWithin(l.location, " + ListingCards.REF_POINT + ", :maxMeters)");
            p.addValue("maxMeters", c.maxDistanceKm().multiply(BigDecimal.valueOf(1000)).doubleValue());
        }
        if (c.bbox() != null) {
            double[] b = parseBbox(c.bbox());
            where.add("ST_Intersects(l.location, ST_MakeEnvelope(:minLng, :minLat, :maxLng, :maxLat, 4326)::geography)");
            p.addValue("minLng", b[0]).addValue("minLat", b[1])
                    .addValue("maxLng", b[2]).addValue("maxLat", b[3]);
        }
        String whereSql = String.join(" AND ", where);

        Long total = jdbc.queryForObject("SELECT count(*) FROM listing l WHERE " + whereSql, p, Long.class);

        String orderBy = switch (c.sort()) {
            case "PRICE" -> "l.price_monthly ASC, l.id";
            case "DISTANCE" -> "ST_Distance(l.location, " + ListingCards.REF_POINT + ") ASC NULLS LAST, l.id";
            // Score provisoire identique pour tous : les plus récentes d'abord.
            default -> "l.published_at DESC NULLS LAST, l.id";
        };
        p.addValue("limit", c.size());
        p.addValue("offset", (long) c.page() * c.size());
        int firstRank = c.page() * c.size() + 1;

        List<ListingCardDto> items = jdbc.query(
                "SELECT " + ListingCards.CARD_COLUMNS + ", " + ListingCards.distanceExpr(ref != null)
                        + ", " + ListingCards.EXTRA_COLUMNS
                        + " FROM listing l WHERE " + whereSql
                        + " ORDER BY " + orderBy + " LIMIT :limit OFFSET :offset",
                p,
                (rs, i) -> cards.card(rs, firstRank + i));
        return new SearchResultDto(items, c.page(), c.size(), total == null ? 0 : total, null);
    }

    private static void validate(ListingSearchCriteria c) {
        if (c.budgetMin() != null && c.budgetMin().signum() < 0) {
            throw ApiException.validation("budgetMin", "Doit être positif ou nul");
        }
        if (c.budgetMax() != null && c.budgetMax().signum() < 0) {
            throw ApiException.validation("budgetMax", "Doit être positif ou nul");
        }
        if (c.budgetMin() != null && c.budgetMax() != null && c.budgetMin().compareTo(c.budgetMax()) > 0) {
            throw ApiException.validation("budgetMin", "Doit être inférieur ou égal à budgetMax");
        }
        if (c.maxDistanceKm() != null && c.maxDistanceKm().signum() <= 0) {
            throw ApiException.validation("maxDistanceKm", "Doit être supérieur à 0");
        }
        if (c.types() != null && !TYPES.containsAll(c.types())) {
            throw ApiException.validation("type", "Valeur inconnue");
        }
        if (c.amenities() != null && !AMENITIES.containsAll(c.amenities())) {
            throw ApiException.validation("amenities", "Valeur inconnue");
        }
        if (!SORTS.contains(c.sort())) {
            throw ApiException.validation("sort", "Valeurs possibles : COMPATIBILITY, PRICE, DISTANCE");
        }
        if (c.page() < 0) {
            throw ApiException.validation("page", "Doit être supérieur ou égal à 0");
        }
        if (c.size() < 1 || c.size() > MAX_SIZE) {
            throw ApiException.validation("size", "Doit être compris entre 1 et " + MAX_SIZE);
        }
    }

    /** « minLng,minLat,maxLng,maxLat » en degrés décimaux. */
    private static double[] parseBbox(String bbox) {
        String[] parts = bbox.split(",");
        if (parts.length != 4) {
            throw ApiException.validation("bbox", "Format attendu : minLng,minLat,maxLng,maxLat");
        }
        double[] v = new double[4];
        try {
            for (int i = 0; i < 4; i++) {
                v[i] = Double.parseDouble(parts[i].trim());
            }
        } catch (NumberFormatException e) {
            throw ApiException.validation("bbox", "Format attendu : minLng,minLat,maxLng,maxLat");
        }
        boolean ok = v[0] >= -180 && v[2] <= 180 && v[1] >= -90 && v[3] <= 90 && v[0] < v[2] && v[1] < v[3];
        if (!ok) {
            throw ApiException.validation("bbox", "Coordonnées hors limites ou dans le mauvais ordre");
        }
        return v;
    }
}
