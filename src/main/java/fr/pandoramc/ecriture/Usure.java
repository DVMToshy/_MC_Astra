package fr.pandoramc.ecriture;

import java.util.Random;

/**
 * Aspect d'une feuille usée, propre à chaque feuille (graine) et qui s'aggrave à chaque fois qu'on écrit dessus (usure).
 * Papier plus ou moins blanc / jauni, bords qui jaunissent, plis, taches (café, saleté, doigts), coins cornés,
 * déchirures et trou de punaise. Calculé pareil partout (écran, tableau) : couleurs ARGB, alpha 0 = déchiré (pas de papier).
 */
public final class Usure {
    public static final int W = 100, H = 130;   // = Feuille.W, Feuille.H

    private Usure() {}

    /** Niveau d'usure : la plupart des feuilles sont un peu abîmées dès le départ, quelques-unes presque neuves. */
    public static int level(int seed, int usure) {
        Random r = new Random(seed);
        float f = r.nextFloat();
        int base = f < 0.2F ? 0 : f < 0.6F ? 1 : f < 0.88F ? 2 : 3;
        return base + Math.max(0, usure);
    }

    public static int[] paper(int seed, int usure) {
        Random r = new Random(seed * 31L + 7);
        int level = level(seed, usure);
        float tone = r.nextFloat();
        float[] base = {246 - 6 * tone, 243 - 8 * tone, 234 - 16 * tone};
        float[][] rgb = new float[W * H][];
        float[] alpha = new float[W * H];
        float yellowing = 0.18F + 0.07F * Math.min(level, 6) + 0.1F * r.nextFloat();
        int band = 4 + 2 * Math.min(level, 5);
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float n = noise(seed, x / 9F, y / 9F) * 0.6F + noise(seed + 1, x / 3F, y / 3F) * 0.4F;
                float g = (hash(seed, x, y, 3) - 0.5F) * 5;
                float b = (n - 0.5F) * (4 + 2 * Math.min(level, 4)) + g;
                float[] c = {base[0] + b, base[1] + b, base[2] + b};
                int e = Math.min(Math.min(x, y), Math.min(W - 1 - x, H - 1 - y));
                float edge = Math.max(0, 1 - (e + 3 * noise(seed + 2, x / 5F, y / 5F)) / band);
                mix(c, 196, 170, 112, edge * edge * yellowing * 1.6F);
                // jaunissement léger et inégal sur toute la feuille
                mix(c, 220, 200, 150, Math.max(0, noise(seed + 3, x / 22F, y / 22F) - 0.45F) * 0.12F * Math.min(level, 5));
                rgb[y * W + x] = c;
                alpha[y * W + x] = 1;
            }
        }

        // Plis : la feuille a été pliée en deux ou en trois.
        if (level >= 1 && r.nextFloat() < 0.6F) {
            int fy = r.nextBoolean() ? H / 2 : H / 3 + r.nextInt(3) - 1;
            fold(rgb, seed, fy, true, 0.6F + 0.15F * level);
            if (r.nextFloat() < 0.35F) fold(rgb, seed + 5, W / 2 + r.nextInt(3) - 1, false, 0.5F + 0.15F * level);
        } else {
            r.nextFloat();
        }

        // Taches, révélées petit à petit avec l'usure (toujours les mêmes pour une feuille donnée).
        int stains = Math.round(level * 1.4F);
        for (int i = 0; i < 12; i++) {
            int type = r.nextInt(5);
            float cx = 6 + r.nextFloat() * (W - 12), cy = 6 + r.nextFloat() * (H - 12);
            float size = r.nextFloat(), ang = r.nextFloat() * 6.283F, strength = 0.6F + 0.4F * r.nextFloat();
            int k = r.nextInt(1 << 20);
            if (i >= stains) continue;
            switch (type) {
                case 0 -> ring(rgb, k, cx, cy, 6 + 7 * size, strength);
                case 1, 2 -> blob(rgb, k, cx, cy, 3 + 6 * size, strength);
                case 3 -> smear(rgb, k, cx, cy, 5 + 6 * size, ang, strength);
                default -> drops(rgb, k, cx, cy, strength);
            }
        }

        // Coin corné, coin déchiré, petites encoches sur les bords, trou de punaise.
        int corner = r.nextInt(4);
        boolean dogEar = level >= 1 && r.nextFloat() < 0.45F;
        int earSize = 5 + r.nextInt(5);
        boolean torn = level >= 2 && r.nextFloat() < 0.6F;
        int tornCorner = (corner + 1 + r.nextInt(3)) % 4;
        float ta = 9 + r.nextFloat() * 14, tb = 7 + r.nextFloat() * 12;
        int notches = level >= 1 ? r.nextInt(1 + Math.min(level, 4)) : 0;
        int[][] notch = new int[notches][];
        for (int i = 0; i < notches; i++) notch[i] = new int[] {r.nextInt(4), 8 + r.nextInt(80), 2 + r.nextInt(3)};
        boolean pin = r.nextFloat() < 0.35F + 0.1F * level;
        int pinX = W / 2 + r.nextInt(9) - 4, pinY = 3 + r.nextInt(2);

        if (dogEar) dogEar(rgb, alpha, corner, earSize);
        if (torn) tear(rgb, alpha, seed, tornCorner, ta, tb);
        for (int[] n : notch) notch(rgb, alpha, seed, n[0], n[1], n[2]);
        if (pin) {
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int i = (pinY + dy) * W + pinX + dx;
                if (alpha[i] > 0) mix(rgb[i], 150, 135, 105, 0.35F);
            }
            alpha[pinY * W + pinX] = 0;
        }

        int[] out = new int[W * H];
        for (int i = 0; i < out.length; i++) {
            float[] c = rgb[i];
            int a = alpha[i] > 0 ? 255 : 0;
            out[i] = a << 24 | clamp(c[0]) << 16 | clamp(c[1]) << 8 | clamp(c[2]);
        }
        return out;
    }

    /**
     * Papier + encre : le crayon est un peu irrégulier et bave autour des traits (plus la feuille a servi, plus il bave),
     * l'encre du stylo marque bien et diffuse à peine. Rien sur les parties déchirées.
     */
    public static int[] compose(int[] paper, byte[] ink, int seed, int usure) {
        int level = level(seed, usure);
        float smudge = 0.12F + 0.05F * Math.min(level, 6);
        float[][] rgb = new float[W * H][];
        for (int i = 0; i < rgb.length; i++) {
            int c = paper[i];
            rgb[i] = new float[] {(c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF};
        }
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                byte v = ink[y * W + x];
                if (v == Feuille.VIDE) continue;
                if (v == Feuille.CRAYON) {
                    // traînées de graphite (la main glisse vers le bas / la droite)
                    for (int k = 0; k < 3; k++) {
                        int dx = (int) (hash(seed, x, y, 40 + k) * 4) - 1, dy = (int) (hash(seed, x, y, 50 + k) * 4) - 1;
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= W || ny >= H || ink[ny * W + nx] != Feuille.VIDE) continue;
                        if (hash(seed, nx, ny, 60 + k) < smudge) mix(rgb[ny * W + nx], 96, 97, 104, 0.22F);
                    }
                } else if (hash(seed, x, y, 70) < 0.25F) {
                    int nx = x + (hash(seed, x, y, 71) < 0.5F ? -1 : 1), ny = y + (hash(seed, x, y, 72) < 0.5F ? -1 : 1);
                    if (nx >= 0 && ny >= 0 && nx < W && ny < H && ink[ny * W + nx] == Feuille.VIDE) mix(rgb[ny * W + nx], 60, 80, 150, 0.12F);
                }
            }
        }
        int[] out = new int[W * H];
        for (int i = 0; i < out.length; i++) {
            if ((paper[i] >>> 24) == 0) continue;
            float[] c = rgb[i];
            byte v = ink[i];
            int x = i % W, y = i / W;
            if (v == Feuille.CRAYON) mix(c, 78, 79, 86, 0.72F + 0.22F * hash(seed, x, y, 80));
            else if (v == Feuille.STYLO) mix(c, 31, 58, 143, 0.88F + 0.1F * hash(seed, x, y, 81));
            out[i] = 0xFF000000 | clamp(c[0]) << 16 | clamp(c[1]) << 8 | clamp(c[2]);
        }
        return out;
    }

    // ---- morceaux ----

    private static void fold(float[][] rgb, int seed, int at, boolean horizontal, float k) {
        int len = horizontal ? W : H;
        for (int t = 0; t < len; t++) {
            int off = Math.round((noise(seed + 9, t / 14F, 0) - 0.5F) * 2);
            int p = at + off;
            int line = horizontal ? p * W + t : t * W + p;
            int light = horizontal ? (p - 1) * W + t : t * W + p - 1;
            int shade = horizontal ? (p + 1) * W + t : t * W + p + 1;
            if (p < 1 || p >= (horizontal ? H : W) - 1) continue;
            float j = 0.7F + 0.3F * hash(seed, t, at, 11);
            add(rgb[line], -16 * k * j);
            add(rgb[light], 7 * k * j);
            add(rgb[shade], -5 * k * j);
        }
    }

    /** Rond de tasse de café : anneau brun, ouvert par endroits, intérieur à peine teinté. */
    private static void ring(float[][] rgb, int k, float cx, float cy, float rad, float s) {
        for (int y = (int) (cy - rad - 3); y <= cy + rad + 3; y++) {
            for (int x = (int) (cx - rad - 3); x <= cx + rad + 3; x++) {
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                float d = (float) Math.hypot(x - cx, y - cy);
                float a = (float) Math.atan2(y - cy, x - cx);
                float open = noise(k, (a + 4) * 1.3F, 0);
                float ringA = Math.max(0, 1 - Math.abs(d - rad) / 1.3F) * Math.max(0, open - 0.25F) * 0.55F;
                float inner = d < rad ? 0.07F * noise(k + 1, x / 4F, y / 4F) : 0;
                mix(rgb[y * W + x], 128, 84, 40, (ringA + inner) * s);
            }
        }
    }

    /** Tache de saleté / graisse. */
    private static void blob(float[][] rgb, int k, float cx, float cy, float rad, float s) {
        for (int y = (int) (cy - rad * 1.5F); y <= cy + rad * 1.5F; y++) {
            for (int x = (int) (cx - rad * 1.5F); x <= cx + rad * 1.5F; x++) {
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                float d = (float) Math.hypot(x - cx, y - cy) / rad + (noise(k, x / 3F, y / 3F) - 0.5F) * 0.8F;
                if (d >= 1) continue;
                float a = (float) Math.pow(1 - d, 1.3) * 0.32F * (0.6F + 0.4F * hash(k, x, y, 1));
                mix(rgb[y * W + x], 104, 92, 70, a * s);
            }
        }
    }

    /** Trace de doigt sale qui a glissé. */
    private static void smear(float[][] rgb, int k, float cx, float cy, float len, float ang, float s) {
        float ca = (float) Math.cos(ang), sa = (float) Math.sin(ang);
        int rr = (int) len + 3;
        for (int y = (int) cy - rr; y <= cy + rr; y++) {
            for (int x = (int) cx - rr; x <= cx + rr; x++) {
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                float u = (x - cx) * ca + (y - cy) * sa, v = -(x - cx) * sa + (y - cy) * ca;
                float d = (u * u) / (len * len) + (v * v) / 6.5F;
                if (d >= 1) continue;
                float ridge = 0.6F + 0.4F * (float) Math.sin(v * 2.4F + u * 0.3F);
                mix(rgb[y * W + x], 78, 76, 76, (1 - d) * 0.22F * ridge * s);
            }
        }
    }

    /** Quelques gouttes (café, eau sale). */
    private static void drops(float[][] rgb, int k, float cx, float cy, float s) {
        Random r = new Random(k);
        int n = 3 + r.nextInt(5);
        for (int i = 0; i < n; i++) {
            float x0 = cx + (r.nextFloat() - 0.5F) * 16, y0 = cy + (r.nextFloat() - 0.5F) * 16, rad = 0.6F + r.nextFloat() * 1.3F;
            for (int y = (int) (y0 - 2); y <= y0 + 2; y++) for (int x = (int) (x0 - 2); x <= x0 + 2; x++) {
                if (x < 0 || y < 0 || x >= W || y >= H) continue;
                float d = (float) Math.hypot(x - x0, y - y0);
                if (d <= rad) mix(rgb[y * W + x], 120, 82, 44, (d > rad - 0.8F ? 0.42F : 0.25F) * s);
            }
        }
    }

    /** Coordonnées (u, v) depuis un coin : 0 haut-gauche, 1 haut-droit, 2 bas-droit, 3 bas-gauche. */
    private static int[] fromCorner(int corner, int x, int y) {
        return switch (corner) {
            case 1 -> new int[] {W - 1 - x, y};
            case 2 -> new int[] {W - 1 - x, H - 1 - y};
            case 3 -> new int[] {x, H - 1 - y};
            default -> new int[] {x, y};
        };
    }

    /** Coin corné : le coin est replié sur la feuille (on voit le dos du papier, avec une petite ombre). */
    private static void dogEar(float[][] rgb, float[] alpha, int corner, int s) {
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int[] uv = fromCorner(corner, x, y);
            int u = uv[0], v = uv[1], i = y * W + x;
            if (u + v < s) alpha[i] = 0;
            else if (u <= s && v <= s) {
                mix(rgb[i], 212, 205, 188, 0.55F);
                if (u + v <= s + 1) add(rgb[i], -22);
                else if (u == s || v == s) add(rgb[i], -14);
            } else if ((u == s + 1 && v <= s) || (v == s + 1 && u <= s)) {
                add(rgb[i], -10);                          // ombre du rabat sur la feuille
            }
        }
    }

    /** Coin arraché : bord en dents de scie, fibres claires sur la cassure. */
    private static void tear(float[][] rgb, float[] alpha, int seed, int corner, float a, float b) {
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int[] uv = fromCorner(corner, x, y);
            float t = uv[0] / a + uv[1] / b;
            float jag = (hash(seed, uv[0] - uv[1], 0, 21) - 0.5F) * 0.35F + (noise(seed + 21, (uv[0] - uv[1]) / 3F, 0) - 0.5F) * 0.3F;
            int i = y * W + x;
            if (t < 1 + jag) alpha[i] = 0;
            else if (t < 1.18F + jag) mix(rgb[i], 252, 250, 244, 0.7F);
        }
    }

    /** Petite encoche arrachée sur un bord (0 haut, 1 droite, 2 bas, 3 gauche ; pos = où le long du bord). */
    private static void notch(float[][] rgb, float[] alpha, int seed, int side, int pos, int depth) {
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int along, in;
            switch (side) {
                case 1 -> { along = y; in = W - 1 - x; }
                case 2 -> { along = x; in = H - 1 - y; }
                case 3 -> { along = y; in = x; }
                default -> { along = x; in = y; }
            }
            int max = side % 2 == 0 ? W : H;
            int p = pos % (max - 12) + 6;
            float d = Math.abs(along - p) / (depth * 1.6F) + in / (float) depth;
            d += (hash(seed, along, side, 31) - 0.5F) * 0.5F;
            int i = y * W + x;
            if (d < 1) alpha[i] = 0;
            else if (d < 1.3F) mix(rgb[i], 252, 250, 244, 0.6F);
        }
    }

    // ---- outils ----

    private static void mix(float[] c, float r, float g, float b, float t) {
        if (t <= 0) return;
        t = Math.min(1, t);
        c[0] += (r - c[0]) * t;
        c[1] += (g - c[1]) * t;
        c[2] += (b - c[2]) * t;
    }

    private static void add(float[] c, float v) {
        c[0] += v;
        c[1] += v;
        c[2] += v;
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    public static float hash(int seed, int x, int y, int k) {
        int h = seed * 0x27d4eb2d ^ x * 0x165667b1 ^ y * 0x5bd1e995 ^ k * 0x2f9be6cd;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    /** Bruit doux (valeur interpolée), 0..1. */
    public static float noise(int seed, float x, float y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        float a = hash(seed, ix, iy, 0), b = hash(seed, ix + 1, iy, 0), c = hash(seed, ix, iy + 1, 0), d = hash(seed, ix + 1, iy + 1, 0);
        return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
    }
}
