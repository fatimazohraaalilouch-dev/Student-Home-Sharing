package ma.shs.api.listing;

import java.util.UUID;
import ma.shs.api.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Routes /me/listings/{id}/proof du tag « owner » de docs/openapi.yaml. */
@RestController
public class ProofController {

    private final ProofService proofs;

    public ProofController(ProofService proofs) {
        this.proofs = proofs;
    }

    @PostMapping(path = "/me/listings/{id}/proof", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ProofStatusDto deposit(Authentication auth, @PathVariable("id") UUID id,
                                  @RequestPart("file") MultipartFile file,
                                  @RequestParam(value = "documentType", required = false) String documentType) {
        return proofs.deposit(CurrentUser.id(auth), id, documentType, file);
    }

    @GetMapping("/me/listings/{id}/proof")
    public ProofStatusDto status(Authentication auth, @PathVariable("id") UUID id) {
        return proofs.status(CurrentUser.id(auth), id);
    }
}
