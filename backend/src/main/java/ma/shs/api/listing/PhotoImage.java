package ma.shs.api.listing;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import ma.shs.api.common.ApiException;

/**
 * Contrôle d'une photo envoyée et calcul de son empreinte (S2-A2). Le type est reconnu par les
 * octets du fichier puis par un vrai décodage : le nom et le Content-Type du client sont ignorés,
 * donc un exécutable renommé en .jpg est refusé.
 */
final class PhotoImage {

    static final long MAX_BYTES = 5L * 1024 * 1024;
    /** Garde-fou contre les images « bombes » : le décodage allouerait des gigaoctets. */
    static final long MAX_PIXELS = 40_000_000L;

    record Result(String extension, String phash) {
    }

    private PhotoImage() {
    }

    static Result inspect(byte[] data) {
        if (data == null || data.length == 0) {
            throw bad("fichier vide");
        }
        if (data.length > MAX_BYTES) {
            throw bad("fichier trop volumineux (5 Mo maximum)");
        }
        String extension = detect(data);
        if (extension == null) {
            throw bad("format non accepté : JPEG ou PNG uniquement");
        }
        return new Result(extension, dhash(decode(data)));
    }

    /** "jpg", "png" ou null selon les premiers octets. */
    static String detect(byte[] d) {
        if (d.length >= 3 && d[0] == (byte) 0xFF && d[1] == (byte) 0xD8 && d[2] == (byte) 0xFF) {
            return "jpg";
        }
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        if (d.length >= png.length) {
            for (int i = 0; i < png.length; i++) {
                if (d[i] != png[i]) {
                    return null;
                }
            }
            return "png";
        }
        return null;
    }

    private static BufferedImage decode(byte[] data) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw bad("image illisible");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels <= 0 || pixels > MAX_PIXELS) {
                    throw bad("dimensions de l'image trop grandes");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw bad("image illisible");
        }
    }

    /**
     * dHash 64 bits : grille 9x8 de niveaux de gris (moyenne par cellule), un bit par paire de
     * cellules voisines (« la gauche est plus claire que la droite »). 16 caractères hexadécimaux.
     */
    static String dhash(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        double[][] cell = new double[8][9];
        for (int cy = 0; cy < 8; cy++) {
            for (int cx = 0; cx < 9; cx++) {
                int x0 = Math.min(cx * w / 9, w - 1);
                int x1 = Math.max(x0 + 1, (cx + 1) * w / 9);
                int y0 = Math.min(cy * h / 8, h - 1);
                int y1 = Math.max(y0 + 1, (cy + 1) * h / 8);
                // Échantillonnage régulier (32 points par axe au plus) : rapide même sur une grande photo.
                int sx = Math.max(1, (x1 - x0) / 32);
                int sy = Math.max(1, (y1 - y0) / 32);
                double sum = 0;
                int n = 0;
                for (int y = y0; y < y1 && y < h; y += sy) {
                    for (int x = x0; x < x1 && x < w; x += sx) {
                        sum += gray(img.getRGB(x, y));
                        n++;
                    }
                }
                cell[cy][cx] = n == 0 ? 0 : sum / n;
            }
        }
        long bits = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                bits = (bits << 1) | (cell[y][x] > cell[y][x + 1] ? 1 : 0);
            }
        }
        return String.format("%016x", bits);
    }

    /** Niveau de gris ; les pixels transparents sont composés sur fond blanc. */
    private static double gray(int argb) {
        double a = ((argb >>> 24) & 0xFF) / 255.0;
        double r = ((argb >> 16) & 0xFF) * a + 255 * (1 - a);
        double g = ((argb >> 8) & 0xFF) * a + 255 * (1 - a);
        double b = (argb & 0xFF) * a + 255 * (1 - a);
        return 0.299 * r + 0.587 * g + 0.114 * b;
    }

    private static ApiException bad(String message) {
        return ApiException.validation("file", message);
    }
}