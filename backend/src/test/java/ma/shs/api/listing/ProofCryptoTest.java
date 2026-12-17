package ma.shs.api.listing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** AES-256-GCM (S3-A2) : aller-retour, fichier illisible sans la clé, modification détectée. */
class ProofCryptoTest {

    private static String newKey() {
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        return Base64.getEncoder().encodeToString(k);
    }

    private static final byte[] PLAIN = "contenu du justificatif (données fictives)".getBytes(StandardCharsets.UTF_8);

    @Test
    void encryptPuisDecrypt_rendLeFichierOriginal() {
        ProofCrypto crypto = new ProofCrypto(newKey());
        assertArrayEquals(PLAIN, crypto.decrypt(crypto.encrypt(PLAIN)));
    }

    @Test
    void lefichierChiffre_necontientpasLeContenu_etAIvPlusBalise() {
        byte[] stored = new ProofCrypto(newKey()).encrypt(PLAIN);
        assertEquals(12 + PLAIN.length + 16, stored.length);
        assertFalse(new String(stored, StandardCharsets.ISO_8859_1)
                .contains(new String(PLAIN, StandardCharsets.ISO_8859_1)));
    }

    @Test
    void deuxChiffrementsDuMemeFichier_different_ivAleatoire() {
        ProofCrypto crypto = new ProofCrypto(newKey());
        assertNotEquals(Base64.getEncoder().encodeToString(crypto.encrypt(PLAIN)),
                Base64.getEncoder().encodeToString(crypto.encrypt(PLAIN)));
    }

    @Test
    void decrypt_refuseUnFichierModifie() {
        ProofCrypto crypto = new ProofCrypto(newKey());
        byte[] stored = crypto.encrypt(PLAIN);
        stored[stored.length / 2] ^= 0x01;
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(stored));
    }

    @Test
    void decrypt_refuseUneAutreCle_etUnFichierTronque() {
        byte[] stored = new ProofCrypto(newKey()).encrypt(PLAIN);
        assertThrows(IllegalStateException.class, () -> new ProofCrypto(newKey()).decrypt(stored));
        assertThrows(IllegalStateException.class, () -> new ProofCrypto(newKey()).decrypt(Arrays.copyOf(stored, 10)));
    }

    @Test
    void cleAbsenteOuInvalide_empecheLeDemarrage() {
        assertThrows(IllegalStateException.class, () -> new ProofCrypto(""));
        assertThrows(IllegalStateException.class, () -> new ProofCrypto("   "));
        assertThrows(IllegalStateException.class, () -> new ProofCrypto("pas du base64 !!"));
        assertThrows(IllegalStateException.class,
                () -> new ProofCrypto(Base64.getEncoder().encodeToString(new byte[16]))); // AES-128 : refusé
    }
}
