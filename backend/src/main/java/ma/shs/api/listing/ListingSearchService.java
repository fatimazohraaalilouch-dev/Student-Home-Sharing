package ma.shs.api.listing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recherche d'annonces (S2-B1, S3-B1) : seules les annonces PUBLISHED sans risque élevé, filtrées en SQL
 * (budget, distance PostGIS, types, équipements...), puis classées par compatibilité avec le profil
 * (service intelligence, voir {@link ListingMatcher}). Sans aucun résultat, le budget puis la distance sont
 * assouplis ({@code relaxed}). Si le classement est indisponible, le score est provisoire (80) et l'ordre
 * est celui de la date de publication.
 */
@Service
public class ListingSearchService {

    private static final int MAX_SIZE = 100;
    /** Annonces envoyées au classement pour un tri par compatibilité (les plus récentes d'abord). */
    static final int CANDIDATE_LIMIT = 500;
    private static final Set<String> TYPES = Set.of("ROOM", "STUDIO", "APARTMENT", "SHARED_ROOM");
    private static final Set<String> AMENITIES =
            Set.of("WIFI", "HOT_WATER", "KITCHEN", "WASHER", "DESK", "AIR_CONDITIONING");
    private static final Set<String> SORTS = Set.of("COMPATIBILITY", "PRICE", "DISTANCE");

    private final NamedParameterJdbcTemplate jdbc;
    private final ListingCards cards;
    private final ListingMatcher matcher;

    public ListingSearchService(NamedParameterJdbcTemplate jdbc, ListingCards cards, ListingMatcher matcher) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.matcher = matcher;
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

        Found found = run(userId, c, ref, c.budgetMax(), c.maxDistanceKm());
        String relaxed = null;
        if (found.total() == 0) {
            // Aucun résultat : budget + 10 %, puis (budget + 10 % et) distance + 50 %
            BigDecimal looserBudget = MatchRules.relaxedBudget(c.budgetMax());
            if (looserBudget != null) {
                Found second = run(userId, c, ref, looserBudget, c.maxDistanceKm());
                if (second.total() > 0) {
                    found = second;
                    relaxed = "BUDGET";
                }
            }
            BigDecimal looserDistance = MatchRules.relaxedDistance(c.maxDistanceKm());
            if (relaxed == null && looserDistance != null) {
                Found third = run(userId, c, ref, looserBudget != null ? looserBudget : c.budgetMax(), looserDistance);
                if (third.total() > 0) {
                    found = third;
                    relaxed = "DISTANCE";
                }
            }
        }
        return new SearchResultDto(found.items(), c.page(), c.size(), found.total(), relaxed);
    }

    /** Une recherche avec un budget maximum et une distance maximum donnés (éventuellement assouplis). */
    private Found run(UUID userId, ListingSearchCriteria c, double[] ref,
                      BigDecimal budgetMax, BigDecimal maxDistanceKm) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        List<String> where = new ArrayList<>();
        where.add("l.status = 'PUBLISHED'");
        where.add(ListingCards.NOT_HIGH_RISK);
        if (c.budgetMin() != null) {
            where.add("l.price_monthly >= :budgetMin");
            p.addValue("budgetMin", c.budgetMin());
        }
        if (budgetMax != null) {
            where.add("l.price_monthly <= :budgetMax");
            p.addValue("budgetMax", budgetMax);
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
        if (maxDistanceKm != null) {
            where.add("ST_DWithin(l.location, " + ListingCards.REF_POINT + ", :maxMeters)");
            p.addValue("maxMeters", maxDistanceKm.multiply(BigDecimal.valueOf(1000)).doubleValue());
        }
        if (c.bbox() != null) {
            double[] b = parseBbox(c.bbox());
            where.add("ST_Intersects(l.location, ST_MakeEnvelope(:minLng, :minLat, :maxLng, :maxLat, 4326)::geography)");
            p.addValue("minLng", b[0]).addValue("minLat", b[1])
                    .addValue("maxLng", b[2]).addValue("maxLat", b[3]);
        }
        String whereSql = String.join(" AND ", where);

        Long countResult = jdbc.queryForObject("SELECT count(*) FROM listing l WHERE " + whereSql, p, Long.class);
        long total = countResult == null ? 0 : countResult;
        if (total == 0) {
            return new Found(List.of(), 0);
        }

        String select = "SELECT " + ListingCards.CARD_COLUMNS + ", " + ListingCards.distanceExpr(ref != null)
                + ", " + ListingCards.EXTRA_COLUMNS + " FROM listing l WHERE " + whereSql;
        int offset = c.page() * c.size();

        if ("COMPATIBILITY".equals(c.sort())) {
            // Le score dépend du profil : on note les candidats (les plus récents d'abord), on trie, puis on pagine
            p.addValue("limit", CANDIDATE_LIMIT);
            List<ListingCardDto> candidates = new ArrayList<>(jdbc.query(
                    select + " ORDER BY l.published_at DESC NULLS LAST, l.id LIMIT :limit",
                    p, (rs, i) -> cards.card(rs, 0)));
            Map<UUID, MatchDto> matches = matcher.match(userId,
                    candidates.stream().map(ListingCardDto::id).toList(),
                    c.budgetMax(), c.maxDistanceKm(), c.amenities());
            List<ListingCardDto> scored = new ArrayList<>();
            for (ListingCardDto card : candidates) {
                scored.add(ListingCards.scored(card, percentOf(matches, card), 0));
            }
            // Tri stable : à score égal, l'ordre par date de publication est conservé
            scored.sort(Comparator.comparingInt(ListingCardDto::compatibilityPercent).reversed());
            List<ListingCardDto> items = new ArrayList<>();
            for (int i = offset; i < Math.min(scored.size(), offset + c.size()); i++) {
                items.add(ListingCards.scored(scored.get(i), scored.get(i).compatibilityPercent(), i + 1));
            }
            return new Found(items, total);
        }

        String orderBy = "PRICE".equals(c.sort())
                ? "l.price_monthly ASC, l.id"
                : "ST_Distance(l.location, " + ListingCards.REF_POINT + ") ASC NULLS LAST, l.id";
        p.addValue("limit", c.size());
        p.addValue("offset", (long) offset);
        int firstRank = offset + 1;
        List<ListingCardDto> page = jdbc.query(
                select + " ORDER BY " + orderBy + " LIMIT :limit OFFSET :offset",
                p, (rs, i) -> cards.card(rs, firstRank + i));
        Map<UUID, MatchDto> matches = matcher.match(userId,
                page.stream().map(ListingCardDto::id).toList(),
                c.budgetMax(), c.maxDistanceKm(), c.amenities());
        List<ListingCardDto> items = new ArrayList<>();
        for (ListingCardDto card : page) {
            items.add(ListingCards.scored(card, percentOf(matches, card), card.rank()));
        }
        return new Found(items, total);
    }

    private static int percentOf(Map<UUID, MatchDto> matches, ListingCardDto card) {
        MatchDto m = matches.get(card.id());
        return m == null ? ListingCards.PROVISIONAL_COMPATIBILITY : m.compatibilityPercent();
    }

    private record Found(List<ListingCardDto> items, long total) {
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
