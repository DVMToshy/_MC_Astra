package fr.pandoramc.immobilier;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

import fr.pandoramc.PandoraMC;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** Photos des biens : des JPEG dans le dossier du monde (pandoramc/immobilier), la grande et sa miniature. */
public final class Photos {
    /** Poids maximal d'une photo, en octets. */
    public static final int MAX_OCTETS = 900_000;
    static final int MINI_L = 384, MINI_H = 216;

    private Photos() {}

    private static Path fichier(MinecraftServer server, int id, boolean mini) {
        return server.getWorldPath(LevelResource.ROOT).resolve("pandoramc").resolve("immobilier").resolve(id + (mini ? "_mini" : "") + ".jpg");
    }

    /** Vérifie qu'on a bien reçu une photo, et fabrique sa miniature ; null si ce n'en est pas une. */
    static byte[] miniature(byte[] jpeg) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                // Taille lue dans l'en-tête, avant de décoder quoi que ce soit.
                int w = reader.getWidth(0), h = reader.getHeight(0);
                boolean connue = false;
                for (int[] t : Immobilier.TAILLES) connue |= t[0] == w && t[1] == h;
                return connue ? jpeg(reduire(reader.read(0), MINI_L, MINI_H), 0.85F) : null;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Réduit une image en faisant la moyenne des pixels. */
    public static BufferedImage reduire(BufferedImage from, int w, int h) {
        int fw = from.getWidth(), fh = from.getHeight();
        if (fw == w && fh == h) return from;
        int[] src = from.getRGB(0, 0, fw, fh, null, 0, fw), out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int y0 = y * fh / h, y1 = Math.max(y0 + 1, (y + 1) * fh / h);
            for (int x = 0; x < w; x++) {
                int x0 = x * fw / w, x1 = Math.max(x0 + 1, (x + 1) * fw / w), r = 0, g = 0, b = 0, n = (y1 - y0) * (x1 - x0);
                for (int v = y0; v < y1; v++) {
                    for (int u = x0; u < x1; u++) {
                        int c = src[v * fw + u];
                        r += c >> 16 & 255;
                        g += c >> 8 & 255;
                        b += c & 255;
                    }
                }
                out[y * w + x] = r / n << 16 | g / n << 8 | b / n;
            }
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, w, h, out, 0, w);
        return img;
    }

    public static byte[] jpeg(BufferedImage img, float qualite) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam p = writer.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(qualite);
            writer.setOutput(out);
            writer.write(null, new IIOImage(img, null, null), p);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    static void ecrire(MinecraftServer server, int id, byte[] grande, byte[] mini) throws IOException {
        Path p = fichier(server, id, false);
        Files.createDirectories(p.getParent());
        Files.write(p, grande);
        Files.write(fichier(server, id, true), mini);
    }

    static byte[] lire(MinecraftServer server, int id, boolean mini) {
        try {
            Path p = fichier(server, id, mini);
            return Files.isRegularFile(p) ? Files.readAllBytes(p) : new byte[0];
        } catch (IOException e) {
            PandoraMC.LOGGER.warn("PandoraMC : photo {} illisible", id, e);
            return new byte[0];
        }
    }

    static void effacer(MinecraftServer server, int id) {
        try {
            Files.deleteIfExists(fichier(server, id, false));
            Files.deleteIfExists(fichier(server, id, true));
        } catch (IOException e) {
            PandoraMC.LOGGER.warn("PandoraMC : photo {} impossible à effacer", id, e);
        }
    }
}
