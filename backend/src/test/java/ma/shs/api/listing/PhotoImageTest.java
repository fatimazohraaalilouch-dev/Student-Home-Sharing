package ma.shs.api.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import ma.shs.api.common.ApiException;
import org.junit.jupiter.api.Test;

class PhotoImageTest {

    /** Dégradé horizontal : montant (clair à droite) ou descendant (clair à gauche). */
    static BufferedImage gradient(boolean ascending) {
        BufferedImage img = new BufferedImage(90, 80, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 90; x++) {
            int v = ascending ? x * 255 / 89 : 255 - x * 255 / 89;
            for (int y = 0; y < 80; y++) {
                img.setRGB(x, y, (v << 16) | (v << 8) | v);
            }
        }
        return img;
    }

    static byte[] encode(BufferedImage img, String format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    @Test
    void dhash_estStable_surDeuxDegradesOpposes() {
        assertEquals("0000000000000000", PhotoImage.dhash(gradient(true)));
        assertEquals("ffffffffffffffff", PhotoImage.dhash(gradient(false)));
    }

    @Test
    void inspect_accepteJpegEtPng_etRenvoieUnPhashDe16Caracteres() throws Exception {
        PhotoImage.Result jpg = PhotoImage.inspect(encode(gradient(false), "jpg"));
        PhotoImage.Result png = PhotoImage.inspect(encode(gradient(true), "png"));
        assertEquals("jpg", jpg.extension());
        assertEquals("png", png.extension());
        assertEquals(16, jpg.phash().length());
        assertNotEquals(jpg.phash(), png.phash());
    }

    @Test
    void inspect_refuseUnExecutable_memeAvecUneSignatureDImage() {
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0};
        assertThrows(ApiException.class, () -> PhotoImage.inspect(exe));
        // signature JPEG mais contenu qui n'est pas une image : refusé au décodage
        byte[] fake = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4, 5, 6, 7, 8};
        assertThrows(ApiException.class, () -> PhotoImage.inspect(fake));
    }

    @Test
    void inspect_refuseVideEtTropVolumineux() {
        assertThrows(ApiException.class, () -> PhotoImage.inspect(new byte[0]));
        byte[] big = new byte[(int) PhotoImage.MAX_BYTES + 1];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;
        assertThrows(ApiException.class, () -> PhotoImage.inspect(big));
    }

    @Test
    void detect_neReconnaitQueJpegEtPng() {
        assertNull(PhotoImage.detect(new byte[] {'G', 'I', 'F', '8', '9', 'a', 0, 0}));
        assertNull(PhotoImage.detect("#!/bin/sh".getBytes()));
    }
}