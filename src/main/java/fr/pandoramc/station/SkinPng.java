package fr.pandoramc.station;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Encodeur PNG compact pour les skins (ARGB → PNG RGBA, compression maximale avec filtres).
 * Les skins HD du créateur de personnage pèsent ainsi une douzaine de Ko, bien sous la limite
 * d'envoi au serveur.
 */
public final class SkinPng {
    private SkinPng() {}

    public static byte[] encode(int[] argb, int width, int height) {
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
            ByteArrayOutputStream zipped = new ByteArrayOutputStream();
            try (DeflaterOutputStream out = new DeflaterOutputStream(zipped, new Deflater(Deflater.BEST_COMPRESSION))) {
                out.write(raw.toByteArray());
            }
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(png);
            data.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
            ByteArrayOutputStream header = new ByteArrayOutputStream();
            DataOutputStream h = new DataOutputStream(header);
            h.writeInt(width);
            h.writeInt(height);
            h.writeByte(8);  // 8 bits par canal
            h.writeByte(6);  // RGBA
            h.writeByte(0);
            h.writeByte(0);
            h.writeByte(0);
            chunk(data, "IHDR", header.toByteArray());
            chunk(data, "IDAT", zipped.toByteArray());
            chunk(data, "IEND", new byte[0]);
            return png.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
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
