package fr.pandoramc.blessures.client;

import java.util.List;

import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Impact;

/**
 * Peint les marques (bleus, coupures, balles) sur l'image d'un skin. Les distances sont en pixels de skin classique,
 * quelle que soit la finesse de l'image. Une marque près d'une arête continue sur le côté voisin.
 */
public final class BlessurePeinture {
    /** Coin de chaque partie dans la texture (première couche, puis seconde), largeur, hauteur, profondeur. */
    private static final int[][] TEXTURE = {
            {0, 0, 32, 0, 8, 8, 8}, {16, 16, 16, 32, 8, 12, 4}, {40, 16, 40, 32, 4, 12, 4},
            {32, 48, 48, 48, 4, 12, 4}, {0, 16, 0, 32, 4, 12, 4}, {16, 48, 0, 48, 4, 12, 4}};

    /** Opacité d'un coup de pinceau, à (x, y) du centre de la marque. */
    private interface Forme {
        float a(float x, float y);
    }

    private final int[] px;
    private final int res;
    private final int k;
    private final boolean fin;
    private Blessure b;

    private BlessurePeinture(int[] px, int res, boolean fin) {
        this.px = px;
        this.res = res;
        this.k = res / 64;
        this.fin = fin;
    }

    /** @param argb image carrée de {@code res} pixels (multiple de 64), modifiée ; {@code fin} = bras de 3 pixels */
    public static void peindre(int[] argb, int res, boolean fin, List<Blessure> marques) {
        BlessurePeinture p = new BlessurePeinture(argb, res, fin);
        // Les bleus dessous, puis les coupures, puis les balles.
        for (int type = Blessure.BLEU; type <= Blessure.BALLE; type++) {
            for (Blessure b : marques) {
                if (b.type() != type || b.partie() < 0 || b.partie() >= TEXTURE.length) continue;
                p.b = b;
                switch (type) {
                    case Blessure.BLEU -> p.bleu();
                    case Blessure.COUPURE -> p.coupure();
                    default -> p.balle();
                }
            }
        }
    }

    // --- Les trois marques ------------------------------------------------------------------------

    /** Ecchymose : violette, puis bleue, puis verte et jaune quand elle s'en va. */
    private void bleu() {
        float r = 0.9F + 0.55F * b.taille();
        int s = Math.min(b.stade(), 3);
        int bord = new int[] {0xFF8E3A58, 0xFF5A4A86, 0xFF7C8A4A, 0xFFB09A4C}[s];
        int milieu = new int[] {0xFF5B2A66, 0xFF33396F, 0xFF56663F, 0xFF99884A}[s];
        float force = new float[] {0.72F, 0.74F, 0.5F, 0.26F}[s];
        Forme tache = (x, y) -> {
            float d = (float) Math.sqrt(x * x + y * y * 1.15F) / r + (bruit(x * 0.9F, y * 0.9F, 1) - 0.5F) * 0.55F;
            return doux(1.05F - d, 0.55F);
        };
        trait(r * 1.4F, r * 1.4F, bord, (x, y) -> force * tache.a(x, y));
        trait(r, r, milieu, (x, y) -> force * tache.a(x * 1.5F, y * 1.5F) * (0.55F + 0.6F * bruit(x * 1.6F, y * 1.6F, 2)));
        if (s == 0 && b.taille() >= 2) {
            // Petits vaisseaux éclatés.
            trait(r, r, 0xFF8C1C2C, (x, y) -> bruit(x * 3.2F, y * 3.2F, 3) > 0.76F ? 0.5F * tache.a(x * 1.2F, y * 1.2F) : 0);
        }
    }

    /** Coupure : une fente effilée, plus longue et plus ouverte selon la gravité, avec du sang qui coule. */
    private void coupure() {
        float demi = new float[] {0.9F, 1.7F, 2.6F, 3.7F}[b.taille() - 1];
        float large = new float[] {0.2F, 0.3F, 0.46F, 0.72F}[b.taille() - 1];
        double angle = (hasard(1) - 0.5) * 2.4;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float courbe = (hasard(2) - 0.5F) * 0.22F;
        int s = Math.min(b.stade(), 3);
        // Distance au milieu de la fente, 1 = au bord ; g grossit la fente.
        java.util.function.Function<Float, Forme> fente = g -> (x, y) -> {
            float l = x * cos + y * sin, t = y * cos - x * sin - courbe * (l * l / demi - demi * 0.4F);
            float bout = 1 - Math.abs(l) / (demi + g);
            if (bout <= 0) return 0;
            float w = large * (float) Math.sqrt(bout) * (0.75F + 0.5F * bruit(l * 2.2F, 0, 4)) + g;
            if (w <= 0) return 0;
            return doux(1 - Math.abs(t) / w, 0.45F);
        };
        float r = demi + 1.5F;
        if (s == 3) {
            trait(r, r, 0xFFD9908A, mul(fente.apply(0.08F), 0.5F));
            return;
        }
        if (s == 2) {
            trait(r, r, 0xFFC4645C, mul(fente.apply(0.3F), 0.45F));
            trait(r, r, 0xFF7A2E26, mul(fente.apply(0F), 0.75F));
            return;
        }
        trait(r, r, 0xFFB03A34, mul(fente.apply(0.55F), 0.42F));
        if (b.taille() >= 2) {
            int coulures = b.taille() - 1 + (hasard(5) > 0.5F ? 1 : 0);
            for (int i = 0; i < coulures; i++) {
                float l = (hasard(10 + i) - 0.5F) * 1.5F * demi;
                goutte(l * cos, l * sin, (0.8F + hasard(20 + i)) * b.taille(), s);
            }
        }
        trait(r, r, s == 0 ? 0xFF9C1414 : 0xFF5E1712, mul(fente.apply(0.16F), 0.95F));
        // Les plus graves sont ouvertes : on voit la chair, puis le fond sombre.
        if (b.taille() >= 3 && s == 0) trait(r, r, 0xFFC8443C, mul(fente.apply(-0.08F), 0.8F));
        trait(r, r, s == 0 ? 0xFF3A0506 : 0xFF2E0B08, mul(fente.apply(-large * 0.45F), 0.95F));
    }

    /** Balle : un trou rond et sombre, la chair autour, une auréole meurtrie et du sang qui coule. */
    private void balle() {
        float trou = 0.36F + 0.07F * b.taille();
        int s = Math.min(b.stade(), 3);
        if (s == 3) {
            trait(2, 2, 0xFFCB8A80, rond(0.75F, 0.55F));
            trait(2, 2, 0xFFA8605A, rond(0.4F, 0.4F));
            return;
        }
        trait(4, 4, s == 2 ? 0xFF8A5A4E : 0xFF7A2438, rond(trou * 3.6F, s == 2 ? 0.35F : 0.55F));
        if (s < 2) {
            for (int i = 0; i < 1 + b.taille() / 2; i++) {
                goutte((hasard(10 + i) - 0.5F) * trou * 1.6F, 0, 1.6F + hasard(20 + i) * 1.6F * b.taille(), s);
            }
            // Éclaboussures.
            for (int i = 0; i < 3 + b.taille(); i++) {
                double a = hasard(30 + i) * Math.PI * 2;
                float d = trou * (2.2F + 2.6F * hasard(40 + i)), rr = 0.14F + 0.2F * hasard(50 + i);
                float cx = (float) Math.cos(a) * d, cy = (float) Math.sin(a) * d;
                trait(4, 4, s == 0 ? 0xFF8E1010 : 0xFF551510, (x, y) -> 0.85F * doux(1 - dist(x - cx, y - cy) / rr, 0.6F));
            }
        }
        trait(3, 3, new int[] {0xFFB02420, 0xFF6B1D17, 0xFF6E2C22}[s], rond(trou * 1.9F, 0.95F));
        trait(3, 3, new int[] {0xFF1C0304, 0xFF240806, 0xFF3C1410}[s], rond(trou * 1.1F, 1F));
    }

    // --- Outils -----------------------------------------------------------------------------------

    private static Forme mul(Forme f, float m) {
        return (x, y) -> f.a(x, y) * m;
    }

    private Forme rond(float r, float force) {
        return (x, y) -> force * doux(1 - dist(x, y) / r + (bruit(x * 1.7F, y * 1.7F, 6) - 0.5F) * 0.4F, 0.5F);
    }

    /** Filet de sang qui descend depuis (cx, cy), fini par une goutte. */
    private void goutte(float cx, float cy, float longueur, int stade) {
        trait(Math.abs(cx) + 1, longueur + Math.abs(cy) + 1, stade == 0 ? 0xFF8E1010 : 0xFF551510, (x, y) -> {
            float t = (y - cy) / longueur;
            if (t < 0 || t > 1.1F) return 0;
            float w = t > 0.88F ? 0.3F : 0.24F - 0.08F * t;
            float dx = x - cx - (bruit(0, y * 0.8F, 7) - 0.5F) * 0.35F;
            return 0.9F * doux(1 - Math.abs(dx) / w, 0.5F) * (1.1F - t * 0.3F);
        });
    }

    /** Un coup de pinceau dans le rectangle ±rx, ±ry autour de la marque, sur les deux couches du skin. */
    private void trait(float rx, float ry, int couleur, Forme forme) {
        int[] t = TEXTURE[b.partie()];
        boolean bras = b.partie() == Impact.BRAS_DROIT || b.partie() == Impact.BRAS_GAUCHE;
        int w = (bras && fin ? 3 : t[4]) * k, h = t[5] * k, d = t[6] * k;
        boolean tour = b.face() <= Impact.DOS;
        int largeur = tour ? 2 * (w + d) : w, hauteur = tour ? h : d;
        float cx = switch (b.face()) {
            case Impact.DROITE -> b.u() * d;
            case Impact.DEVANT -> d + b.u() * w;
            case Impact.GAUCHE -> d + w + b.u() * d;
            case Impact.DOS -> d + w + d + b.u() * w;
            default -> b.u() * w;
        };
        float cy = b.v() * hauteur;
        int x0 = tour ? 0 : b.face() == Impact.HAUT ? d : d + w, y0 = tour ? d : 0;
        int demi = Math.min((int) Math.ceil(rx * k), largeur / 2);
        for (int y = Math.max(0, (int) (cy - ry * k)); y < Math.min(hauteur, cy + ry * k); y++) {
            for (int x = (int) cx - demi; x < (int) cx + demi; x++) {
                if (!tour && (x < 0 || x >= largeur)) continue;
                float a = forme.a((x + 0.5F - cx) / k, (y + 0.5F - cy) / k);
                if (a <= 0.01F) continue;
                int px = x0 + Math.floorMod(x, largeur), py = y0 + y;
                melange(t[0] * k + px, t[1] * k + py, couleur, a, false);
                melange(t[2] * k + px, t[3] * k + py, couleur, a, true);
            }
        }
    }

    /** Sur la seconde couche (veste, cheveux), seulement là où elle cache la première. */
    private void melange(int x, int y, int couleur, float a, boolean seconde) {
        int i = y * res + x, fond = px[i], alpha = fond >>> 24;
        if (seconde && alpha < 26) return;
        a = Math.min(1F, a);
        int r = 0;
        for (int s = 0; s <= 16; s += 8) {
            int de = fond >> s & 255, vers = couleur >> s & 255;
            r |= Math.round(de + (vers - de) * a) << s;
        }
        px[i] = (seconde ? alpha : 255) << 24 | r;
    }

    private static float dist(float x, float y) {
        return (float) Math.sqrt(x * x + y * y);
    }

    /** 0 si v est négatif, 1 à partir de {@code bord}, adouci entre les deux. */
    private static float doux(float v, float bord) {
        float t = Math.max(0, Math.min(1, v / bord));
        return t * t * (3 - 2 * t);
    }

    private float hasard(int n) {
        return hache(b.graine() * 31 + n);
    }

    private static float hache(int h) {
        h = (h ^ h >>> 16) * 0x45D9F3B;
        h = (h ^ h >>> 16) * 0x45D9F3B;
        return ((h ^ h >>> 16) & 0xFFFF) / 65536F;
    }

    /** Bruit doux de 0 à 1, propre à chaque marque. */
    private float bruit(float x, float y, int canal) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        int g = b.graine() * 31 + canal * 7919;
        float haut = hache(g + ix * 374761 + iy * 668265) * (1 - fx) + hache(g + (ix + 1) * 374761 + iy * 668265) * fx;
        float bas = hache(g + ix * 374761 + (iy + 1) * 668265) * (1 - fx) + hache(g + (ix + 1) * 374761 + (iy + 1) * 668265) * fx;
        return haut * (1 - fy) + bas * fy;
    }
}
