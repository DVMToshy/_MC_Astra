package fr.pandoramc.station;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Encodeur PNG compact pour les skins (ARGB → PNG RGBA, compression maximale avec filtres).
 * Les grands skins du créateur de personnage passent en palette de 256 couleurs, pour rester sous la limite
 * d'envoi au serveur ({@link SkinLibrary#MAX_BYTES}).
 */
public final class SkinPng {
    private SkinPng() {}

    /** Au-delà, l'image est ramenée à 256 couleurs. */
    private static final int COMFORT = 24000;

    public static byte[] encode(int[] argb, int width, int height) {
        byte[] exact = width <= 128 ? encodeRgba(argb, width, height) : null;
        return exact != null && exact.length <= COMFORT ? exact : encodePalette(argb, width, height);
    }

    // --- Choix du créateur, rangés dans l'image -------------------------------------------------------

    private static final String LOOK_KEY = "pandoramc-look\0";
    /** Signature (8) et bloc IHDR (25) : les choix se placent juste après. */
    private static final int AFTER_HEADER = 33;

    /** Comme {@link #encode(int[], int, int)}, avec les choix du créateur pour pouvoir modifier le skin plus tard. */
    public static byte[] encode(int[] argb, int width, int height, CharacterLook look) {
        byte[] png = encode(argb, width, height);
        StringBuilder text = new StringBuilder(LOOK_KEY).append(CharacterLook.VERSION).append(look.slim ? ";1;" : ";0;");
        for (int i = 0; i < look.value.length; i++) text.append(i == 0 ? "" : ",").append(look.value[i]);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(out);
            data.write(png, 0, AFTER_HEADER);
            chunk(data, "tEXt", text.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            data.write(png, AFTER_HEADER, png.length - AFTER_HEADER);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Les choix rangés dans l'image, ou null s'il n'y en a pas. */
    public static CharacterLook look(byte[] png) {
        try {
            java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(png);
            int at = 8;
            while (at + 12 <= png.length) {
                int length = in.getInt(at);
                if (length < 0 || length > png.length - at - 12) return null;
                if (in.getInt(at + 4) == 0x74455874) { // tEXt
                    String text = new String(png, at + 8, length, java.nio.charset.StandardCharsets.ISO_8859_1);
                    if (text.startsWith(LOOK_KEY)) {
                        String[] parts = text.substring(LOOK_KEY.length()).split(";");
                        int[] values = Arrays.stream(parts[2].split(",")).mapToInt(Integer::parseInt).toArray();
                        return CharacterLook.of(values, "1".equals(parts[1]));
                    }
                }
                at += 12 + length;
            }
        } catch (RuntimeException e) {
            // Texte abîmé : on fait comme s'il n'y avait pas de choix.
        }
        return null;
    }

    private static byte[] encodeRgba(int[] argb, int width, int height) {
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            byte[] previous = new byte[width * 4];
            byte[] line = new byte[width * 4];
            byte[] filtered = new byte[width * 4];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int c = argb[y * width + x];
                    line[x * 4] = (byte) (c >> 16);
                    line[x * 4 + 1] = (byte) (c >> 8);
                    line[x * 4 + 2] = (byte) c;
                    line[x * 4 + 3] = (byte) (c >>> 24);
                }
                // Filtre « Paeth » sauf sur la première ligne (« Sub ») : bien adapté aux dégradés doux.
                int type = y == 0 ? 1 : 4;
                for (int i = 0; i < line.length; i++) {
                    int a = i >= 4 ? line[i - 4] & 0xFF : 0;
                    int b = previous[i] & 0xFF;
                    int c = i >= 4 ? previous[i - 4] & 0xFF : 0;
                    int predictor = type == 1 ? a : paeth(a, b, c);
                    filtered[i] = (byte) ((line[i] & 0xFF) - predictor);
                }
                raw.write(type);
                raw.write(filtered);
                byte[] swap = previous;
                previous = line;
                line = swap;
            }
            return png(width, height, 6, null, null, raw.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // --- Palette ---------------------------------------------------------------------------------

    /** Image en 256 couleurs : la première est transparente, les autres résument au mieux les pixels opaques. */
    private static byte[] encodePalette(int[] argb, int width, int height) {
        try {
            Map<Integer, Integer> counts = new HashMap<>();
            for (int c : argb) if (c >>> 24 >= 128) counts.merge(c & 0xFFFFFF, 1, Integer::sum);
            int[] palette = palette(counts);
            Map<Integer, Integer> nearest = new HashMap<>();
            byte[] raw = new byte[height * (width + 1)];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int c = argb[y * width + x];
                    int index = c >>> 24 < 128 ? 0
                            : 1 + nearest.computeIfAbsent(c & 0xFFFFFF, rgb -> nearest(palette, rgb));
                    raw[y * (width + 1) + 1 + x] = (byte) index;
                }
            }
            byte[] plte = new byte[3 * (palette.length + 1)];
            for (int i = 0; i < palette.length; i++) {
                plte[3 * i + 3] = (byte) (palette[i] >> 16);
                plte[3 * i + 4] = (byte) (palette[i] >> 8);
                plte[3 * i + 5] = (byte) palette[i];
            }
            return png(width, height, 3, plte, new byte[] {0}, raw);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Coupe médiane : partage le groupe de couleurs le plus étalé jusqu'à 255 groupes, puis prend leur moyenne. */
    private static int[] palette(Map<Integer, Integer> counts) {
        List<int[]> groups = new ArrayList<>();
        groups.add(counts.keySet().stream().mapToInt(Integer::intValue).toArray());
        double[] spread = new double[255];
        int[] axis = new int[255];
        measure(groups.get(0), counts, spread, axis, 0);
        while (groups.size() < 255) {
            int widest = 0;
            for (int g = 1; g < groups.size(); g++) if (spread[g] > spread[widest]) widest = g;
            int[] group = groups.get(widest);
            if (spread[widest] <= 0 || group.length < 2) break;
            int shift = axis[widest];
            int[] sorted = Arrays.stream(group).boxed().sorted((a, b) -> ((a >> shift) & 0xFF) - ((b >> shift) & 0xFF))
                    .mapToInt(Integer::intValue).toArray();
            double mean = 0;
            double total = 0;
            for (int c : sorted) {
                mean += (double) counts.get(c) * ((c >> shift) & 0xFF);
                total += counts.get(c);
            }
            mean /= total;
            int cut = 1;
            while (cut < sorted.length - 1 && ((sorted[cut] >> shift) & 0xFF) <= mean) cut++;
            groups.set(widest, Arrays.copyOfRange(sorted, 0, cut));
            groups.add(Arrays.copyOfRange(sorted, cut, sorted.length));
            measure(groups.get(widest), counts, spread, axis, widest);
            measure(groups.get(groups.size() - 1), counts, spread, axis, groups.size() - 1);
        }
        int[] palette = new int[groups.size()];
        for (int g = 0; g < palette.length; g++) {
            long r = 0;
            long v = 0;
            long b = 0;
            long n = 0;
            for (int c : groups.get(g)) {
                int k = counts.get(c);
                r += (long) k * (c >> 16);
                v += (long) k * ((c >> 8) & 0xFF);
                b += (long) k * (c & 0xFF);
                n += k;
            }
            if (n > 0) palette[g] = (int) (r / n) << 16 | (int) (v / n) << 8 | (int) (b / n);
        }
        return palette;
    }

    /** Étalement d'un groupe (variance pondérée du canal le plus étalé) et décalage de ce canal. */
    private static void measure(int[] group, Map<Integer, Integer> counts, double[] spread, int[] axis, int g) {
        spread[g] = -1;
        for (int shift = 0; shift <= 16; shift += 8) {
            double n = 0;
            double sum = 0;
            double squares = 0;
            for (int c : group) {
                int v = (c >> shift) & 0xFF;
                // Racine : un petit détail (reflet de l'œil, encre) compte presque autant qu'une grande surface.
                double k = Math.sqrt(counts.get(c));
                n += k;
                sum += k * v;
                squares += k * v * v;
            }
            double variance = n == 0 ? 0 : squares - sum * sum / n;
            if (variance > spread[g]) {
                spread[g] = variance;
                axis[g] = shift;
            }
        }
        if (group.length < 2) spread[g] = 0;
    }

    private static int nearest(int[] palette, int rgb) {
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < palette.length; i++) {
            int r = (palette[i] >> 16) - (rgb >> 16);
            int g = ((palette[i] >> 8) & 0xFF) - ((rgb >> 8) & 0xFF);
            int b = (palette[i] & 0xFF) - (rgb & 0xFF);
            int d = 3 * r * r + 4 * g * g + 2 * b * b;
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        return best;
    }

    // --- Fichier ---------------------------------------------------------------------------------

    private static byte[] png(int width, int height, int colorType, byte[] palette, byte[] alpha, byte[] raw)
            throws IOException {
        ByteArrayOutputStream zipped = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(zipped, new Deflater(Deflater.BEST_COMPRESSION))) {
            out.write(raw);
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(png);
        data.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        DataOutputStream h = new DataOutputStream(header);
        h.writeInt(width);
        h.writeInt(height);
        h.writeByte(8);  // 8 bits par canal ou par numéro de couleur
        h.writeByte(colorType);
        h.writeByte(0);
        h.writeByte(0);
        h.writeByte(0);
        chunk(data, "IHDR", header.toByteArray());
        if (palette != null) {
            chunk(data, "PLTE", palette);
            chunk(data, "tRNS", alpha);
        }
        chunk(data, "IDAT", zipped.toByteArray());
        chunk(data, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a);
        int pb = Math.abs(p - b);
        int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) return a;
        return pb <= pc ? b : c;
    }

    private static void chunk(DataOutputStream out, String type, byte[] body) throws IOException {
        byte[] name = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.writeInt(body.length);
        out.write(name);
        out.write(body);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(body);
        out.writeInt((int) crc.getValue());
    }
}
