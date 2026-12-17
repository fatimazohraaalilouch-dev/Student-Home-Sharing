package ma.shs.api.listing;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * GET /listings/{id} (S2-B2). Un locataire ne voit que les annonces PUBLISHED : pour toute autre
 * annonce, comme pour un identifiant inconnu, la réponse est 404 (on ne révèle pas son existence).
 */
@Service
public class ListingDetailService {

    private final NamedParameterJdbcTemplate jdbc;
    private final ListingCards cards;
    private final ListingMatcher matcher;

    public ListingDetailService(NamedParameterJdbcTemplate jdbc, ListingCards cards, ListingMatcher matcher) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.matcher = matcher;
    }

    @Transactional(readOnly = true)
    public ListingDetailDto get(UUID userId, UUID listingId) {
        double[] ref = cards.establishmentPoint(userId);
        MapSqlParameterSource p = new MapSqlParameterSource("id", listingId);
        if (ref != null) {
            p.addValue("refLng", ref[0]).addValue("refLat", ref[1]);
        }
        List<ListingDetailDto> rows = jdbc.query(
                "SELECT " + ListingCards.CARD_COLUMNS + ", l.description, l.charges_included, "
                        + "l.deposit_amount, l.available_from, l.surface_m2, l.bedrooms, l.furnished, "
                        + ListingCards.distanceExpr(ref != null) + ", " + ListingCards.EXTRA_COLUMNS
                        + " FROM listing l WHERE l.id = :id AND l.status = 'PUBLISHED'",
                p,
                (rs, i) -> {
                    ListingCardDto card = cards.card(rs, 0);
                    return new ListingDetailDto(
                            card.id(), card.title(), card.type(), card.priceMonthly(), card.city(),
                            card.distanceKm(), card.coverUrl(), card.status(), card.proofStatus(),
                            card.riskLevel(), card.compatibilityPercent(), null, card.ratingAvg(),
                            card.reviewCount(), rs.getString("description"),
                            (Boolean) rs.getObject("charges_included"), rs.getBigDecimal("deposit_amount"),
                            rs.getObject("available_from", java.time.LocalDate.class),
                            rs.getBigDecimal("surface_m2"), (Integer) rs.getObject("bedrooms"),
                            (Boolean) rs.getObject("furnished"), List.of(), List.of());
                });
        if (rows.isEmpty()) {
            throw ApiException.notFound("Annonce introuvable");
        }
        ListingDetailDto d = rows.get(0);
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
        // Même score que dans la liste de résultats ; provisoire si le classement est indisponible
        MatchDto match = matcher.match(userId, List.of(listingId), null, null, null).get(listingId);
        int compatibility = match == null ? d.compatibilityPercent() : match.compatibilityPercent();
        return new ListingDetailDto(
                d.id(), d.title(), d.type(), d.priceMonthly(), d.city(), d.distanceKm(), d.coverUrl(),
                d.status(), d.proofStatus(), d.riskLevel(), compatibility, null,
                d.ratingAvg(), d.reviewCount(), d.description(), d.chargesIncluded(), d.depositAmount(),
                d.availableFrom(), d.surfaceM2(), d.bedrooms(), d.furnished(), amenities, photos);
    }
}
