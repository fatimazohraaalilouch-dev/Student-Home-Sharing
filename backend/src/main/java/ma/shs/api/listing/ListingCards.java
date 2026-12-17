package ma.shs.api.listing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Éléments SQL communs aux routes qui renvoient une carte d'annonce (recherche, détail, favoris) :
 * position de l'établissement du locataire, distance, photo de couverture, dernier justificatif et
 * dernier indice de risque. Une seule définition, pour que les cartes soient identiques partout.
 */
@Component
class ListingCards {

    /** Score provisoire, identique pour toutes les annonces (le vrai classement arrive en S3). */
    static final int PROVISIONAL_COMPATIBILITY = 80;

    /** Point de référence (paramètres :refLng et :refLat) : l'établissement du profil. */
    static final String REF_POINT = "ST_SetSRID(ST_MakePoint(:refLng, :refLat), 4326)::geography";

    /** Colonnes calculées d'une carte (à placer après les colonnes de {@code listing l}). */
    static final String EXTRA_COLUMNS =
            "(SELECT ph.url FROM listing_photo ph WHERE ph.listing_id = l.id "
                    + "ORDER BY ph.is_cover DESC, ph.position LIMIT 1) AS cover_url, "
                    + "(SELECT op.status FROM owner_proof op WHERE op.listing_id = l.id "
                    + "ORDER BY op.submitted_at DESC LIMIT 1) AS proof_status, "
                    + "(SELECT ts.level FROM trust_score ts WHERE ts.listing_id = l.id "
                    + "ORDER BY ts.computed_at DESC LIMIT 1) AS risk_level, "
                    + "round(ST_Y(l.location::geometry)::numeric, 3) AS latitude, "
                    + "round(ST_X(l.location::geometry)::numeric, 3) AS longitude";

    /**
     * Condition SQL : le dernier indice de risque n'est pas HIGH (une annonce sans indice passe).
     * Une annonce à risque élevé n'apparaît jamais dans la recherche.
     */
    static final String NOT_HIGH_RISK =
            "COALESCE((SELECT ts.level FROM trust_score ts WHERE ts.listing_id = l.id "
                    + "ORDER BY ts.computed_at DESC LIMIT 1), 'LOW') <> 'HIGH'";

    /** Colonnes de {@code listing l} lues par {@link #card(ResultSet, int)}. */
    static final String CARD_COLUMNS =
            "l.id, l.title, l.type, l.price_monthly, l.city, l.status, l.rating_avg, l.review_count";

    private final NamedParameterJdbcTemplate jdbc;

    ListingCards(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Position de l'établissement du profil de recherche (longitude, latitude), ou null. */
    double[] establishmentPoint(UUID userId) {
        List<double[]> rows = jdbc.query(
                "SELECT ST_X(e.location::geometry) AS lng, ST_Y(e.location::geometry) AS lat "
                        + "FROM tenant_profile tp JOIN establishment e ON e.id = tp.establishment_id "
                        + "WHERE tp.user_id = :id",
                Map.of("id", userId),
                (rs, i) -> new double[] {rs.getDouble("lng"), rs.getDouble("lat")});
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Expression SQL de la distance en km (colonne distance_km), null sans établissement. */
    static String distanceExpr(boolean hasRef) {
        return hasRef
                ? "round((ST_Distance(l.location, " + REF_POINT + ") / 1000.0)::numeric, 2) AS distance_km"
                : "NULL::numeric AS distance_km";
    }

    ListingCardDto card(ResultSet rs, int rank) throws SQLException {
        return new ListingCardDto(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getString("type"),
                rs.getBigDecimal("price_monthly"),
                rs.getString("city"),
                rs.getBigDecimal("distance_km"),
                rs.getString("cover_url"),
                rs.getString("status"),
                rs.getString("proof_status"),
                rs.getString("risk_level"),
                PROVISIONAL_COMPATIBILITY,
                rank,
                rs.getBigDecimal("rating_avg"),
                rs.getInt("review_count"),
                rs.getBigDecimal("latitude"),
                rs.getBigDecimal("longitude"));
    }

    /** Même carte avec le score de compatibilité et le rang calculés. */
    static ListingCardDto scored(ListingCardDto c, int compatibilityPercent, int rank) {
        return new ListingCardDto(
                c.id(), c.title(), c.type(), c.priceMonthly(), c.city(), c.distanceKm(), c.coverUrl(),
                c.status(), c.proofStatus(), c.riskLevel(), compatibilityPercent, rank, c.ratingAvg(),
                c.reviewCount(), c.latitude(), c.longitude());
    }
}
