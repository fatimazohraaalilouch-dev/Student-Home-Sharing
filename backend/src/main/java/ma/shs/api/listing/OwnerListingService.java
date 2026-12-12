package ma.shs.api.listing;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Annonces côté propriétaire (S2-A1) : brouillon, CRUD, enregistrement par étape.
 * Une annonce d'un autre propriétaire : 403 FORBIDDEN ; un identifiant inconnu : 404.
 * Le statut ne change jamais via PATCH : seules les transitions de {@link ListingStatus}, par
 * {@link #changeStatus}, le modifient (utilisé par la soumission S2-A2 et la publication S3-A2).
 */
@Service
public class OwnerListingService {

    private static final Set<String> AMENITIES =
            Set.of("WIFI", "HOT_WATER", "KITCHEN", "WASHER", "DESK", "AIR_CONDITIONING");

    private final NamedParameterJdbcTemplate jdbc;
    private final ListingCards cards;

    public OwnerListingService(NamedParameterJdbcTemplate jdbc, ListingCards cards) {
        this.jdbc = jdbc;
        this.cards = cards;
    }

    /** GET /me/listings : toutes mes annonces, toutes étapes confondues, la plus récente d'abord. */
    @Transactional(readOnly = true)
    public List<ListingCardDto> list(UUID ownerId) {
        return jdbc.query(
                "SELECT " + ListingCards.CARD_COLUMNS + ", " + ListingCards.distanceExpr(false)
                        + ", " + ListingCards.EXTRA_COLUMNS
                        + " FROM listing l WHERE l.owner_id = :owner ORDER BY l.updated_at DESC, l.id",
                Map.of("owner", ownerId),
                (rs, i) -> {
                    ListingCardDto c = cards.card(rs, 0);
                    return new ListingCardDto(c.id(), c.title(), c.type(), c.priceMonthly(), c.city(),
                            c.distanceKm(), c.coverUrl(), c.status(), c.proofStatus(), c.riskLevel(),
                            0, 0, c.ratingAvg(), c.reviewCount());
                });
    }

    /** POST /me/listings : crée un brouillon (status DRAFT, draft_step 1 par défaut). */
    @Transactional
    public OwnerListingDto create(UUID ownerId, ListingDraftRequest in) {
        validate(in);
        UUID id = jdbc.queryForObject(
                "INSERT INTO listing (owner_id) VALUES (:owner) RETURNING id",
                Map.of("owner", ownerId), UUID.class);
        applyFields(id, in);
        return read(id);
    }

    /** GET /me/listings/{id}. */
    @Transactional(readOnly = true)
    public OwnerListingDto get(UUID ownerId, UUID listingId) {
        findOwned(ownerId, listingId, false);
        return read(listingId);
    }

    /**
     * PATCH /me/listings/{id} : enregistrement par étape (champs absents inchangés).
     * Refusé pendant le contrôle (UNDER_REVIEW). Une annonce PUBLISHED reste PUBLISHED : le
     * re-contrôle des champs sensibles (prix, photos, adresse) se fera sans la retirer de la
     * recherche ; une suspension éventuelle vient du calcul de risque (S3-A3), pas d'ici.
     */
    @Transactional
    public OwnerListingDto update(UUID ownerId, UUID listingId, ListingDraftRequest in) {
        Row row = findOwned(ownerId, listingId, true);
        if (!row.status().isEditableByOwner()) {
            throw invalidState("Cette annonce est en cours de contrôle : modification impossible");
        }
        validate(in);
        applyFields(listingId, in);
        return read(listingId);
    }

    /** DELETE /me/listings/{id} : DRAFT ou PUBLISHED, sans réservation acceptée à venir. */
    @Transactional
    public void delete(UUID ownerId, UUID listingId) {
        Row row = findOwned(ownerId, listingId, true);
        if (!row.status().isDeletableByOwner()) {
            throw invalidState("Cette annonce ne peut pas être supprimée dans son état actuel");
        }
        Integer upcoming = jdbc.queryForObject(
                "SELECT count(*) FROM booking WHERE listing_id = :id AND status = 'ACCEPTED' "
                        + "AND end_date >= :today",
                new MapSqlParameterSource().addValue("id", listingId)
                        .addValue("today", LocalDate.now(ZoneOffset.UTC)),
                Integer.class);
        if (upcoming != null && upcoming > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_HAS_UPCOMING_BOOKING",
                    "Une réservation acceptée est à venir : suppression impossible");
        }
        try {
            jdbc.update("DELETE FROM listing WHERE id = :id", Map.of("id", listingId));
        } catch (DataIntegrityViolationException e) {
            // booking.listing_id n'a pas de ON DELETE CASCADE : un historique de réservations bloque.
            throw invalidState("Cette annonce a un historique de réservations : suppression impossible");
        }
    }

    /**
     * Seul point de changement de statut (pour S2-A2 « soumettre », S3-A2 « publier », S3-A3
     * « suspendre »). Refuse toute transition absente de docs/06 avec 409 INVALID_STATE.
     */
    @Transactional
    public void changeStatus(UUID listingId, ListingStatus next) {
        List<ListingStatus> rows = jdbc.query(
                "SELECT status FROM listing WHERE id = :id FOR UPDATE",
                Map.of("id", listingId),
                (rs, i) -> ListingStatus.valueOf(rs.getString("status")));
        if (rows.isEmpty()) {
            throw ApiException.notFound("Annonce introuvable");
        }
        ListingStatus current = rows.get(0);
        if (!current.canTransitionTo(next)) {
            throw invalidState("Transition interdite : " + current + " vers " + next);
        }
        String publishedAt = next == ListingStatus.PUBLISHED ? ", published_at = COALESCE(published_at, now())" : "";
        jdbc.update("UPDATE listing SET status = :next, updated_at = now()" + publishedAt + " WHERE id = :id",
                new MapSqlParameterSource().addValue("next", next.name()).addValue("id", listingId));
    }

    // ---------- interne ----------

    private record Row(UUID ownerId, ListingStatus status) {
    }

    private record Assignments(List<String> sets, MapSqlParameterSource params) {
    }

    private Row findOwned(UUID ownerId, UUID listingId, boolean lock) {
        List<Row> rows = jdbc.query(
                "SELECT owner_id, status FROM listing WHERE id = :id" + (lock ? " FOR UPDATE" : ""),
                Map.of("id", listingId),
                (rs, i) -> new Row(rs.getObject("owner_id", UUID.class),
                        ListingStatus.valueOf(rs.getString("status"))));
        if (rows.isEmpty()) {
            throw ApiException.notFound("Annonce introuvable");
        }
        if (!rows.get(0).ownerId().equals(ownerId)) {
            throw ApiException.forbidden("Cette annonce ne vous appartient pas");
        }
        return rows.get(0);
    }

    private static void validate(ListingDraftRequest in) {
        if ((in.latitude() == null) != (in.longitude() == null)) {
            throw ApiException.validation("latitude", "latitude et longitude vont ensemble");
        }
        if (in.amenities() != null) {
            for (String code : in.amenities()) {
                if (code == null || !AMENITIES.contains(code)) {
                    throw ApiException.validation("amenities", "code d'équipement inconnu");
                }
            }
        }
    }

    private void applyFields(UUID listingId, ListingDraftRequest in) {
        Assignments a = assignments(in);
        List<String> sets = new ArrayList<>(a.sets());
        sets.add("updated_at = now()");
        a.params().addValue("id", listingId);
        jdbc.update("UPDATE listing SET " + String.join(", ", sets) + " WHERE id = :id", a.params());
        if (in.amenities() != null) {
            jdbc.update("DELETE FROM listing_amenity WHERE listing_id = :id", Map.of("id", listingId));
            for (String code : new LinkedHashSet<>(in.amenities())) {
                jdbc.update("INSERT INTO listing_amenity (listing_id, amenity_code) VALUES (:id, :code)",
                        Map.of("id", listingId, "code", code));
            }
        }
    }

    /** Les noms de colonnes viennent de ce code, jamais du client : pas d'injection SQL possible. */
    private static Assignments assignments(ListingDraftRequest in) {
        List<String> sets = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource();
        put(sets, p, "title", in.title());
        put(sets, p, "description", in.description());
        put(sets, p, "type", in.type());
        put(sets, p, "price_monthly", in.priceMonthly());
        put(sets, p, "charges_included", in.chargesIncluded());
        put(sets, p, "deposit_amount", in.depositAmount());
        put(sets, p, "available_from", in.availableFrom());
        put(sets, p, "surface_m2", in.surfaceM2());
        put(sets, p, "bedrooms", in.bedrooms());
        put(sets, p, "furnished", in.furnished());
        put(sets, p, "address_text", in.addressText());
        put(sets, p, "city", in.city());
        put(sets, p, "draft_step", in.draftStep());
        if (in.latitude() != null) {
            // longitude d'abord (PostGIS)
            sets.add("location = ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography");
            p.addValue("lng", in.longitude().doubleValue());
            p.addValue("lat", in.latitude().doubleValue());
        }
        return new Assignments(sets, p);
    }

    private static void put(List<String> sets, MapSqlParameterSource p, String column, Object value) {
        if (value != null) {
            sets.add(column + " = :" + column);
            p.addValue(column, value);
        }
    }

    /** Lecture sans contrôle d'accès : réservée aux méthodes de ce service qui l'ont déjà fait. */
    private OwnerListingDto read(UUID listingId) {
        OwnerListingDto base = jdbc.queryForObject(
                "SELECT " + ListingCards.CARD_COLUMNS + ", l.description, l.charges_included, "
                        + "l.deposit_amount, l.available_from, l.surface_m2, l.bedrooms, l.furnished, "
                        + "l.address_text, l.draft_step, "
                        + "ST_Y(l.location::geometry) AS lat, ST_X(l.location::geometry) AS lng, "
                        + ListingCards.distanceExpr(false) + ", " + ListingCards.EXTRA_COLUMNS
                        + " FROM listing l WHERE l.id = :id",
                Map.of("id", listingId),
                (rs, i) -> {
                    ListingCardDto c = cards.card(rs, 0);
                    return new OwnerListingDto(
                            c.id(), c.title(), c.type(), c.priceMonthly(), c.city(), null, c.coverUrl(),
                            c.status(), c.proofStatus(), c.riskLevel(), null, null, c.ratingAvg(),
                            c.reviewCount(), rs.getString("description"),
                            (Boolean) rs.getObject("charges_included"), rs.getBigDecimal("deposit_amount"),
                            rs.getObject("available_from", LocalDate.class), rs.getBigDecimal("surface_m2"),
                            (Integer) rs.getObject("bedrooms"), (Boolean) rs.getObject("furnished"),
                            List.of(), List.of(), rs.getString("address_text"),
                            rs.getBigDecimal("lat"), rs.getBigDecimal("lng"), rs.getInt("draft_step"));
                });
        if (base == null) {
            throw ApiException.notFound("Annonce introuvable");
        }
        List<String> amenities = jdbc.queryForList(
                "SELECT la.amenity_code FROM listing_amenity la JOIN amenity a ON a.code = la.amenity_code "
                        + "WHERE la.listing_id = :id ORDER BY a.sort_order",
                Map.of("id", listingId), String.class);
        List<PhotoDto> photos = jdbc.query(
                "SELECT id, url, position, is_cover FROM listing_photo WHERE listing_id = :id "
                        + "ORDER BY position, id",
                Map.of("id", listingId),
                (rs, i) -> new PhotoDto(rs.getObject("id", UUID.class), rs.getString("url"),
                        rs.getInt("position"), rs.getBoolean("is_cover")));
        return base.withDetails(amenities, photos);
    }

    private static ApiException invalidState(String message) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_STATE", message);
    }
}