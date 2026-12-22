package fr.pandoramc.station;

/**
 * Finition d'un skin du créateur de personnage : à partir des couches peintes par {@link CharacterLook}
 * (2 pixels par pixel classique), fabrique l'image finale deux fois plus fine (256 × 256). Le modelé est lissé, la
 * peau prend des rougeurs, les mains et les pieds sont détaillés, et les traits du visage, les mèches de cheveux et
 * les tatouages sont dessinés directement dans la grande image.
 */
final class SkinFinish {
    /** Pixels de l'image finale par pixel classique. */
    static final int K = 4;
    static final int RES = 64 * K;
    private static final int SRC = CharacterLook.PAINT_RES;

    /** Position (pixels classiques) des quatre côtés d'un pavé, dans l'ordre droite, devant, gauche, dos, haut, bas. */
    private static final int RIGHT = 0, FRONT = 1, LEFT = 2, BACK = 3, TOP = 4, BOTTOM = 5;

    private record Part(int u, int v, int w, int h, int d) {
        int[] rect(int face) {
            int[] r = switch (face) {
                case RIGHT -> new int[] {u, v + d, d, h};
                case FRONT -> new int[] {u + d, v + d, w, h};
                case LEFT -> new int[] {u + d + w, v + d, d, h};
                case BACK -> new int[] {u + d + w + d, v + d, w, h};
                case TOP -> new int[] {u + d, v, w, d};
                default -> new int[] {u + d + w, v, w, d};
            };
            return new int[] {r[0] * K, r[1] * K, r[2] * K, r[3] * K};
        }
    }

    private static final Part HEAD = new Part(0, 0, 8, 8, 8);
    private static final Part HAT = new Part(32, 0, 8, 8, 8);
    private static final Part BODY = new Part(16, 16, 8, 12, 4);
    private static final Part JACKET = new Part(16, 32, 8, 12, 4);
    private static final Part RIGHT_LEG = new Part(0, 16, 4, 12, 4);
    private static final Part LEFT_LEG = new Part(16, 48, 4, 12, 4);

    /** Les couches peintes par {@link CharacterLook} : peau, peau marquée, vêtements, cheveux, et leurs masques. */
    record Layers(int[] skin, int[] marked, int[] dressed, boolean[] cloth, int[] haired, boolean[] hair,
            int skinColor, int light, int deep, int[] hairTones, boolean curly) {}

    private final CharacterLook look;
    private final Layers in;
    private final Part rightArm;
    private final Part leftArm;
    private final int[] px = new int[RES * RES];
    private final boolean[] hairDone = new boolean[RES * RES];
    /** Part de chaque pixel couverte par un tatouage, un poil ou un cheveu (0 à 1). */
    final float[] cover = new float[RES * RES];
    private final int flush;
    private final boolean top;

    SkinFinish(CharacterLook look, Layers in, boolean top) {
        this.look = look;
        this.in = in;
        this.top = top;
        int a = look.slim ? 3 : 4;
        rightArm = new Part(40, 16, a, 12, 4);
        leftArm = new Part(32, 48, a, 12, 4);
        float dark = 1F - luminance(in.skinColor);
        flush = mix(in.skinColor, dark > 0.6F ? 0xFF7A2A20 : 0xFFD2443E, 0.62F);
    }

    int[] paint() {
        for (Part p : new Part[] {HEAD, BODY, rightArm, leftArm, RIGHT_LEG, LEFT_LEG}) skin(p);
        head();
        torso();
        arm(rightArm, true);
        arm(leftArm, false);
        leg(RIGHT_LEG, true);
        leg(LEFT_LEG, false);
        marks();
        nose();
        makeup();
        eyes();
        brows();
        mouth();
        tattoos();
        clothes();
        hair();
        return px;
    }

    // --- Outils -----------------------------------------------------------------------------------

    private static int index(Part p, int face, int x, int y) {
        int[] r = p.rect(face);
        if (x < 0 || y < 0 || x >= r[2] || y >= r[3]) return -1;
        return (r[1] + y) * RES + r[0] + x;
    }

    private void blend(Part p, int face, int x, int y, int color, float a) {
        int i = index(p, face, x, y);
        if (i < 0 || a <= 0) return;
        px[i] = mix(px[i], color, Math.min(1F, a));
    }

    /** Lumière (positif) ou ombre (négatif) sur la peau. */
    private void tone(Part p, int face, int x, int y, float amount) {
        blend(p, face, x, y, amount > 0 ? in.light : in.deep, Math.abs(amount));
    }

    /** Tache douce de couleur en ellipse. */
    private void soft(Part p, int face, float cx, float cy, float rx, float ry, int color, float a) {
        for (int y = (int) (cy - ry); y <= cy + ry; y++) {
            for (int x = (int) (cx - rx); x <= cx + rx; x++) {
                float d = sq((x + 0.5F - cx) / rx) + sq((y + 0.5F - cy) / ry);
                if (d < 1) blend(p, face, x, y, color, a * (1 - d) * (1 - d * 0.5F));
            }
        }
    }

    private void light(Part p, int face, float cx, float cy, float rx, float ry, float amount) {
        soft(p, face, cx, cy, rx, ry, amount > 0 ? in.light : in.deep, Math.abs(amount));
    }

    private static float sq(float v) {
        return v * v;
    }

    private static float luminance(int c) {
        return (0.3F * ((c >> 16) & 0xFF) + 0.59F * ((c >> 8) & 0xFF) + 0.11F * (c & 0xFF)) / 255F;
    }

    private static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int l = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return 0xFF000000 | r << 16 | g << 8 | l;
    }

    private static int shade(int c, float f) {
        int r = Math.min(255, Math.round(((c >> 16) & 0xFF) * f));
        int g = Math.min(255, Math.round(((c >> 8) & 0xFF) * f));
        int b = Math.min(255, Math.round((c & 0xFF) * f));
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static float noise(int x, int y, int seed) {
        int n = x * 374761393 + y * 668265263 + seed * 1442695041;
        n = (n ^ (n >>> 13)) * 1274126177;
        n ^= n >>> 16;
        return ((n & 0xFFFF) / 32767.5F) - 1F;
    }

    private static float smooth(float x, float y, int seed) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        float tx = x - ix;
        float ty = y - iy;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        float a = noise(ix, iy, seed) * (1 - tx) + noise(ix + 1, iy, seed) * tx;
        float b = noise(ix, iy + 1, seed) * (1 - tx) + noise(ix + 1, iy + 1, seed) * tx;
        return a * (1 - ty) + b * ty;
    }

    /** Couleur d'une couche 128 × 128 lissée entre pixels voisins, sans sortir de la face. */
    private static int smoothSample(int[] src, int[] r, int x, int y) {
        float fx = (x + 0.5F) / 2F - 0.5F;
        float fy = (y + 0.5F) / 2F - 0.5F;
        int ix = (int) Math.floor(fx);
        int iy = (int) Math.floor(fy);
        int w = r[2] / 2;
        int h = r[3] / 2;
        int x0 = Math.clamp(ix, 0, w - 1);
        int x1 = Math.clamp(ix + 1, 0, w - 1);
        int y0 = Math.clamp(iy, 0, h - 1);
        int y1 = Math.clamp(iy + 1, 0, h - 1);
        int o = r[1] / 2 * SRC + r[0] / 2;
        int a = mix(src[o + y0 * SRC + x0], src[o + y0 * SRC + x1], fx - ix);
        int b = mix(src[o + y1 * SRC + x0], src[o + y1 * SRC + x1], fx - ix);
        return mix(a, b, fy - iy);
    }

    /** Agrandit un masque en arrondissant les marches d'escalier. */
    private static boolean edge(boolean[] m, int[] r, int x, int y) {
        int w = r[2] / 2;
        int h = r[3] / 2;
        int sx = x / 2;
        int sy = y / 2;
        int o = r[1] / 2 * SRC + r[0] / 2;
        boolean v = m[o + sy * SRC + sx];
        int nx = sx + (x % 2 == 0 ? -1 : 1);
        int ny = sy + (y % 2 == 0 ? -1 : 1);
        int px = sx * 2 - nx;
        int py = sy * 2 - ny;
        if (nx < 0 || ny < 0 || nx >= w || ny >= h) return v;
        boolean a = m[o + sy * SRC + nx];
        boolean b = m[o + ny * SRC + sx];
        if (a != b || a == v) return v;
        boolean c = px < 0 || px >= w ? v : m[o + sy * SRC + px];
        boolean d = py < 0 || py >= h ? v : m[o + py * SRC + sx];
        return c == v && d == v ? a : v;
    }

    // --- Peau ---------------------------------------------------------------------------------------

    private void skin(Part p) {
        for (int f = 0; f < 6; f++) {
            int[] r = p.rect(f);
            for (int y = 0; y < r[3]; y++) {
                for (int x = 0; x < r[2]; x++) {
                    int c = smoothSample(in.skin, r, x, y);
                    if (p == HEAD && f == FRONT) c = accent(c); // forme du visage plus lisible
                    float n = 0.012F * noise(x, y, p.u + f * 7) + 0.022F * smooth(x / 5F, y / 5F, p.v + f * 13);
                    px[(r[1] + y) * RES + r[0] + x] = shade(c, 1F + n);
                }
            }
        }
    }

    /** Accentue l'écart avec la teinte de base. */
    private int accent(int c) {
        int out = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) {
            int base = (in.skinColor >> s) & 0xFF;
            out |= Math.clamp(base + Math.round((((c >> s) & 0xFF) - base) * 1.7F), 0, 255) << s;
        }
        return out;
    }

    private void head() {
        // Rougeurs : joues, nez, oreilles, menton ; front et arête éclairés.
        soft(HEAD, FRONT, 7, 20, 5.5F, 4, flush, 0.26F);
        soft(HEAD, FRONT, 25, 20, 5.5F, 4, flush, 0.26F);
        soft(HEAD, FRONT, 16, 19, 4, 3, flush, 0.2F);
        soft(HEAD, FRONT, 16, 29, 4, 2.5F, flush, 0.1F);
        light(HEAD, FRONT, 16, 6, 11, 5, 0.28F);
        light(HEAD, FRONT, 6, 18, 4, 1.6F, 0.2F);
        light(HEAD, FRONT, 26, 18, 4, 1.6F, 0.2F);
        light(HEAD, FRONT, 16, 27.6F, 4, 1.4F, -0.2F);
        light(HEAD, FRONT, 16, 29.6F, 3.4F, 1.6F, 0.22F);
        // Orbites.
        light(HEAD, FRONT, 9, 12, 6.5F, 3.6F, -0.22F);
        light(HEAD, FRONT, 23, 12, 6.5F, 3.6F, -0.22F);
        for (int f : new int[] {RIGHT, LEFT}) {
            boolean right = f == RIGHT;
            int e = right ? 12 : 16; // colonne gauche de l'oreille
            for (int y = 0; y < EAR.length; y++) {
                for (int x = 0; x < 6; x++) {
                    char c = EAR[y].charAt(right ? x : 5 - x);
                    int tx = e + x - (right ? 1 : 1);
                    int ty = 14 + y;
                    switch (c) {
                        case '+' -> blend(HEAD, f, tx, ty, in.light, 0.3F);
                        case 'r' -> blend(HEAD, f, tx, ty, flush, 0.3F);
                        case '-' -> blend(HEAD, f, tx, ty, in.deep, 0.3F);
                        case '#' -> blend(HEAD, f, tx, ty, in.deep, 0.62F);
                        default -> { }
                    }
                }
            }
            soft(HEAD, f, right ? 28 : 4, 21, 6, 5, flush, 0.12F);
            for (int x = 0; x < 32; x++) for (int y = 28; y < 32; y++) tone(HEAD, f, x, y, -0.05F * (y - 27));
        }
    }

    /** Oreille droite (l'arrière de la tête à gauche). */
    private static final String[] EAR = {
            ".-++-.",
            "-+rr+.",
            "-+##r-",
            "-+#-r-",
            "-+r#r-",
            "-rr#r.",
            ".-r#-.",
            ".-rr-.",
            "..--.."};

    private void torso() {
        // Cou dans l'ombre de la tête, clavicules, rougeur du haut de la poitrine.
        for (int f : new int[] {FRONT, BACK}) {
            for (int x = 6; x < 26; x++) {
                float side = 1F - sq((x - 15.5F) / 10.5F);
                for (int y = 0; y < 4; y++) tone(BODY, f, x, y, -0.3F * side * (1F - y / 4F));
            }
        }
        soft(BODY, FRONT, 16, 7, 9, 5, flush, 0.12F);
        for (int i = 0; i < 11; i++) {
            for (int x : new int[] {4 + i, 27 - i}) {
                float y = 4.6F + i * 0.22F;
                light(BODY, FRONT, x + 0.5F, y, 1.6F, 1.3F, 0.16F);
                light(BODY, FRONT, x + 0.5F, y + 1.5F, 1.6F, 1.3F, -0.13F);
            }
        }
        light(BODY, FRONT, 16, 7, 1.6F, 2.4F, -0.24F);
        if (!top) {
            int nipple = mix(in.skinColor, mix(flush, in.deep, 0.5F), 0.6F);
            for (int cx : new int[] {8, 23}) {
                soft(BODY, FRONT, cx + 0.5F, 16.5F, 2.2F, 1.8F, nipple, 0.75F);
                blend(BODY, FRONT, cx, 16, nipple, 0.5F);
            }
        }
        // Bords du torse arrondis.
        for (int f : new int[] {FRONT, BACK}) {
            for (int y = 0; y < 48; y++) {
                for (int i = 0; i < 4; i++) {
                    float a = -0.09F * (4 - i) / 2F;
                    tone(BODY, f, i, y, a);
                    tone(BODY, f, 31 - i, y, a);
                }
            }
        }
        for (int f : new int[] {RIGHT, LEFT}) for (int y = 0; y < 48; y++) for (int x = 0; x < 16; x++) {
            tone(BODY, f, x, y, -0.16F * sq((x - 7.5F) / 8F) - (y < 12 ? 0.02F * (12 - y) : 0));
        }
    }

    /** Arrondit un membre : bords plus sombres, milieu éclairé. */
    private void round(Part p) {
        for (int f = 0; f < 4; f++) {
            int[] r = p.rect(f);
            float half = r[2] / 2F;
            for (int y = 0; y < r[3]; y++) for (int x = 0; x < r[2]; x++) {
                float t = (x + 0.5F - half) / half;
                tone(p, f, x, y, 0.1F - 0.24F * t * t);
            }
        }
    }

    private void arm(Part p, boolean right) {
        round(p);
        int outer = right ? RIGHT : LEFT;
        int inner = right ? LEFT : RIGHT;
        for (int f = 0; f < 4; f++) {
            int w = p.rect(f)[2];
            float c = w / 2F;
            soft(p, f, c, 4, c + 2, 6, flush, 0.13F);              // épaule
            light(p, f, c, 5, c * 0.8F, 5, 0.16F);
            light(p, f, c, 12, c * 1.1F, 2.2F, -0.1F);             // creux sous le deltoïde
            light(p, f, c, 17, c * 0.7F, 5, f == FRONT ? 0.16F : 0.08F);
            light(p, f, c, 30, c * 0.8F, 6, 0.12F);                // avant-bras
            light(p, f, c, 38.5F, c * 1.1F, 2.2F, -0.14F);         // poignet
            soft(p, f, c, 43, c + 2, 6, flush, 0.2F);              // main
        }
        soft(p, BACK, p.rect(BACK)[2] / 2F, 24.5F, 6, 5, flush, 0.17F); // coude
        light(p, BACK, p.rect(BACK)[2] / 2F, 24, 3.6F, 2, -0.12F);
        light(p, FRONT, p.rect(FRONT)[2] / 2F, 23.5F, 6, 1.4F, -0.2F);    // pli du bras
        // Main : quatre doigts sur le côté extérieur, pouce devant.
        for (int gap = 0; gap < 3; gap++) {
            int x = 3 + gap * 4;
            for (int y = 42; y < 48; y++) tone(p, outer, x, y, y == 42 ? -0.25F : -0.55F);
        }
        for (int finger = 0; finger < 4; finger++) {
            int x = finger * 4 + (finger == 3 ? 1 : 0);
            tone(p, outer, x + 1, 41, 0.3F);                      // jointure
            tone(p, outer, x + 1, 44, -0.16F);
            nail(p, outer, x + (finger == 0 ? 0 : 1), 46, 0.5F);
        }
        for (int f : new int[] {FRONT, BACK}) {
            int w = p.rect(f)[2];
            boolean outerLeft = (f == FRONT) == right;
            if (f == FRONT) { // pouce
                int tx = outerLeft ? w - 6 : 2;
                for (int y = 40; y < 47; y++) {
                    tone(p, f, tx - 1, y, -0.42F);
                    tone(p, f, tx + 4, y, -0.3F);
                    tone(p, f, tx + 1, y, 0.16F);
                }
                for (int x = tx; x < tx + 4; x++) tone(p, f, x, 47, -0.4F);
                nail(p, f, tx + 1, 44, 0.45F);
            } else {
                for (int y = 42; y < 48; y++) tone(p, f, w / 2, y, -0.2F);
            }
        }
        for (int y = 41; y < 48; y++) for (int x = 0; x < 16; x++) tone(p, inner, x, y, -0.05F);
        for (int f = 0; f < 4; f++) for (int x = 0; x < p.rect(f)[2]; x++) tone(p, f, x, 47, -0.14F);
        // Dessous : bouts des doigts.
        int[] b = p.rect(BOTTOM);
        for (int y = 0; y < b[3]; y++) for (int x = 0; x < b[2]; x++) {
            blend(p, BOTTOM, x, y, flush, 0.2F);
            if (y % 4 == 3 && y < 15) tone(p, BOTTOM, x, y, -0.4F);
        }
    }

    private void nail(Part p, int face, int x, int y, float a) {
        int c = mix(mix(in.skinColor, 0xFFF4C8C0, 0.5F), 0xFFFFFFFF, 0.1F);
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) blend(p, face, x + i, y + j, c, a);
    }

    private void leg(Part p, boolean right) {
        round(p);
        int outer = right ? RIGHT : LEFT;
        for (int f = 0; f < 4; f++) {
            light(p, f, 8, 14, 6, 10, 0.12F);                     // cuisse
            light(p, f, 8, 41, 9, 2.4F, -0.14F);                  // cheville
            soft(p, f, 8, 45, 10, 5, flush, 0.16F);
        }
        // Genou : rotule claire et rosée entre deux creux.
        soft(p, FRONT, 8, 26, 8, 7, flush, 0.2F);
        light(p, FRONT, 8, 25, 4.6F, 3.2F, 0.26F);
        light(p, FRONT, 3.2F, 26, 2.4F, 5, -0.18F);
        light(p, FRONT, 12.8F, 26, 2.4F, 5, -0.18F);
        light(p, FRONT, 8, 29.8F, 5.4F, 2, -0.2F);
        light(p, FRONT, right ? 7 : 9, 35, 1.6F, 5, 0.18F);       // tibia
        light(p, FRONT, right ? 3 : 13, 35, 2.4F, 6, -0.14F);
        light(p, BACK, 8, 26, 8, 2.4F, -0.24F);                   // creux du genou
        light(p, BACK, 5, 33, 3.4F, 6, 0.2F);                     // mollets
        light(p, BACK, 11, 33, 3.4F, 6, 0.2F);
        light(p, BACK, 8, 35, 2F, 7, -0.12F);
        light(p, outer, 9, 41, 2, 1.8F, 0.35F);                   // malléole
        // Orteils (le gros vers l'intérieur) et ongles.
        int[] gaps = right ? new int[] {2, 5, 8, 11} : new int[] {4, 7, 10, 13};
        for (int x : gaps) for (int y = 44; y < 48; y++) tone(p, FRONT, x, y, y == 44 ? -0.2F : -0.5F);
        for (int t = 0; t < 5; t++) {
            int x = right ? new int[] {0, 3, 6, 9, 13}[t] : new int[] {1, 5, 8, 11, 14}[t];
            nail(p, FRONT, x, 45, 0.34F);
        }
        for (int f = 0; f < 4; f++) for (int x = 0; x < 16; x++) {
            tone(p, f, x, 47, -0.2F);
            tone(p, f, x, 46, -0.06F);
        }
        soft(p, BACK, 8, 45, 6, 3, flush, 0.2F);                  // talon
    }

    // --- Marques de la peau --------------------------------------------------------------------------

    /** Reporte les marques (rousseur, cicatrices, rides…) comme une différence de teinte. */
    private void marks() {
        int mark = look.value[CharacterLook.MARK];
        int ink = 0xFF2A2438;
        switch (mark) {
            case 3, 18 -> { // grain de beauté
                int x = mark == 3 ? 24 : 21;
                int y = mark == 3 ? 24 : 21;
                blend(HEAD, FRONT, x, y, 0xFF3A2018, 0.85F);
                blend(HEAD, FRONT, x + 1, y, 0xFF3A2018, 0.45F);
                blend(HEAD, FRONT, x, y + 1, 0xFF3A2018, 0.45F);
                return;
            }
            case 13 -> { // larme tatouée
                stamp(7, 19, ink, ".#.", ".#.", "###", "###", ".#.");
                return;
            }
            case 20 -> { // étoile tatouée
                stamp(5, 20, ink, "...#...", "..###..", "#######", ".#####.", ".##.##.", ".#...#.");
                return;
            }
            default -> { }
        }
        boolean dots = mark == 1 || mark == 15 || mark == 19; // taches fines plutôt que des carrés
        for (Part p : new Part[] {HEAD, BODY, rightArm, leftArm}) {
            for (int f = 0; f < 6; f++) {
                int[] r = p.rect(f);
                for (int y = 0; y < r[3]; y++) for (int x = 0; x < r[2]; x++) {
                    int s = (r[1] / 2 + y / 2) * SRC + r[0] / 2 + x / 2;
                    if (in.skin[s] == in.marked[s]) continue;
                    int i = (r[1] + y) * RES + r[0] + x;
                    if (dots) {
                        int chosen = (int) (1.999F * (1F + noise(x / 2, y / 2, 27)));
                        if (chosen != (y % 2) * 2 + x % 2) {
                            if (noise(x, y, 28) > 0.1F) px[i] = mix(px[i], ratio(px[i], in.skin[s], in.marked[s]), 0.4F);
                            continue;
                        }
                        px[i] = ratio(px[i], in.skin[s], in.marked[s]);
                    }
                    px[i] = ratio(px[i], in.skin[s], in.marked[s]);
                }
            }
        }
    }

    /** Petit motif d'encre sur le visage. */
    private void stamp(int x, int y, int color, String... art) {
        for (int j = 0; j < art.length; j++) for (int i = 0; i < art[j].length(); i++) {
            if (art[j].charAt(i) == '#') blend(HEAD, FRONT, x + i, y + j, color, 0.8F);
        }
    }

    private static int ratio(int c, int before, int after) {
        int out = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) {
            int b = Math.max(8, (before >> s) & 0xFF);
            int v = ((c >> s) & 0xFF) * ((after >> s) & 0xFF) / b;
            out |= Math.clamp(v, 0, 255) << s;
        }
        return out;
    }

    // --- Visage --------------------------------------------------------------------------------------

    private void nose() {
        Traits.Nose n = Traits.NOSES[look.value[CharacterLook.NOSE]];
        for (int y = (int) n.top(); y < n.tip(); y++) {
            float t = (y - n.top()) / (n.tip() - n.top());
            float mid = 16 + n.bend() * (1 - Math.abs(t * 2 - 1));
            float w = 1.1F + t * (0.4F + n.half() * 0.18F);
            for (int x = 10; x < 22; x++) {
                float d = (x + 0.5F - mid) / w;
                tone(HEAD, FRONT, x, y, 0.42F * n.bridge() * Math.max(0, 1 - d * d));
                float s = (x + 0.5F - mid - w - 0.8F) / 1.2F;
                tone(HEAD, FRONT, x, y, -0.55F * n.side() * (0.4F + 0.6F * t) * Math.max(0, 1 - s * s));
                float s2 = (x + 0.5F - mid + w + 0.8F) / 1.2F;
                tone(HEAD, FRONT, x, y, -0.3F * n.side() * (0.4F + 0.6F * t) * Math.max(0, 1 - s2 * s2));
            }
        }
        float ty = n.tip() - 1.4F;
        light(HEAD, FRONT, 16, ty, 1.6F + n.half() * 0.35F, 1.8F, 0.75F * n.light());
        // Ailes du nez, narines et ombre dessous.
        int base = Math.round(n.tip());
        light(HEAD, FRONT, 16 - n.half() - 0.6F, base - 1, 1.5F, 1.8F, -0.45F);
        light(HEAD, FRONT, 16 + n.half() + 0.6F, base - 1, 1.5F, 1.8F, -0.5F);
        int hole = mix(in.deep, 0xFF3A1410, 0.45F);
        for (int s = -1; s <= 1; s += 2) {
            int x = (int) Math.floor(16 + s * Math.max(1.6F, n.half() - 0.7F));
            blend(HEAD, FRONT, x, base, hole, 0.62F * n.nostril());
            if (n.half() > 3.5F) blend(HEAD, FRONT, x - s, base, hole, 0.4F);
        }
        for (int x = (int) (16 - n.half()); x < 16 + n.half(); x++) {
            tone(HEAD, FRONT, x, base, -0.34F);
            tone(HEAD, FRONT, x, base + 1, -0.12F);
        }
    }

    private static final int EYE_X = 2, EYE_Y = 9;

    private void eyes() {
        int style = look.value[CharacterLook.EYE];
        int color = CharacterLook.eyeColor(look.value[CharacterLook.EYE_COLOR]);
        for (int side = 0; side < 2; side++) {
            Traits.Eye e = Traits.EYES[style == 17 && side == 1 ? 8 : style];
            int c = style == 10 && side == 1 ? CharacterLook.eyeColor(look.value[CharacterLook.EYE_COLOR] + 4) : color;
            eye(e, side == 1, c, style);
        }
    }

    private void eye(Traits.Eye e, boolean mirror, int iris, int style) {
        int lash = 0xFF1E1614;
        int lid = mix(in.deep, 0xFF3A1E18, 0.35F);
        String[] art = e.art();
        float icx = e.ix() + (style == 19 ? mirror ? -1.6F : 1.6F : 0);
        for (int y = 0; y < art.length; y++) {
            for (int x = 0; x < art[y].length(); x++) {
                char ch = art[y].charAt(x);
                if (ch == '.') continue;
                int hx = mirror ? 31 - EYE_X - x : EYE_X + x;
                int hy = EYE_Y + y;
                switch (ch) {
                    case '#' -> blend(HEAD, FRONT, hx, hy, lash, 0.92F);
                    case ',' -> blend(HEAD, FRONT, hx, hy, lash, 0.6F);
                    case '=' -> blend(HEAD, FRONT, hx, hy, lid, 0.26F);
                    case '-' -> blend(HEAD, FRONT, hx, hy, lid, 0.5F);
                    case 'v' -> blend(HEAD, FRONT, hx, hy, 0xFF5A3858, 0.3F);
                    default -> {
                        boolean under = y > 0 && x < art[y - 1].length() && art[y - 1].charAt(x) != 'o';
                        int white = mix(0xFFF6F2EE, in.skinColor, 0.1F);
                        int corner = Math.min(first(art[y], x), 3);
                        if (corner == 0) white = mix(white, 0xFFB88A84, 0.35F);
                        if (under) white = mix(white, 0xFF6A5660, 0.42F);
                        blend(HEAD, FRONT, hx, hy, white, 1F);
                        float dx = (x + 0.5F - icx) / (e.iw() / 2F);
                        float dy = (y + 0.5F - e.iy()) / (e.ih() / 2F);
                        float d = dx * dx + dy * dy;
                        if (d <= 1.12F) iris(hx, hy, x + 0.5F - icx, y + 0.5F - e.iy(), e, d, iris, under, mirror, style);
                    }
                }
            }
        }
    }

    /** Distance (colonnes) au bord de la partie ouverte de l'œil. */
    private static int first(String row, int x) {
        return Math.min(x - row.indexOf('o'), row.lastIndexOf('o') - x);
    }

    private void iris(int hx, int hy, float dx, float dy, Traits.Eye e, float d, int color, boolean under, boolean mirror,
            int style) {
        float down = Math.clamp(0.5F + dy / e.ih(), 0F, 1F);
        int c = mix(shade(color, 0.85F), mix(color, 0xFFFFFFFF, 0.42F), down);
        if (d > 0.62F && down < 0.6F) c = shade(c, 0.84F);
        boolean pupil = style == 25 ? Math.abs(dx) < 0.8F : Math.abs(dx) < e.iw() / 4F && Math.abs(dy + 0.2F) < e.ih() / 4F;
        if (pupil) c = mix(color, 0xFF08060A, 0.93F);
        if (under) c = shade(c, 0.72F);
        // Reflet en haut à gauche de l'iris, le même côté pour les deux yeux.
        float sx = mirror ? -dx : dx;
        if (sx < -0.2F && sx > -1.2F && dy < -0.2F && dy > -1.25F) c = 0xFFFDFCFA;
        else if (style == 23 && sx > 0.4F && sx < 1.7F && dy > 0.6F && dy < 1.7F) c = 0xFFE8F0F6;
        blend(HEAD, FRONT, hx, hy, c, 1F);
    }

    private void brows() {
        int style = look.value[CharacterLook.BROW];
        int[] h = in.hairTones;
        int c = luminance(h[2]) > 0.55F ? shade(h[1], 0.85F) : mix(h[1], h[0], 0.4F);
        String[] art = Traits.BROWS[style];
        for (int side = 0; side < 2; side++) {
            for (int y = 0; y < art.length; y++) {
                for (int x = 0; x < art[y].length(); x++) {
                    char ch = art[y].charAt(x);
                    if (ch == '.') continue;
                    int hy = 3 + y + (style == 19 ? side == 1 ? -1 : 1 : 0);
                    float a = (ch - '0') / 9F * (0.92F + 0.12F * noise(x, y, 15));
                    if (style == 8 && side == 0 && x > 3 && x < 8) a = Math.max(a, 0.7F); // une seule entaille
                    blend(HEAD, FRONT, side == 0 ? 2 + x : 29 - x, hy, c, a);
                }
            }
        }
    }

    private void mouth() {
        int lip = look.lipTint();
        float strong = look.value[CharacterLook.LIP] == 0 ? 0.62F : 0.9F;
        int line = mix(mix(in.deep, lip, 0.3F), 0xFF2A0E0C, 0.5F);
        String[] art = Traits.MOUTHS[look.value[CharacterLook.MOUTH]];
        for (int y = 0; y < art.length; y++) {
            for (int x = 0; x < art[y].length(); x++) {
                int hx = 8 + x;
                int hy = 20 + y;
                switch (art[y].charAt(x)) {
                    case 'l' -> blend(HEAD, FRONT, hx, hy, line, 0.85F);
                    case 'c' -> blend(HEAD, FRONT, hx, hy, line, 0.42F);
                    case 'u' -> blend(HEAD, FRONT, hx, hy, shade(lip, 0.86F), strong * 0.85F);
                    case 'd' -> blend(HEAD, FRONT, hx, hy, lip, strong * 0.9F);
                    case 'h' -> blend(HEAD, FRONT, hx, hy, mix(lip, 0xFFFFFFFF, 0.24F), strong);
                    case 't' -> blend(HEAD, FRONT, hx, hy, 0xFFF4EFE6, 1F);
                    case 'x' -> blend(HEAD, FRONT, hx, hy, 0xFFC9BCB4, 1F);
                    case 'k' -> blend(HEAD, FRONT, hx, hy, 0xFF3A1216, 0.95F);
                    case 'g' -> blend(HEAD, FRONT, hx, hy, 0xFFC8606A, 1F);
                    case 's' -> tone(HEAD, FRONT, hx, hy, -0.2F);
                    default -> { }
                }
            }
        }
    }

    // --- Maquillage ----------------------------------------------------------------------------------

    private void lidColor(int color, float a) {
        for (int s = 0; s < 2; s++) {
            for (int y = 6; y < 13; y++) for (int x = 1; x < 14; x++) {
                float d = sq((x + 0.5F - 7.4F) / 6.6F) + sq((y + 0.5F - 11.4F) / 4.2F);
                if (d < 1) blend(HEAD, FRONT, s == 0 ? x : 31 - x, y, color, a * Math.min(1F, 1.5F * (1 - d)));
            }
        }
    }

    private void underColor(int color, float a) {
        for (int x = 4; x < 12; x++) {
            blend(HEAD, FRONT, x, 16, color, a);
            blend(HEAD, FRONT, 31 - x, 16, color, a);
            blend(HEAD, FRONT, x, 17, color, a * 0.4F);
            blend(HEAD, FRONT, 31 - x, 17, color, a * 0.4F);
        }
    }

    /** Virgule d'eye-liner au coin extérieur. */
    private void wing(float a) {
        int[][] p = {{3, 12}, {2, 11}, {1, 10}, {2, 12}, {1, 11}};
        for (int i = 0; i < p.length; i++) {
            float s = i < 3 ? a : a * 0.5F;
            blend(HEAD, FRONT, p[i][0], p[i][1], 0xFF120C10, s);
            blend(HEAD, FRONT, 31 - p[i][0], p[i][1], 0xFF120C10, s);
        }
    }

    private void cheeks(int color, float a) {
        soft(HEAD, FRONT, 6.5F, 19.5F, 5.5F, 3.4F, color, a);
        soft(HEAD, FRONT, 25.5F, 19.5F, 5.5F, 3.4F, color, a);
    }

    private void makeup() {
        int m = look.value[CharacterLook.MAKEUP];
        if (look.value[CharacterLook.EYE] == 22) lidColor(0xFF7A4A86, 0.5F); // yeux fardés
        switch (m) {
            case 1 -> {
                lidColor(0xFF9A6250, 0.34F);
                cheeks(0xFFDC7078, 0.24F);
            }
            case 2 -> wing(0.95F);
            case 3, 14 -> {
                lidColor(0xFF1C161C, m == 14 ? 0.85F : 0.62F);
                underColor(0xFF1C161C, m == 14 ? 0.6F : 0.34F);
                wing(0.9F);
            }
            case 4 -> {
                lidColor(0xFF5A3424, 0.62F);
                underColor(0xFF5A3424, 0.32F);
                wing(0.7F);
            }
            case 5 -> lidColor(0xFFE46A94, 0.6F);
            case 6 -> lidColor(0xFFE0B040, 0.62F);
            case 7 -> lidColor(0xFF3E74DC, 0.6F);
            case 8 -> lidColor(0xFF3EA46A, 0.58F);
            case 9 -> lidColor(0xFF8A4EC4, 0.6F);
            case 10 -> cheeks(0xFFE4506A, 0.55F);
            case 11 -> {
                soft(HEAD, FRONT, 6, 17.6F, 4.5F, 1.8F, 0xFFFFE09A, 0.7F);
                soft(HEAD, FRONT, 26, 17.6F, 4.5F, 1.8F, 0xFFFFE09A, 0.7F);
            }
            case 12 -> {
                lidColor(0xFFB8803E, 0.6F);
                wing(0.95F);
                cheeks(0xFFDC5E70, 0.34F);
            }
            case 13 -> {
                lidColor(0xFFCFA4E4, 0.55F);
                for (int x = 2; x < 30; x++) for (int y = 6; y < 10; y++) {
                    if ((x < 14 || x > 17) && noise(x, y, 99) > 0.62F) blend(HEAD, FRONT, x, y, 0xFFFFFFFF, 0.85F);
                }
            }
            case 15 -> {
                int[] colors = {0xFFE8443E, 0xFFEE9A34, 0xFFE8D83A, 0xFF44B85C, 0xFF3E7CE0, 0xFF8E50C8};
                for (int x = 1; x < 13; x++) for (int y = 7; y < 12; y++) {
                    float d = sq((x + 0.5F - 7) / 6.6F) + sq((y + 0.5F - 11.4F) / 4.2F);
                    if (d >= 1) continue;
                    int c = colors[Math.min(5, x / 2)];
                    blend(HEAD, FRONT, x, y, c, 0.68F);
                    blend(HEAD, FRONT, 31 - x, y, c, 0.68F);
                }
            }
            default -> { }
        }
    }

    // --- Tatouages -----------------------------------------------------------------------------------

    private void tattoos() {
        for (int slot = 0; slot < CharacterLook.TATTOO_SLOTS; slot++) {
            int f = CharacterLook.TATTOO + 4 * slot;
            int design = look.value[f];
            if (design <= 0 || design > Tattoos.ALL.length) continue;
            tattoo(design - 1, look.value[f + 1], look.value[f + 2] * 2 + 1, look.value[f + 3] * 2 + 1);
        }
    }

    /** Dessine un motif centré en (cx, cy) ; ce qui dépasse du côté continue sur le côté voisin, autour du membre. */
    private void tattoo(int design, int place, int cx, int cy) {
        Tattoos.Picture art = Tattoos.picture(design);
        Part p = switch (CharacterLook.placePart(place)) {
            case 1 -> BODY;
            case 2 -> rightArm;
            case 3 -> leftArm;
            case 4 -> RIGHT_LEG;
            case 5 -> LEFT_LEG;
            default -> HEAD;
        };
        int face = CharacterLook.placeSide(place); // même ordre que RIGHT, FRONT, LEFT, BACK
        int around = 2 * (p.w + p.d) * K;
        int start = 0;
        for (int f = 0; f < face; f++) start += p.rect(f)[2];
        boolean band = Tattoos.ALL[design].zone() == Tattoos.BAND;
        int y0 = cy - art.h() / 2;
        int x0 = start + cx - art.w() / 2;
        float base = luminance(in.skinColor);
        int columns = band ? around : art.w();
        for (int c = 0; c < columns; c++) {
            int column = !band ? c : around % 16 == 0 ? c % art.w() : c * art.w() / around;
            int u = band ? c : Math.floorMod(x0 + c, around);
            int f = 0;
            while (u >= p.rect(f)[2]) u -= p.rect(f++)[2];
            for (int y = 0; y < art.h(); y++) {
                int ink = art.argb()[y * art.w() + column];
                int i = index(p, f, u, y0 + y);
                if (i < 0 || ink >>> 24 == 0) continue;
                // L'encre est sous la peau : elle suit ses ombres et prend un peu de sa teinte.
                float relief = Math.clamp(luminance(px[i]) / base, 0.6F, 1.25F);
                int c2 = mix(shade(ink, relief), px[i], 0.08F);
                px[i] = mix(px[i], c2, (ink >>> 24) / 255F * 0.94F);
                cover[i] = Math.max(cover[i], (ink >>> 24) / 255F);
            }
        }
    }

    // --- Vêtements -----------------------------------------------------------------------------------

    private void clothes() {
        for (Part p : new Part[] {BODY, RIGHT_LEG, LEFT_LEG}) {
            for (int f = 0; f < 6; f++) {
                int[] r = p.rect(f);
                for (int y = 0; y < r[3]; y++) for (int x = 0; x < r[2]; x++) {
                    int s = (r[1] / 2 + y / 2) * SRC + r[0] / 2 + x / 2;
                    int i = (r[1] + y) * RES + r[0] + x;
                    boolean on = edge(in.cloth, r, x, y);
                    if (!on) {
                        if (!in.cloth[s] && in.dressed[s] != in.marked[s]) px[i] = ratio(px[i], in.marked[s], in.dressed[s]);
                        // Ombre du tissu sur la peau.
                        if (f < 4 && y > 0 && edge(in.cloth, r, x, y - 1)) px[i] = mix(px[i], in.deep, 0.42F);
                        else if (f < 4 && y > 1 && edge(in.cloth, r, x, y - 2)) px[i] = mix(px[i], in.deep, 0.18F);
                        continue;
                    }
                    int c = in.cloth[s] ? in.dressed[s] : nearCloth(r, x, y);
                    float t = f < 4 ? (x + 0.5F - r[2] / 2F) / (r[2] / 2F) : 0;
                    float weave = ((x + y) % 2 == 0 ? 0.018F : -0.018F) + 0.02F * noise(x, y, 61);
                    float fold = 0.07F * smooth(x / 5F + y / 11F, y / 7F, 63 + f);
                    c = shade(c, 1.03F - 0.13F * t * t + weave + fold);
                    // Ourlet : liseré clair puis couture.
                    if (f < 4 && y + 1 < r[3] && !edge(in.cloth, r, x, y + 1)) c = shade(c, 0.74F);
                    else if (f < 4 && y + 3 < r[3] && !edge(in.cloth, r, x, y + 3) && x % 2 == 0) c = shade(c, 0.86F);
                    px[i] = c;
                }
            }
        }
    }

    private int nearCloth(int[] r, int x, int y) {
        int o = r[1] / 2 * SRC + r[0] / 2;
        int nx = x / 2 + (x % 2 == 0 ? -1 : 1);
        return in.dressed[o + y / 2 * SRC + nx];
    }

    // --- Cheveux et barbe ------------------------------------------------------------------------------

    private void hair() {
        hairOn(HEAD, true);
        for (Part p : new Part[] {HAT, JACKET}) hairOn(p, false);
        hairShadow();
    }

    private void hairOn(Part p, boolean onSkin) {
        for (int f = 0; f < 6; f++) {
            int[] r = p.rect(f);
            int o = r[1] / 2 * SRC + r[0] / 2;
            for (int x = 0; x < r[2]; x++) {
                int jitter = f < 4 ? Math.round(1.3F * noise(x, f, 33)) : 0;
                for (int y = 0; y < r[3]; y++) {
                    int i = (r[1] + y) * RES + r[0] + x;
                    int jy = Math.clamp(y - jitter, 0, r[3] - 1);
                    if (y < 3 || y > r[3] - 3) jy = y;
                    boolean on = edge(in.hair, r, x, jy);
                    if (on) {
                        int c = hairColor(r, x, jy);
                        px[i] = strand(c, x, y, f, p.u);
                        hairDone[i] = true;
                        cover[i] = 1F;
                    } else if (onSkin) {
                        // Cheveux ras et barbes : poils mêlés à la peau.
                        int s = o + y / 2 * SRC + x / 2;
                        int before = in.dressed[s];
                        int after = in.haired[s];
                        if (before == after || in.hair[s]) continue;
                        int tone = in.hairTones[1];
                        float full = distance(before, tone);
                        float a = full < 24 ? 0.5F : Math.min(1F, distance(before, after) / full);
                        float n = noise(x, y, 71) * 0.5F + 0.5F * smooth(x * 1.1F, y / 3F, 73);
                        a = Math.clamp(a * (1F + 0.75F * n), 0F, 0.97F);
                        px[i] = mix(px[i], strand(in.hairTones[a > 0.6F ? 2 : 1], x, y, f, 9), a);
                        cover[i] = Math.max(cover[i], a);
                    }
                }
            }
        }
    }

    private static float distance(int a, int b) {
        return Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)) + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF));
    }

    /** Teinte peinte la plus proche, moyennée avec ses voisines de cheveux. */
    private int hairColor(int[] r, int x, int y) {
        int w = r[2] / 2;
        int h = r[3] / 2;
        int o = r[1] / 2 * SRC + r[0] / 2;
        int red = 0;
        int green = 0;
        int blue = 0;
        int n = 0;
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
            int sx = x / 2 + dx;
            int sy = y / 2 + dy;
            if (sx < 0 || sy < 0 || sx >= w || sy >= h || !in.hair[o + sy * SRC + sx]) continue;
            int k = dx == 0 && dy == 0 ? 3 : 1;
            int c = in.haired[o + sy * SRC + sx];
            red += k * ((c >> 16) & 0xFF);
            green += k * ((c >> 8) & 0xFF);
            blue += k * (c & 0xFF);
            n += k;
        }
        if (n == 0) return in.hairTones[2];
        return 0xFF000000 | red / n << 16 | green / n << 8 | blue / n;
    }

    /** Mèches fines, avec une bande de reflet en haut de la tête. */
    private int strand(int c, int x, int y, int face, int seed) {
        float t;
        if (in.curly) {
            // Boucles : petits ressorts irréguliers, éclairés en haut et creusés en bas.
            float wx = x + 1.6F * smooth(x / 5F, y / 5F, seed + 2);
            float wy = y + 2.2F * smooth(x / 4F, y / 6F, seed + 4);
            t = 0.2F * (float) (Math.sin(wx * 1.25F + 1.7F * Math.sin(wy * 0.75F)) * Math.cos(wy * 0.7F));
            t += 0.14F * smooth(x / 3F, y / 3F, seed + 6);
            t += 0.08F * noise(x, y, seed);
        } else if (face == TOP) {
            t = 0.26F * smooth(x * 0.8F, y / 9F, seed + 3) + 0.08F * noise(x, y, seed);
        } else {
            float bend = smooth(x / 6F, y / 9F, seed + face) * 1.6F;
            t = 0.3F * smooth((x + bend) * 0.8F, y / 11F, seed + face * 5) + 0.07F * noise(x, y, seed);
            float halo = 1F - sq((y - 6.5F - 1.5F * smooth(x / 4F, 0, 5)) / 3F);
            if (halo > 0 && face != BOTTOM) t += 0.3F * halo * (0.55F + 0.45F * smooth(x * 0.7F, 1, 8));
        }
        if (t <= 0) return shade(c, 1F + t);
        int bright = mix(shade(c, 1.45F), in.hairTones[4], 0.35F);
        return mix(c, bright, Math.min(0.85F, t * 1.8F));
    }

    /** Ombre portée des cheveux sur le front et les tempes. */
    private void hairShadow() {
        for (int f = 0; f < 4; f++) {
            int[] r = HEAD.rect(f);
            for (int x = 0; x < r[2]; x++) for (int y = 1; y < r[3]; y++) {
                int i = (r[1] + y) * RES + r[0] + x;
                if (hairDone[i]) continue;
                for (int d = 1; d <= 3 && y - d >= 0; d++) {
                    if (hairDone[i - d * RES]) {
                        px[i] = mix(px[i], in.deep, 0.5F - 0.13F * d);
                        break;
                    }
                }
            }
        }
    }
}
