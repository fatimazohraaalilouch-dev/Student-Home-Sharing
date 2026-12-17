package ma.shs.api.listing;

import java.util.List;
import java.util.UUID;
import ma.shs.api.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Détail d'annonce et favoris (tag « tenant » de docs/openapi.yaml). */
@RestController
public class ListingController {

    private final ListingDetailService detail;
    private final FavoriteService favorites;
    private final ListingMatcher matcher;

    public ListingController(ListingDetailService detail, FavoriteService favorites, ListingMatcher matcher) {
        this.detail = detail;
        this.favorites = favorites;
        this.matcher = matcher;
    }

    @GetMapping("/listings/{id}")
    public ListingDetailDto get(Authentication auth, @PathVariable("id") UUID id) {
        return detail.get(CurrentUser.id(auth), id);
    }

    /** Compatibilité de l'annonce avec le profil connecté, et ses raisons (S3-B1). */
    @GetMapping("/listings/{id}/match")
    public MatchDto match(Authentication auth, @PathVariable("id") UUID id) {
        return matcher.forListing(CurrentUser.id(auth), id);
    }

    @GetMapping("/favorites")
    public List<ListingCardDto> listFavorites(Authentication auth) {
        return favorites.list(CurrentUser.id(auth));
    }

    @PutMapping("/favorites/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addFavorite(Authentication auth, @PathVariable("listingId") UUID listingId) {
        favorites.add(CurrentUser.id(auth), listingId);
    }

    @DeleteMapping("/favorites/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeFavorite(Authentication auth, @PathVariable("listingId") UUID listingId) {
        favorites.remove(CurrentUser.id(auth), listingId);
    }
}
