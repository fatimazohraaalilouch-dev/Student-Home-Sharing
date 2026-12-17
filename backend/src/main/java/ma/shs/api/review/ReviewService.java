package ma.shs.api.review;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Avis vérifiés (réservation COMPLETED, un avis par réservation) et signalements d'annonces. */
@Service
public class ReviewService {

    static final int MAX_PAGE_SIZE = 50;
    static final int DEFAULT_PAGE_SIZE = 20;

    private static final RowMapper<ReviewDto> MAPPER = (rs, i) -> toDto(rs);

    private final NamedParameterJdbcTemplate jdbc;

    public ReviewService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Publie l'avis du locataire sur sa réservation. Une réservation d'un autre locataire est
     * traitée comme introuvable (404), pour ne pas révéler son existence.
     */
    @Transactional
    public ReviewDto create(UUID userId, UUID bookingId, ReviewRequest in) {
        // verrou sur la réservation : deux envois simultanés ne passent pas tous les deux
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT listing_id, status FROM booking WHERE id = :id AND tenant_id = :user FOR UPDATE",
                Map.of("id", bookingId, "user", userId));
        if (rows.isEmpty()) {
            throw ApiException.notFound("Réservation introuvable");
        }
        if (!"COMPLETED".equals(rows.get(0).get("status"))) {
            throw invalid("Un avis n'est possible qu'après un séjour terminé");
        }
        UUID listingId = (UUID) rows.get(0).get("listing_id");

        UUID reviewId;
        try {
            reviewId = jdbc.queryForObject(
                    "INSERT INTO review (booking_id, listing_id, author_id, rating, comment) "
                            + "VALUES (:booking, :listing, :user, :rating, :comment) RETURNING id",
                    new MapSqlParameterSource()
                            .addValue("booking", bookingId)
                            .addValue("listing", listingId)
                            .addValue("user", userId)
                            .addValue("rating", in.rating())
                            .addValue("comment", blankToNull(in.comment())),
                    UUID.class);
        } catch (DuplicateKeyException e) {
            throw invalid("Un avis existe déjà pour cette réservation");
        }
        refreshListingRating(listingId);
        return jdbc.queryForObject(SELECT_REVIEW + "WHERE r.id = :id", Map.of("id", reviewId), MAPPER);
    }

    /** Avis d'une annonce publiée, du plus récent au plus ancien. */
    @Transactional(readOnly = true)
    public List<ReviewDto> list(UUID listingId, int page, int size) {
        requirePublished(listingId);
        int safeSize = size < 1 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        return jdbc.query(SELECT_REVIEW + "WHERE r.listing_id = :listing "
                        + "ORDER BY r.created_at DESC, r.id LIMIT :limit OFFSET :offset",
                new MapSqlParameterSource()
                        .addValue("listing", listingId)
                        .addValue("limit", safeSize)
                        .addValue("offset", (long) safePage * safeSize),
                MAPPER);
    }

    /** Un signalement par utilisateur et par annonce ; pas de signalement de sa propre annonce. */
    @Transactional
    public void report(UUID userId, UUID listingId, ReportRequest in) {
        UUID owner = requirePublished(listingId);
        if (owner.equals(userId)) {
            throw ApiException.forbidden("Vous ne pouvez pas signaler votre propre annonce");
        }
        int inserted = jdbc.update(
                "INSERT INTO report (listing_id, reporter_id, reason, details) "
                        + "VALUES (:listing, :user, :reason, :details) "
                        + "ON CONFLICT (listing_id, reporter_id) DO NOTHING",
                new MapSqlParameterSource()
                        .addValue("listing", listingId)
                        .addValue("user", userId)
                        .addValue("reason", in.reason().name())
                        .addValue("details", blankToNull(in.details())));
        if (inserted == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REPORTED",
                    "Vous avez déjà signalé cette annonce");
        }
    }

    // ---------- outils ----------

    private static final String SELECT_REVIEW =
            "SELECT r.id, r.rating, r.comment, r.created_at, u.full_name "
            + "FROM review r JOIN app_user u ON u.id = r.author_id ";

    /** Recalcule la moyenne et le nombre d'avis depuis la table review (jamais d'incrément). */
    private void refreshListingRating(UUID listingId) {
        jdbc.update("UPDATE listing SET "
                        + "review_count = (SELECT count(*) FROM review WHERE listing_id = :id), "
                        + "rating_avg = COALESCE((SELECT round(avg(rating), 2) FROM review WHERE listing_id = :id), 0) "
                        + "WHERE id = :id",
                Map.of("id", listingId));
    }

    /** Renvoie le propriétaire ; 404 si l'annonce n'existe pas ou n'est pas publiée. */
    private UUID requirePublished(UUID listingId) {
        List<UUID> owners = jdbc.queryForList(
                "SELECT owner_id FROM listing WHERE id = :id AND status = 'PUBLISHED'",
                Map.of("id", listingId), UUID.class);
        if (owners.isEmpty()) {
            throw ApiException.notFound("Annonce introuvable");
        }
        return owners.get(0);
    }

    private static ReviewDto toDto(ResultSet rs) throws SQLException {
        return new ReviewDto(rs.getObject("id", UUID.class), rs.getInt("rating"), rs.getString("comment"),
                ReviewRules.authorName(rs.getString("full_name")),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_STATE", message);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
