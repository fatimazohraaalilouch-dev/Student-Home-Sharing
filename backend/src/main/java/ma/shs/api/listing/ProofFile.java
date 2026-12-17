package ma.shs.api.listing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import ma.shs.api.common.ApiException;

/**
 * Contrôle d'un justificatif envoyé (S3-A2). Comme pour les photos, le type est reconnu par les
 * octets du fichier : le nom et le Content-Type du client sont ignorés. Le fichier n'est pas décodé
 * ici (le service intelligence le fait, avec ses propres garde-fous).
 */
final class ProofFile {

    static final long MAX_BYTES = 10L * 1024 * 1024;

    private ProofFile() {
    }

    /** Renvoie "jpg", "png" ou "webp", ou lève 400 VALIDATION_ERROR (champ file). */
    static String inspect(byte[] data) {
        if (data == null || data.length == 0) {
            throw bad("fichier vide");
        }
        if (data.length > MAX_BYTES) {
            throw bad("fichier trop volumineux (10 Mo maximum)");
        }
        String extension = detect(data);
        if (extension == null) {
            throw bad("format non accepté : JPEG, PNG ou WEBP uniquement");
        }
        return extension;
    }

    /** "jpg", "png", "webp" ou null selon les premiers octets. */
    static String detect(byte[] d) {
        if (d.length >= 3 && d[0] == (byte) 0xFF && d[1] == (byte) 0xD8 && d[2] == (byte) 0xFF) {
            return "jpg";
        }
        if (startsWith(d, 0, new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A})) {
            return "png";
        }
        // WEBP : "RIFF" + 4 octets de taille + "WEBP"
        if (d.length >= 12 && startsWith(d, 0, "RIFF".getBytes(StandardCharsets.US_ASCII))
                && startsWith(d, 8, "WEBP".getBytes(StandardCharsets.US_ASCII))) {
            return "webp";
        }
        return null;
    }

    /** SHA-256 du fichier EN CLAIR, en hexadécimal (colonne owner_proof.file_hash). */
    static String sha256Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }

    private static boolean startsWith(byte[] d, int offset, byte[] prefix) {
        if (d.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (d[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static ApiException bad(String message) {
        return ApiException.validation("file", message);
    }
}
