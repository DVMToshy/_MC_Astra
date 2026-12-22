package fr.pandoramc.station;

import java.io.ByteArrayOutputStream;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Le skin Minecraft d'un joueur, pris comme point de départ dans le créateur de personnage. Chaque zone (teint, visage,
 * cheveux, tenue) est gardée telle quelle ou remplacée par celle du créateur ; la barbe, les marques, le maquillage et
 * les tatouages s'ajoutent par-dessus. Pur calcul de pixels, sans dépendance au client.
 */
public final class SkinBase {
    /** Zones gardées du skin (un bit chacune). */
    public static final int TONE = 1, FACE = 2, HAIR = 4, OUTFIT = 8, ALL = 15;

    private static final int SIZE = 64;
    private static final int RES = SkinFinish.RES;
    private static final int K = SkinFinish.K;
    /** Taille maximale de {@link #pack()} acceptée : image sans aucune répétition. */
    public static final int MAX_PACKED = 17000;

    /** Une partie du modèle : position de la couche de base, de la couche du dessus, puis largeur, hauteur, profondeur. */
    private record Part(int u, int v, int overU, int overV, int w, int h, int d) {
        /** Faces : 0 côté droit, 1 devant, 2 côté gauche, 3 dos, 4 dessus, 5 dessous ; {x, y, largeur, hauteur}. */
        int[] rect(int face) {
            return switch (face) {
                case 0 -> new int[] {0, d, d, h};
                case 1 -> new int[] {d, d, w, h};
                case 2 -> new int[] {d + w, d, d, h};
                case 3 -> new int[] {d + w + d, d, w, h};
                case 4 -> new int[] {d, 0, w, d};
                default -> new int[] {d + w, 0, w, d};
            };
        }
    }

    private static final int FRONT = 1;
    private static final Part HEAD = new Part(0, 0, 32, 0, 8, 8, 8);

    private static Part[] body(boolean slim) {
        int a = slim ? 3 : 4;
        return new Part[] {new Part(16, 16, 16, 32, 8, 12, 4), new Part(40, 16, 40, 32, a, 12, 4),
                new Part(32, 48, 48, 48, a, 12, 4), new Part(0, 16, 0, 32, 4, 12, 4), new Part(16, 48, 0, 48, 4, 12, 4)};
    }

    private final int[] argb;
    private final boolean slim;
    /** Couleur de peau et de cheveux reconnues sur le skin. */
    private final int tone;
    private final int hair;

    private SkinBase(int[] argb, boolean slim) {
        this.argb = argb;
        this.slim = slim;
        tone = findTone();
        hair = findHair();
    }

    /** D'après une image carrée de {@code size} pixels de côté (64, ou un multiple pour un skin HD). */
    public static SkinBase of(int[] pixels, int size, boolean slim) {
        int step = size / SIZE;
        int[] argb = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) argb[y * SIZE + x] = pixels[y * step * size + x * step];
        flatten(argb, HEAD);
        for (Part p : body(slim)) flatten(argb, p);
        return new SkinBase(argb, slim);
    }

    /** Couche de base pleine ; sur la couche du dessus, un pixel à moitié transparent est mélangé à celui de dessous. */
    private static void flatten(int[] argb, Part p) {
        for (int f = 0; f < 6; f++) {
            int[] r = p.rect(f);
            for (int y = r[1]; y < r[1] + r[3]; y++) for (int x = r[0]; x < r[0] + r[2]; x++) {
                int under = (p.v + y) * SIZE + p.u + x;
                int over = (p.overV + y) * SIZE + p.overU + x;
                argb[under] |= 0xFF000000;
                int alpha = argb[over] >>> 24;
                argb[over] = alpha < 26 ? 0 : mix(argb[under], argb[over], alpha / 255F);
            }
        }
    }

    public boolean same(SkinBase other) {
        return other != null && slim == other.slim && java.util.Arrays.equals(argb, other.argb);
    }

    public boolean slim() {
        return slim;
    }

    int tone() {
        return tone;
    }

    int hair() {
        return hair;
    }

    // --- Enregistrement ----------------------------------------------------------------------------

    /** Image compressée, gardée avec le personnage : un octet pour les bras fins, puis les pixels. */
    public byte[] pack() {
        byte[] raw = new byte[1 + argb.length * 4];
        raw[0] = (byte) (slim ? 1 : 0);
        for (int i = 0; i < argb.length; i++) {
            // Un canal après l'autre : se compresse mieux.
            for (int c = 0; c < 4; c++) raw[1 + c * argb.length + i] = (byte) (argb[i] >> (24 - 8 * c));
        }
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        deflater.setInput(raw);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer));
        deflater.end();
        return out.toByteArray();
    }

    /** L'inverse de {@link #pack()} ; null si les données sont vides ou abîmées. */
    public static SkinBase unpack(byte[] packed) {
        if (packed.length == 0 || packed.length > MAX_PACKED) return null;
        byte[] raw = new byte[1 + SIZE * SIZE * 4];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(packed);
            int n = 0;
            while (n < raw.length) {
                int read = inflater.inflate(raw, n, raw.length - n);
                if (read == 0) return null;
                n += read;
            }
        } catch (DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }
        int count = SIZE * SIZE;
        int[] argb = new int[count];
        for (int i = 0; i < count; i++) for (int c = 0; c < 4; c++) argb[i] = argb[i] << 8 | (raw[1 + c * count + i] & 0xFF);
        return of(argb, SIZE, raw[0] == 1);
    }

    // --- Couleurs du skin --------------------------------------------------------------------------

    private int head(int face, int x, int y) {
        int[] r = HEAD.rect(face);
        return argb[(r[1] + y) * SIZE + r[0] + x];
    }

    /** Peau : la couleur la plus présente au milieu du visage. */
    private int findTone() {
        int[] colors = new int[6 * 5];
        for (int i = 0; i < colors.length; i++) colors[i] = head(FRONT, 1 + i % 6, 3 + i / 6);
        return cluster(colors);
    }

    /** Cheveux : la couleur la plus présente en haut de la tête (couche du dessus comprise). */
    private int findHair() {
        int[] r = HEAD.rect(4);
        int[] colors = new int[r[2] * r[3]];
        for (int i = 0; i < colors.length; i++) {
            int at = (r[1] + i / r[2]) * SIZE + r[0] + i % r[2];
            int over = argb[at + HEAD.overU];
            colors[i] = over != 0 ? over : argb[at];
        }
        return cluster(colors);
    }

    /** Moyenne du groupe de couleurs voisines le plus nombreux. */
    private static int cluster(int[] colors) {
        int best = colors[0];
        int most = 0;
        for (int c : colors) {
            int n = 0;
            int r = 0;
            int g = 0;
            int b = 0;
            for (int o : colors) {
                if (distance(c, o) > 48) continue;
                n++;
                r += (o >> 16) & 0xFF;
                g += (o >> 8) & 0xFF;
                b += o & 0xFF;
            }
            if (n > most) {
                most = n;
                best = 0xFF000000 | r / n << 16 | g / n << 8 | b / n;
            }
        }
        return best;
    }

    /** Ce pixel est-il de la peau ? Même teinte que le visage, en plus clair ou plus sombre. */
    private boolean isSkin(int c) {
        return isSkin(c, 0.09F);
    }

    private boolean isSkin(int c, float tolerance) {
        float light = luminance(c) / Math.max(0.02F, luminance(tone));
        if (light < 0.6F || light > 1.45F) return false; // cheveux, yeux
        return hue(c, tone) < tolerance && distance(c, tone) <= distance(c, hair) + 12;
    }

    // --- Mélange avec les choix du créateur ----------------------------------------------------------

    /** Le skin final de {@code look}, dont ce skin est le point de départ. */
    int[] paint(CharacterLook look) {
        boolean face = look.keeps(FACE);
        boolean hairKept = look.keeps(HAIR);
        boolean outfit = look.keeps(OUTFIT);
        // Le personnage du créateur, avec puis sans les détails qui s'ajoutent : la différence se pose sur le skin.
        CharacterLook with = look.copy();
        if (hairKept) with.value[CharacterLook.HAIR_STYLE] = 0;
        with.unclothed = outfit;
        CharacterLook without = with.copy();
        without.unclothed = outfit;
        without.value[CharacterLook.HAIR_STYLE] = 0;
        without.value[CharacterLook.BEARD] = 0;
        without.value[CharacterLook.MARK] = 0;
        without.value[CharacterLook.MAKEUP] = 0;
        for (int slot = 0; slot < CharacterLook.TATTOO_SLOTS; slot++) without.value[CharacterLook.TATTOO + 4 * slot] = 0;
        int[] full = with.paintOwn();
        float[] cover = with.cover;
        int[] plain = java.util.Arrays.equals(with.value, without.value) ? full : without.paintOwn();

        int[] source = look.keeps(TONE) ? argb : retone(look.skinTone());
        int[] out = new int[RES * RES];

        // Tête.
        boolean[] hairOfFace = hairOfFace();
        for (int f = 0; f < 6; f++) {
            int[] r = HEAD.rect(f);
            for (int y = 0; y < r[3] * K; y++) for (int x = 0; x < r[2] * K; x++) {
                int cx = x / K;
                int cy = y / K;
                int from = (r[1] + cy) * SIZE + r[0] + cx;
                int at = (r[1] * K + y) * RES + r[0] * K + x;
                int over = at + HEAD.overU * K;
                boolean features = f == FRONT && cx > 0 && cx < 7 && cy > 2; // yeux, nez, bouche
                boolean isHair = f == FRONT ? hairOfFace[cy * 8 + cx] : !isSkin(argb[from]);
                int hat = source[from + HEAD.overU];
                if (face) {
                    out[at] = hairKept || !isHair ? source[from] : f == FRONT ? skinNear(source, hairOfFace, cx, cy) : plain[at];
                    out[over] = hairKept || features ? hat : 0;
                    detail(out, at, over, full, plain, cover);
                } else {
                    out[at] = hairKept && isHair && !features ? source[from] : full[at];
                    out[over] = hairKept && !features && hat != 0 ? hat : full[over];
                }
            }
        }

        // Corps, bras et jambes. De nouveaux cheveux enlèvent les anciennes mèches qui tombaient sur les épaules.
        boolean locks = !hairKept && hasLocks();
        Part[] theirs = body(slim);
        Part[] ours = body(look.slim);
        for (int p = 0; p < ours.length; p++) {
            for (int f = 0; f < 6; f++) {
                int[] r = ours[p].rect(f);
                int[] s = theirs[p].rect(f);
                for (int y = 0; y < r[3] * K; y++) for (int x = 0; x < r[2] * K; x++) {
                    int at = ((ours[p].v + r[1]) * K + y) * RES + (ours[p].u + r[0]) * K + x;
                    int over = ((ours[p].overV + r[1]) * K + y) * RES + (ours[p].overU + r[0]) * K + x;
                    if (!outfit) {
                        out[at] = full[at];
                        out[over] = full[over];
                        continue;
                    }
                    int sx = r[2] == s[2] ? x / K : x / K * (s[2] - 1) / (r[2] - 1); // bras plus fins ou plus larges
                    int sy = y / K;
                    out[at] = source[(theirs[p].v + s[1] + sy) * SIZE + theirs[p].u + s[0] + sx];
                    int cloth = source[(theirs[p].overV + s[1] + sy) * SIZE + theirs[p].overU + s[0] + sx];
                    out[over] = locks && (f == 4 || f < 4 && sy < LOCKS) && isHair(cloth) ? 0 : cloth;
                    detail(out, at, over, full, plain, cover);
                }
            }
        }
        return out;
    }

    /** Longueur maximale (pixels) des mèches qui tombent sur les épaules. */
    private static final int LOCKS = 7;

    private boolean isHair(int c) {
        return c != 0 && (distance(c, hair) < 70 || distance(c, hair) < 130 && hue(c, hair) < 0.09F);
    }

    /** Des mèches tombent-elles sur les épaules ? Une veste de la couleur des cheveux descend, elle, jusqu'en bas. */
    private boolean hasLocks() {
        Part torso = body(slim)[0];
        for (int f = 0; f < 4; f++) {
            int[] r = torso.rect(f);
            for (int y = 9; y < 12; y++) for (int x = 0; x < r[2]; x++) {
                if (isHair(argb[(torso.overV + r[1] + y) * SIZE + torso.overU + r[0] + x])) return false;
            }
        }
        return true;
    }

    /** Pose un détail du créateur sur la couche visible du skin. */
    private static void detail(int[] out, int at, int over, int[] full, int[] plain, float[] cover) {
        int visible = out[over] != 0 ? over : at;
        if (full[at] != plain[at]) {
            // Un détail léger teinte le skin, un détail net le couvre.
            float amount = cover[at] > 0 ? cover[at] : Math.clamp(distance(full[at], plain[at]) / 150F, 0F, 1F);
            out[visible] = mix(ratio(out[visible], plain[at], full[at]), full[at], amount);
        }
        if (full[over] != 0) out[over] = full[over];
    }

    /** Cheveux qui descendent sur le devant de la tête : la frange, et les mèches sur les côtés. */
    private boolean[] hairOfFace() {
        boolean[] hairs = new boolean[64];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                boolean possible = y < 3 || x == 0 || x == 7 || y == 3 && isHair(head(FRONT, x, y));
                hairs[y * 8 + x] = possible && !isSkin(head(FRONT, x, y)) && (y == 0 || hairs[(y - 1) * 8 + x]
                        || y < 3 && x > 0 && hairs[y * 8 + x - 1]);
            }
        }
        return hairs;
    }

    /** Peau du visage la plus proche, pour remplacer un pixel de cheveux. */
    private int skinNear(int[] source, boolean[] hairs, int x, int y) {
        int best = -1;
        int bestDistance = Integer.MAX_VALUE;
        int[] r = HEAD.rect(FRONT);
        for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++) {
            if (hairs[j * 8 + i] || !isSkin(head(FRONT, i, j))) continue;
            int d = (i - x) * (i - x) + (j - y) * (j - y);
            if (d < bestDistance) {
                bestDistance = d;
                best = (r[1] + j) * SIZE + r[0] + i;
            }
        }
        return best < 0 ? tone : source[best];
    }

    /** Le skin avec la peau dans une autre teinte. */
    private int[] retone(int target) {
        int[] out = argb.clone();
        int[] face = HEAD.rect(FRONT);
        for (int i = 0; i < out.length; i++) {
            int x = i % SIZE - face[0];
            int y = i / SIZE - face[1];
            boolean inFace = x >= 0 && x < 8 && y >= 2 && y < 8; // joues roses et ombres comprises
            if (out[i] != 0 && isSkin(out[i], inFace ? 0.17F : 0.09F)) out[i] = ratio(out[i], tone, target);
        }
        return out;
    }

    // --- Outils --------------------------------------------------------------------------------------

    private static int ratio(int c, int before, int after) {
        int out = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) {
            int b = Math.max(8, (before >> s) & 0xFF);
            out |= Math.clamp(((c >> s) & 0xFF) * ((after >> s) & 0xFF) / b, 0, 255) << s;
        }
        return out;
    }

    private static int mix(int a, int b, float t) {
        int out = 0xFF000000;
        for (int s = 0; s <= 16; s += 8) {
            int from = (a >> s) & 0xFF;
            out |= Math.round(from + (((b >> s) & 0xFF) - from) * t) << s;
        }
        return out;
    }

    private static float luminance(int c) {
        return (0.3F * ((c >> 16) & 0xFF) + 0.59F * ((c >> 8) & 0xFF) + 0.11F * (c & 0xFF)) / 255F;
    }

    /** Écart de teinte, sans tenir compte de la luminosité (0 = même teinte). */
    private static float hue(int a, int b) {
        float sumA = Math.max(1, ((a >> 16) & 0xFF) + ((a >> 8) & 0xFF) + (a & 0xFF));
        float sumB = Math.max(1, ((b >> 16) & 0xFF) + ((b >> 8) & 0xFF) + (b & 0xFF));
        float d = 0;
        for (int s = 0; s <= 16; s += 8) d += Math.abs(((a >> s) & 0xFF) / sumA - ((b >> s) & 0xFF) / sumB);
        return d;
    }

    /** Couleur de la liste qui ressemble le plus à celle-ci : la teinte compte autant que la luminosité. */
    static int nearest(int[] colors, int color) {
        int best = 0;
        float least = Float.MAX_VALUE;
        for (int i = 0; i < colors.length; i++) {
            float d = distance(colors[i], color) + 1200 * hue(colors[i], color) * luminance(color);
            if (d < least) {
                least = d;
                best = i;
            }
        }
        return best;
    }

    static int distance(int a, int b) {
        return Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)) + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF));
    }
}
