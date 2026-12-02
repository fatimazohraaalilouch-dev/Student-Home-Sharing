package ma.shs.api.booking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.dao.DataIntegrityViolationException;

/** Cycle de vie des réservations côté locataire : demande, conflit de dates, lecture. */
@Service
public class BookingService {

    /** Arrondi du total estimé : décision à consigner dans DECISIONS.md (point ouvert S2-C1). */
    private static final int DAYS_PER_MONTH = 30;

    private static final String SELECT_BOOKING =
            "SELECT b.id, b.reference, b.start_date, b.end_date, b.message, b.status, "
            + "b.monthly_price, b.service_fee, b.total_estimated, b.created_at, "
            + "(b.status = 'COMPLETED' AND NOT EXISTS "
            + "  (SELECT 1 FROM review r WHERE r.booking_id = b.id)) AS can_review, "
            + "l.id AS l_id, l.title AS l_title, l.type AS l_type, l.price_monthly AS l_price, "
            + "l.city AS l_city, l.status AS l_status, "
            + "(SELECT p.url FROM listing_photo p WHERE p.listing_id = l.id "
            + "  ORDER BY p.is_cover DESC, p.position LIMIT 1) AS l_cover "
            + "FROM booking b JOIN listing l ON l.id = b.listing_id ";

    private static final RowMapper<BookingDto> MAPPER = (rs, i) -> new BookingDto(
            rs.getObject("id", UUID.class),
            rs.getString("reference"),
            new BookingListingDto(
                    rs.getObject("l_id", UUID.class),
                    rs.getString("l_title"),
                    rs.getString("l_type"),
                    rs.getBigDecimal("l_price"),
                    rs.getString("l_city"),
                    rs.getString("l_cover"),
                    rs.getString("l_status")),
            rs.getObject("start_date", LocalDate.class),
            rs.getObject("end_date", LocalDate.class),
            rs.getString("message"),
            BookingStatus.valueOf(rs.getString("status")),
            rs.getBigDecimal("monthly_price"),
            rs.getBigDecimal("service_fee"),
            rs.getBigDecimal("total_estimated"),
            rs.getBoolean("can_review"),
            rs.getObject("created_at", OffsetDateTime.class));

    private final NamedParameterJdbcTemplate jdbc;

    public BookingService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** POST /listings/{id}/bookings : crée une demande REQUESTED. */
    @Transactional
    public BookingDto create(UUID tenantId, UUID listingId, BookingRequest in) {
        validateDates(in);

        // Seule une annonce publiée peut recevoir une demande ; sinon elle « n'existe pas » pour le locataire.
        List<ListingRow> rows = jdbc.query(
                "SELECT owner_id, price_monthly FROM listing WHERE id = :id AND status = 'PUBLISHED'",
                Map.of("id", listingId),
                (rs, i) -> new ListingRow(
                        rs.getObject("owner_id", UUID.class), rs.getBigDecimal("price_monthly")));
        if (rows.isEmpty()) {
            throw ApiException.notFound("Annonce introuvable");
        }
        ListingRow listing = rows.get(0);
        if (listing.ownerId().equals(tenantId)) {
            throw ApiException.forbidden("Vous ne pouvez pas réserver votre propre annonce");
        }

        // La contrainte d'exclusion ne joue qu'entre ACCEPTED ; on pré-vérifie avec la même logique (bornes incluses).
        Integer conflicts = jdbc.queryForObject(
                "SELECT count(*) FROM booking WHERE listing_id = :listing AND status = 'ACCEPTED' "
                + "AND daterange(start_date, end_date, '[]') "
                + "&& daterange(CAST(:start AS date), CAST(:end AS date), '[]')",
                new MapSqlParameterSource()
                        .addValue("listing", listingId)
                        .addValue("start", in.startDate())
                        .addValue("end", in.endDate()),
                Integer.class);
        if (conflicts != null && conflicts > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_DATES_CONFLICT",
                    "Ces dates ne sont plus disponibles");
        }

        Long seq = jdbc.queryForObject("SELECT nextval('booking_ref_seq')", Map.of(), Long.class);
        String reference = String.format("SH-%d-%04d", Year.now(ZoneOffset.UTC).getValue(), seq);

        UUID id = jdbc.queryForObject(
                "INSERT INTO booking (reference, listing_id, tenant_id, start_date, end_date, message, "
                + "monthly_price, service_fee, total_estimated) "
                + "VALUES (:ref, :listing, :tenant, :start, :end, :msg, :price, 0, :total) RETURNING id",
                new MapSqlParameterSource()
                        .addValue("ref", reference)
                        .addValue("listing", listingId)
                        .addValue("tenant", tenantId)
                        .addValue("start", in.startDate())
                        .addValue("end", in.endDate())
                        .addValue("msg", in.message())
                        .addValue("price", listing.price())
                        .addValue("total", estimateTotal(listing.price(), in.startDate(), in.endDate())),
                UUID.class);
        return read(id);
    }

        /** GET /bookings/{id} : visible par le locataire et par le propriétaire de l'annonce. */
    public BookingDto get(UUID userId, UUID bookingId) {
        List<BookingDto> rows = jdbc.query(
                SELECT_BOOKING + "WHERE b.id = :id AND (b.tenant_id = :user OR l.owner_id = :user)",
                new MapSqlParameterSource().addValue("id", bookingId).addValue("user", userId),
                MAPPER);
        if (rows.isEmpty()) {
            throw ApiException.notFound("Réservation introuvable");
        }
        return rows.get(0);
    }

    /** GET /me/bookings?scope=active|history : mes réservations en tant que locataire. */
    public List<BookingDto> listMine(UUID tenantId, String scope) {
        String filter;
        String order;
        switch (scope) {
            case "active" -> {
                filter = "b.status IN ('REQUESTED','ACCEPTED')";
                order = "b.start_date ASC";
            }
            case "history" -> {
                filter = "b.status IN ('REFUSED','CANCELLED','COMPLETED')";
                order = "b.created_at DESC";
            }
            default -> throw ApiException.validation("scope", "doit valoir active ou history");
        }
        return jdbc.query(
                SELECT_BOOKING + "WHERE b.tenant_id = :tenant AND " + filter + " ORDER BY " + order,
                Map.of("tenant", tenantId), MAPPER);
    }

    /** POST /bookings/{id}/cancel : annulation par le locataire, tant que le séjour n'a pas commencé. */
    @Transactional
    public BookingDto cancel(UUID tenantId, UUID bookingId) {
        // Verrou sur la ligne : deux annulations simultanées ne peuvent pas se croiser.
        List<CancelRow> rows = jdbc.query(
                "SELECT tenant_id, status, start_date FROM booking WHERE id = :id FOR UPDATE",
                Map.of("id", bookingId),
                (rs, i) -> new CancelRow(
                        rs.getObject("tenant_id", UUID.class),
                        BookingStatus.valueOf(rs.getString("status")),
                        rs.getObject("start_date", LocalDate.class)));
        // Une réservation d'un autre locataire « n'existe pas » : on ne révèle rien.
        if (rows.isEmpty() || !rows.get(0).tenantId().equals(tenantId)) {
            throw ApiException.notFound("Réservation introuvable");
        }
        CancelRow row = rows.get(0);

        if (!row.status().canTransitionTo(BookingStatus.CANCELLED)) {
            throw invalidState("Cette réservation ne peut plus être annulée");
        }
        if (row.status() == BookingStatus.ACCEPTED
                && !LocalDate.now(ZoneOffset.UTC).isBefore(row.startDate())) {
            throw invalidState("Le séjour a déjà commencé");
        }

        jdbc.update("UPDATE booking SET status = 'CANCELLED', cancelled_at = now(), updated_at = now() "
                + "WHERE id = :id", Map.of("id", bookingId));
        return read(bookingId);
    }

        /** GET /me/booking-requests : demandes reçues sur mes annonces, les REQUESTED d'abord. */
    public List<BookingDto> listRequests(UUID ownerId) {
        return jdbc.query(
                SELECT_BOOKING + "WHERE l.owner_id = :owner "
                        + "ORDER BY (b.status = 'REQUESTED') DESC, b.created_at DESC",
                Map.of("owner", ownerId), MAPPER);
    }

    /** POST /bookings/{id}/accept : vérification du chevauchement et acceptation dans une seule transaction. */
    @Transactional
    public BookingDto accept(UUID ownerId, UUID bookingId) {
        OwnerRow row = lockForOwner(ownerId, bookingId);
        if (!row.status().canTransitionTo(BookingStatus.ACCEPTED)) {
            throw invalidState("Cette demande ne peut plus être acceptée");
        }

        Integer conflicts = jdbc.queryForObject(
                "SELECT count(*) FROM booking WHERE listing_id = :listing AND status = 'ACCEPTED' "
                + "AND daterange(start_date, end_date, '[]') "
                + "&& daterange(CAST(:start AS date), CAST(:end AS date), '[]')",
                new MapSqlParameterSource()
                        .addValue("listing", row.listingId())
                        .addValue("start", row.startDate())
                        .addValue("end", row.endDate()),
                Integer.class);
        if (conflicts != null && conflicts > 0) {
            throw datesConflict();
        }

        try {
            jdbc.update("UPDATE booking SET status = 'ACCEPTED', updated_at = now() WHERE id = :id",
                    Map.of("id", bookingId));
        } catch (DataIntegrityViolationException e) {
            // Une autre acceptation qui chevauche vient de passer : la contrainte d'exclusion tranche.
            throw datesConflict();
        }
        return read(bookingId);
    }

    /** POST /bookings/{id}/refuse : refus par le propriétaire. */
    @Transactional
    public BookingDto refuse(UUID ownerId, UUID bookingId) {
        OwnerRow row = lockForOwner(ownerId, bookingId);
        if (!row.status().canTransitionTo(BookingStatus.REFUSED)) {
            throw invalidState("Cette demande ne peut plus être refusée");
        }
        jdbc.update("UPDATE booking SET status = 'REFUSED', updated_at = now() WHERE id = :id",
                Map.of("id", bookingId));
        return read(bookingId);
    }

    /** Passe à COMPLETED les réservations ACCEPTED dont la date de départ est atteinte ; renvoie leur nombre. */
    @Transactional
    public int completeEnded(LocalDate today) {
        return jdbc.update(
                "UPDATE booking SET status = 'COMPLETED', updated_at = now() "
                + "WHERE status = 'ACCEPTED' AND end_date <= :today",
                Map.of("today", today));
    }
    
    /** Verrouille la réservation si elle porte sur une annonce du propriétaire ; sinon elle « n'existe pas ». */
    private OwnerRow lockForOwner(UUID ownerId, UUID bookingId) {
        List<OwnerRow> rows = jdbc.query(
                "SELECT b.status, b.listing_id, b.start_date, b.end_date "
                + "FROM booking b JOIN listing l ON l.id = b.listing_id "
                + "WHERE b.id = :id AND l.owner_id = :owner FOR UPDATE OF b",
                new MapSqlParameterSource().addValue("id", bookingId).addValue("owner", ownerId),
                (rs, i) -> new OwnerRow(
                        BookingStatus.valueOf(rs.getString("status")),
                        rs.getObject("listing_id", UUID.class),
                        rs.getObject("start_date", LocalDate.class),
                        rs.getObject("end_date", LocalDate.class)));
        if (rows.isEmpty()) {
            throw ApiException.notFound("Réservation introuvable");
        }
        return rows.get(0);
    }

    private static ApiException datesConflict() {
        return new ApiException(HttpStatus.CONFLICT, "BOOKING_DATES_CONFLICT",
                "Ces dates chevauchent une réservation déjà acceptée");
    }


    private static ApiException invalidState(String message) {
        return new ApiException(HttpStatus.CONFLICT, "BOOKING_INVALID_STATE", message);
    }

    /** Total estimé = loyer mensuel × jours / 30, arrondi à 2 décimales (proposition à valider). */
    static BigDecimal estimateTotal(BigDecimal monthlyPrice, LocalDate start, LocalDate end) {
        long days = ChronoUnit.DAYS.between(start, end);
        return monthlyPrice.multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(DAYS_PER_MONTH), 2, RoundingMode.HALF_UP);
    }

    private void validateDates(BookingRequest in) {
        Map<String, Object> errors = new LinkedHashMap<>();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (in.startDate().isBefore(today)) {
            errors.put("startDate", "ne peut pas être dans le passé");
        }
        if (!in.endDate().isAfter(in.startDate())) {
            errors.put("endDate", "doit être après startDate");
        }
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Données invalides", errors);
        }
    }

    /** Lecture brute, sans contrôle d'accès : réservée aux méthodes de ce service qui l'ont déjà fait. */
    private BookingDto read(UUID bookingId) {
        List<BookingDto> rows = jdbc.query(SELECT_BOOKING + "WHERE b.id = :id",
                Map.of("id", bookingId), MAPPER);
        if (rows.isEmpty()) {
            throw ApiException.notFound("Réservation introuvable");
        }
        return rows.get(0);
    }


    private record ListingRow(UUID ownerId, BigDecimal price) {
    }
    
    private record CancelRow(UUID tenantId, BookingStatus status, LocalDate startDate) {
    }

    private record OwnerRow(BookingStatus status, UUID listingId, LocalDate startDate, LocalDate endDate) {
    }
}