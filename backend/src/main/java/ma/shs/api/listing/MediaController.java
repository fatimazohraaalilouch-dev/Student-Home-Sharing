package ma.shs.api.listing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import ma.shs.api.common.ApiException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** GET /media/... : fichiers des photos, route publique (noms aléatoires), voir DECISIONS n°37. */
@RestController
public class MediaController {

    private final MediaStorage storage;

    public MediaController(MediaStorage storage) {
        this.storage = storage;
    }

    @GetMapping("/media/listings/{listingId}/{filename}")
    public ResponseEntity<byte[]> get(@PathVariable("listingId") UUID listingId,
                                      @PathVariable("filename") String filename) throws IOException {
        Path file = storage.find(listingId, filename)
                .orElseThrow(() -> ApiException.notFound("Photo introuvable"));
        MediaType type = filename.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'")
                .body(Files.readAllBytes(file));
    }
}