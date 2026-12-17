package ma.shs.api.listing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Fichiers CHIFFRÉS des justificatifs (S3-A2), sur un volume distinct de /media : aucune route ne les
 * sert. Les noms sont générés par le serveur ({uuid}.bin) et vérifiés à chaque lecture.
 */
@Component
public class ProofStorage {

    private static final Logger log = LoggerFactory.getLogger(ProofStorage.class);
    private static final Pattern FILE_REF = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.bin$");

    private final Path root;

    public ProofStorage(@Value("${shs.proof-dir}") String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    /** Écrit le fichier déjà chiffré et renvoie son file_ref (jamais exposé par l'API). */
    String store(UUID proofId, byte[] encrypted) throws IOException {
        Files.createDirectories(root);
        String fileRef = proofId + ".bin";
        Files.write(root.resolve(fileRef), encrypted);
        return fileRef;
    }

    byte[] read(String fileRef) throws IOException {
        return Files.readAllBytes(resolve(fileRef));
    }

    /** Supprime le fichier ; une erreur est journalisée (sans le nom du fichier) mais jamais relancée. */
    void delete(String fileRef) {
        try {
            Files.deleteIfExists(resolve(fileRef));
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Suppression d'un justificatif chiffré impossible ({})", e.getClass().getSimpleName());
        }
    }

    boolean exists(String fileRef) {
        return Files.isRegularFile(resolve(fileRef));
    }

    private Path resolve(String fileRef) {
        if (fileRef == null || !FILE_REF.matcher(fileRef).matches()) {
            throw new IllegalArgumentException("file_ref invalide");
        }
        Path file = root.resolve(fileRef).normalize();
        if (!file.startsWith(root)) {
            throw new IllegalArgumentException("file_ref invalide");
        }
        return file;
    }
}
