package ma.shs.api.listing;

import jakarta.validation.Valid;
import java.util.UUID;
import ma.shs.api.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Routes photos du tag « owner » de docs/openapi.yaml. */
@RestController
public class OwnerPhotoController {

    private final ListingPhotoService photos;

    public OwnerPhotoController(ListingPhotoService photos) {
        this.photos = photos;
    }

    @PostMapping(path = "/me/listings/{id}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PhotoDto add(Authentication auth, @PathVariable("id") UUID id,
                        @RequestPart("file") MultipartFile file) {
        return photos.add(CurrentUser.id(auth), id, file);
    }

    @DeleteMapping("/me/listings/{id}/photos")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Authentication auth, @PathVariable("id") UUID id,
                       @RequestParam("photoId") UUID photoId) {
        photos.delete(CurrentUser.id(auth), id, photoId);
    }

    @PutMapping("/me/listings/{id}/photos/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reorder(Authentication auth, @PathVariable("id") UUID id,
                        @Valid @RequestBody PhotoOrderRequest body) {
        photos.reorder(CurrentUser.id(auth), id, body.photoIds());
    }
}