package ma.shs.api.listing;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Indice de risque d'une annonce (S3-A3, tag « tenant » de docs/openapi.yaml). */
@RestController
public class TrustController {

    private final TrustService trust;

    public TrustController(TrustService trust) {
        this.trust = trust;
    }

    /** Signal de vigilance expliqué par des raisons lisibles, jamais une garantie ni une accusation. */
    @GetMapping("/listings/{id}/trust")
    public TrustDto get(@PathVariable("id") UUID id) {
        return trust.forPublishedListing(id);
    }
}
