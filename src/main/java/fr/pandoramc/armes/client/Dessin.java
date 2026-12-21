package fr.pandoramc.armes.client;

import java.util.List;

/**
 * Dessin technique d'une arme, comme sur un plan d'atelier : à partir des faces de son modèle 3D, vues de profil, on ne
 * garde que les traits (contour épais, arêtes et séparations entre les pièces plus fines), sans les traits cachés.
 */
final class Dessin {
    /** Une face (4 sommets x, y, z, déjà dans la vue de profil ; z plus grand = plus près) et sa pièce. */
    record Face(float[] v, int part) {
    }

    /**
     * L'image (0xAARRGGBB, traits blancs sur fond transparent) et, par pièce, le point visible où accrocher son numéro
     * en pixels de l'image (null si la pièce est cachée).
     */
    record Image(int w, int h, int[] argb, float[][] anchors) {
    }

    private Dessin() {
    }

    /** {@code trait} = épaisseur d'une arête en pixels (le contour est deux fois plus épais). */
    static Image trace(List<Face> faces, int parts, int w, int h, int trait) {
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (Face f : faces) for (int i = 0; i < 12; i += 3) {
            x0 = Math.min(x0, f.v()[i]);
            x1 = Math.max(x1, f.v()[i]);
            y0 = Math.min(y0, f.v()[i + 1]);
            y1 = Math.max(y1, f.v()[i + 1]);
        }
        if (faces.isEmpty() || x1 <= x0 || y1 <= y0) return null;
        float margin = trait * 2 + 2;
        float k = Math.min((w - margin * 2) / (x1 - x0), (h - margin * 2) / (y1 - y0));
        float ox = w / 2F - k * (x0 + x1) / 2, oy = h / 2F - k * (y0 + y1) / 2;

        // quelle face est visible à chaque pixel
        int[] seen = new int[w * h];
        float[] depth = new float[w * h];
        java.util.Arrays.fill(seen, -1);
        java.util.Arrays.fill(depth, -Float.MAX_VALUE);
        float[][] normals = new float[faces.size()][];
        for (int i = 0; i < faces.size(); i++) {
            float[] v = faces.get(i).v(), p = new float[12];
            for (int j = 0; j < 12; j += 3) {
                p[j] = v[j] * k + ox;
                p[j + 1] = v[j + 1] * k + oy;
                p[j + 2] = v[j + 2] * k;
            }
            normals[i] = normal(p);
            if (Math.abs(normals[i][2]) < 1e-3F) continue; // vue par la tranche
            fill(p, 0, 3, 6, i, w, h, seen, depth);
            fill(p, 0, 6, 9, i, w, h, seen, depth);
        }

        // petites fentes entre deux faces : on les bouche, sinon elles font des points blancs
        int[] whole = seen.clone();
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            int o = y * w + x;
            if (seen[o] >= 0) continue;
            int from = seen[o - 1] >= 0 && seen[o + 1] >= 0 ? o - 1 : seen[o - w] >= 0 && seen[o + w] >= 0 ? o - w : -1;
            if (from < 0) continue;
            whole[o] = seen[from];
            depth[o] = depth[from];
        }
        seen = whole;

        // 1 = arête, 2 = contour ou séparation entre deux pièces
        byte[] edge = new byte[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int a = y * w + x;
            if (x + 1 < w) mark(a, a + 1, 1, 0, seen, depth, normals, faces, edge);
            if (y + 1 < h) mark(a, a + w, 0, 1, seen, depth, normals, faces, edge);
        }
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            if (seen[i] < 0) continue;
            // voile très léger, un peu plus clair pour les faces tournées vers le haut
            float light = -normals[seen[i]][1] * Math.signum(normals[seen[i]][2]);
            out[i] = (Math.round(20 + 14 * light) << 24) | 0xFFFFFF;
        }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int e = edge[y * w + x];
            if (e == 0) continue;
            int size = e == 2 ? trait * 2 : trait, from = -(size - 1) / 2, alpha = e == 2 ? 0xF4 : 0xA0;
            for (int dy = from; dy < from + size; dy++) for (int dx = from; dx < from + size; dx++) {
                int xx = x + dx, yy = y + dy;
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                int o = yy * w + xx;
                if ((out[o] >>> 24) < alpha) out[o] = (alpha << 24) | 0xFFFFFF;
            }
        }
        // encre passée : plus pâle par plaques, avec des manques le long des traits
        float cell = Math.max(3, trait * 2.5F);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int o = y * w + x, al = out[o] >>> 24;
            if (al == 0) continue;
            float pale = 0.62F + 0.38F * Math.min(1, 1.5F * noise(x / (cell * 14), y / (cell * 14), 3));
            float gap = noise(x / cell, y / cell, 7) * 0.65F + noise(x / (cell * 5), y / (cell * 5), 11) * 0.35F;
            float worn = gap < 0.27F ? 0.12F : gap < 0.36F ? 0.55F : 1;
            out[o] = (Math.round(al * pale * worn) << 24) | 0xFFFFFF;
        }
        return new Image(w, h, out, anchors(faces, parts, w, h, seen));
    }

    private static float hash(int x, int y, int seed) {
        int v = x * 374761393 + y * 668265263 + seed * 974634777;
        v = (v ^ (v >>> 13)) * 1274126177;
        return ((v ^ (v >>> 16)) & 0xFFFF) / 65535F;
    }

    /** Bruit doux entre 0 et 1, toujours le même au même endroit. */
    private static float noise(float x, float y, int seed) {
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        float u = x - i, v = y - j;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        float a = hash(i, j, seed) * (1 - u) + hash(i + 1, j, seed) * u;
        float b = hash(i, j + 1, seed) * (1 - u) + hash(i + 1, j + 1, seed) * u;
        return a * (1 - v) + b * v;
    }

    private static float[] normal(float[] p) {
        // diagonales : reste juste même si deux sommets sont confondus
        float ax = p[6] - p[0], ay = p[7] - p[1], az = p[8] - p[2], bx = p[9] - p[3], by = p[10] - p[4], bz = p[11] - p[5];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        return l < 1e-6F ? new float[]{0, 0, 0} : new float[]{nx / l, ny / l, nz / l};
    }

    private static void fill(float[] p, int a, int b, int c, int id, int w, int h, int[] seen, float[] depth) {
        float ax = p[a], ay = p[a + 1], bx = p[b], by = p[b + 1], cx = p[c], cy = p[c + 1];
        float area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        if (Math.abs(area) < 1e-6F) return;
        int minX = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx)))), maxX = Math.min(w - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx))));
        int minY = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy)))), maxY = Math.min(h - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy))));
        for (int y = minY; y <= maxY; y++) for (int x = minX; x <= maxX; x++) {
            float px = x + 0.5F, py = y + 0.5F;
            float u = ((bx - px) * (cy - py) - (by - py) * (cx - px)) / area;
            float v = ((cx - px) * (ay - py) - (cy - py) * (ax - px)) / area;
            float t = 1 - u - v;
            if (u < 0 || v < 0 || t < 0) continue;
            float z = u * p[a + 2] + v * p[b + 2] + t * p[c + 2];
            int o = y * w + x;
            // à égalité (faces superposées), la première gagne : pas de trait parasite
            if (z > depth[o] + 0.05F) {
                depth[o] = z;
                seen[o] = id;
            }
        }
    }

    private static void mark(int a, int b, int dx, int dy, int[] seen, float[] depth, float[][] normals, List<Face> faces, byte[] edge) {
        int fa = seen[a], fb = seen[b];
        if (fa == fb) return;
        int level;
        if (fa < 0 || fb < 0 || faces.get(fa).part() != faces.get(fb).part()) level = 2;
        else {
            float[] n = normals[fa], m = normals[fb];
            float dot = Math.abs(n[0] * m[0] + n[1] * m[1] + n[2] * m[2]);
            // marche : l'écart de profondeur ne suit pas la pente de la face
            float step = Math.abs(depth[b] - depth[a] + (n[0] * dx + n[1] * dy) / n[2]);
            if (dot > 0.94F && step < 1.2F) return;
            level = 1;
        }
        // sur le pixel le plus proche de nous (ou celui de l'arme pour le contour)
        int at = fa < 0 ? b : fb < 0 ? a : depth[a] >= depth[b] ? a : b;
        edge[at] = (byte) Math.max(edge[at], level);
    }

    /** Pour chaque pièce : son pixel visible le plus proche du milieu de ce qu'on en voit. */
    private static float[][] anchors(List<Face> faces, int parts, int w, int h, int[] seen) {
        double[] sx = new double[parts], sy = new double[parts], best = new double[parts];
        int[] n = new int[parts];
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] < 0) continue;
            int p = faces.get(seen[i]).part();
            if (p < 0 || p >= parts) continue;
            sx[p] += i % w;
            sy[p] += i / w;
            n[p]++;
        }
        float[][] out = new float[parts][];
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] < 0) continue;
            int p = faces.get(seen[i]).part();
            if (p < 0 || p >= parts) continue;
            double d = Math.hypot(i % w - sx[p] / n[p], i / w - sy[p] / n[p]);
            if (out[p] == null || d < best[p]) {
                best[p] = d;
                out[p] = new float[]{i % w, i / w};
            }
        }
        return out;
    }
}
