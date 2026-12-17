package ma.shs.api.listing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Fichiers des photos sur disque (volume Docker). Les noms sont toujours générés par le serveur. */
@Component
public class MediaStorage {

    private static final Logger log = LoggerFactory.getLogger(MediaStorage.class);
    private static final String URL_PREFIX = "/media/listings/";
    private static final Pattern FILENAME = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png)$");

    private final Path root;

    public MediaStorage(@Value("${shs.media-dir}") String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    /** Écrit le fichier et renvoie son URL relative (/media/listings/{annonce}/{photo}.{ext}). */
    String store(UUID listingId, UUID photoId, String extension, byte[] data) throws IOException {
        Path dir = root.resolve("listings").resolve(listingId.toString());
        Files.createDirectories(dir);
        Files.write(dir.resolve(photoId + "." + extension), data);
        return URL_PREFIX + listingId + "/" + photoId + "." + extension;
    }

    /** Supprime le fichier d'une URL produite par {@link #store} ; ignore les autres URLs (démo). */
    void delete(String url) {
        if (url == null || !url.startsWith(URL_PREFIX)) {
            return;
        }
        Path file = root.resolve(url.substring("/media/".length())).normalize();
        if (!file.startsWith(root)) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Suppression de fichier impossible ({})", e.getClass().getSimpleName());
        }
    }

    /** Le fichier demandé, seulement si le nom a exactement la forme attendue (aucune traversée de dossier). */
    Optional<Path> find(UUID listingId, String filename) {
        if (filename == null || !FILENAME.matcher(filename).matches()) {
            return Optional.empty();
        }
        Path file = root.resolve("listings").resolve(listingId.toString()).resolve(filename).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        return Optional.of(file);
    }
}