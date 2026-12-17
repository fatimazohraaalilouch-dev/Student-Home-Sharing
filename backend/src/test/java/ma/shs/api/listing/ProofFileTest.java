package ma.shs.api.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import ma.shs.api.common.ApiException;
import org.junit.jupiter.api.Test;

/** Contrôle des fichiers de justificatif (S3-A2) : format reconnu par les octets, jamais par le nom. */
class ProofFileTest {

    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16};
    static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
    static final byte[] WEBP = "RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1);

    @Test
    void detect_reconnaitJpegPngEtWebp() {
        assertEquals("jpg", ProofFile.detect(JPEG));
        assertEquals("png", ProofFile.detect(PNG));
        assertEquals("webp", ProofFile.detect(WEBP));
    }

    @Test
    void detect_refuseLesAutresFormats() {
        assertNull(ProofFile.detect(new byte[] {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0}));          // exécutable
        assertNull(ProofFile.detect("%PDF-1.7".getBytes(StandardCharsets.US_ASCII)));              // PDF
        assertNull(ProofFile.detect("RIFF\u0000\u0000\u0000\u0000WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1)));
        assertNull(ProofFile.detect(new byte[] {(byte) 0xFF, (byte) 0xD8}));                       // tronqué
        assertNull(ProofFile.detect(new byte[0]));
    }

    @Test
    void inspect_refuseVide_tropGros_etFormatInconnu_en400() {
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class, () -> ProofFile.inspect(new byte[0])).code());
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class, () -> ProofFile.inspect(null)).code());
        byte[] big = new byte[(int) ProofFile.MAX_BYTES + 1];
        System.arraycopy(JPEG, 0, big, 0, JPEG.length);
        assertEquals(400, assertThrows(ApiException.class, () -> ProofFile.inspect(big)).status().value());
        assertEquals("VALIDATION_ERROR",
                assertThrows(ApiException.class, () -> ProofFile.inspect(new byte[] {'M', 'Z', 1, 2})).code());
    }

    @Test
    void inspect_accepteDixMoExactement() {
        byte[] max = new byte[(int) ProofFile.MAX_BYTES];
        System.arraycopy(PNG, 0, max, 0, PNG.length);
        assertEquals("png", ProofFile.inspect(max));
    }

    @Test
    void sha256Hex_vecteurConnu() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                ProofFile.sha256Hex("abc".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void proofType_parse_refuseInconnuEtAbsent() {
        assertEquals(ProofType.TITLE_DEED, ProofType.parse("TITLE_DEED"));
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class, () -> ProofType.parse("PASSEPORT")).code());
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class, () -> ProofType.parse(null)).code());
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class, () -> ProofType.parse("title_deed")).code());
    }
}
