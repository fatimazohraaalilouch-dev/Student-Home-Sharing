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
 * Favoris du locataire (S2-B2). PUT et DELETE sont idempotents : les répéter donne le même résultat
 * (204). On ne peut mettre en favori qu'une annonce PUBLISHED (sinon 404) ; on peut toujours retirer
 * un favori. La liste ne montre que les annonces encore publiées, les plus récemment ajoutées d'abord.
 */
@Service
public class FavoriteService {

    private final NamedParameterJdbcTemplate jdbc;
    private final ListingCards cards;
    private final ListingMatcher matcher;

    public FavoriteService(NamedParameterJdbcTemplate jdbc, ListingCards cards, ListingMatcher matcher) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.matcher = matcher;
    }

    @Transactional
    public void add(UUID userId, UUID listingId) {
        Integer published = jdbc.queryForObject(
                "SELECT count(*) FROM listing WHERE id = :id AND status = 'PUBLISHED'",
                Map.of("id", listingId), Integer.class);
        if (published == null || published == 0) {
            throw ApiException.notFound("Annonce introuvable");
        }
        jdbc.update("INSERT INTO favorite (user_id, listing_id) VALUES (:u, :l) "
                        + "ON CONFLICT (user_id, listing_id) DO NOTHING",
                Map.of("u", userId, "l", listingId));
    }

    @Transactional
    public void remove(UUID userId, UUID listingId) {
        jdbc.update("DELETE FROM favorite WHERE user_id = :u AND listing_id = :l",
                Map.of("u", userId, "l", listingId));
    }

    @Transactional(readOnly = true)
    public List<ListingCardDto> list(UUID userId) {
        double[] ref = cards.establishmentPoint(userId);
        MapSqlParameterSource p = new MapSqlParameterSource("user", userId);
        if (ref != null) {
            p.addValue("refLng", ref[0]).addValue("refLat", ref[1]);
        }
        List<ListingCardDto> favorites = jdbc.query(
                "SELECT " + ListingCards.CARD_COLUMNS + ", " + ListingCards.distanceExpr(ref != null)
                        + ", " + ListingCards.EXTRA_COLUMNS
                        + " FROM favorite f JOIN listing l ON l.id = f.listing_id "
                        + "WHERE f.user_id = :user AND l.status = 'PUBLISHED' "
                        + "ORDER BY f.created_at DESC, l.id",
                p,
                (rs, i) -> cards.card(rs, i + 1));
        // Même score que dans les résultats de recherche ; provisoire si le classement est indisponible
        Map<UUID, MatchDto> matches = matcher.match(userId,
                favorites.stream().map(ListingCardDto::id).toList(), null, null, null);
        return favorites.stream()
                .map(f -> matches.containsKey(f.id())
                        ? ListingCards.scored(f, matches.get(f.id()).compatibilityPercent(), f.rank())
                        : f)
                .toList();
    }
}
