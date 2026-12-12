package ma.shs.api.listing;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import ma.shs.api.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Routes du tag « owner » de docs/openapi.yaml : mes annonces. */
@RestController
public class OwnerListingController {

    private final OwnerListingService service;

    public OwnerListingController(OwnerListingService service) {
        this.service = service;
    }

    @GetMapping("/me/listings")
    public List<ListingCardDto> list(Authentication auth) {
        return service.list(CurrentUser.id(auth));
    }

    @PostMapping("/me/listings")
    @ResponseStatus(HttpStatus.CREATED)
    public OwnerListingDto create(Authentication auth, @Valid @RequestBody ListingDraftRequest body) {
        return service.create(CurrentUser.id(auth), body);
    }

    @GetMapping("/me/listings/{id}")
    public OwnerListingDto get(Authentication auth, @PathVariable("id") UUID id) {
        return service.get(CurrentUser.id(auth), id);
    }

    @PatchMapping("/me/listings/{id}")
    public OwnerListingDto update(Authentication auth, @PathVariable("id") UUID id,
                                  @Valid @RequestBody ListingDraftRequest body) {
        return service.update(CurrentUser.id(auth), id, body);
    }

    @DeleteMapping("/me/listings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Authentication auth, @PathVariable("id") UUID id) {
        service.delete(CurrentUser.id(auth), id);
    }
    
    @PostMapping("/me/listings/{id}/submit")
    public OwnerListingDto submit(Authentication auth, @PathVariable("id") UUID id) {
        return service.submit(CurrentUser.id(auth), id);
    }
}