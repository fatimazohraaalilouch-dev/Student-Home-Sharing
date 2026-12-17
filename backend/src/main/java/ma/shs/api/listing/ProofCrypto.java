package ma.shs.api.listing;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Chiffrement des justificatifs au repos (S3-A2) : AES-256-GCM. Le fichier stocké vaut
 * IV (12 octets, aléatoire à chaque fichier) + texte chiffré + balise d'authentification (16 octets) :
 * toute modification du fichier est détectée au déchiffrement.
 *
 * La clé vient de la variable d'environnement SHS_PROOF_KEY (Base64 de 32 octets). Sans clé valide,
 * l'application refuse de démarrer plutôt que de stocker un justificatif en clair.
 */
@Component
public class ProofCrypto {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BYTES = 32;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public ProofCrypto(@Value("${shs.proof-key:}") String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalStateException(
                    "SHS_PROOF_KEY absente : définissez une clé AES-256 en Base64 (openssl rand -base64 32)");
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("SHS_PROOF_KEY n'est pas du Base64 valide");
        }
        if (raw.length != KEY_BYTES) {
            throw new IllegalStateException("SHS_PROOF_KEY doit contenir exactement 32 octets (AES-256)");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    public byte[] encrypt(byte[] plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain);
            byte[] out = new byte[IV_BYTES + encrypted.length];
            System.arraycopy(iv, 0, out, 0, IV_BYTES);
            System.arraycopy(encrypted, 0, out, IV_BYTES, encrypted.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiffrement impossible", e);
        }
    }

    /** Lève IllegalStateException si le fichier est tronqué, modifié ou chiffré avec une autre clé. */
    public byte[] decrypt(byte[] stored) {
        if (stored == null || stored.length < IV_BYTES + TAG_BITS / 8) {
            throw new IllegalStateException("Fichier chiffré invalide");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(TAG_BITS, Arrays.copyOfRange(stored, 0, IV_BYTES)));
            return cipher.doFinal(stored, IV_BYTES, stored.length - IV_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Déchiffrement impossible (fichier modifié ou mauvaise clé)");
        }
    }
}
