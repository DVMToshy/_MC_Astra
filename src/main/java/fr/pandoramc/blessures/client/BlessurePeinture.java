package fr.pandoramc.blessures.client;

import java.util.List;

import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Garrots;
import fr.pandoramc.blessures.Impact;

/**
 * Peint les marques (bleus, coupures, balles, morsures) sur l'image d'un skin. Les distances sont en pixels de skin classique,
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
    /** Passe d'animation : seul le sang qui coule est dessiné, à cet instant (en secondes) ; -1 = marques fixes. */
    private float temps = -1;
    private int intensite = 0;
    /** Demi-longueur d'une coupure, rayon d'un bleu, d'une balle et d'une morsure, de légère à très grave. */
    private static final float[] COUPURE = {0.8F, 1.7F, 2.9F, 4.3F}, BLEU = {1.1F, 1.9F, 2.9F, 4.1F}, BALLE = {0.32F, 0.46F, 0.66F, 0.92F},
            MORSURE = {0.95F, 1.5F, 2.15F, 2.9F};
    private Blessure b;
    /** Décalage du pansement en pixels de skin, pour qu'il tienne entier sur la partie du corps. */
    private float dx, dy;

    private BlessurePeinture(int[] px, int res, boolean fin) {
        this.px = px;
        this.res = res;
        this.k = res / 64;
        this.fin = fin;
    }

    /** @param argb image carrée de {@code res} pixels (multiple de 64), modifiée ; {@code fin} = bras de 3 pixels */
    public static void peindre(int[] argb, int res, boolean fin, List<Blessure> marques) {
        peindre(argb, res, fin, marques, List.of());
    }

    public static void peindre(int[] argb, int res, boolean fin, List<Blessure> marques, List<Garrots.Membre> membres) {
        BlessurePeinture p = new BlessurePeinture(argb, res, fin);
        for (Garrots.Membre m : membres) if (m.noir() > 0) p.noircir(m.partie(), m.noir() / 100F);
        p.tout(marques);
        for (Garrots.Membre m : membres) if (m.serre()) p.garrot(m.partie());
    }

    /** Une plaie qui saigne dans la liste ? Alors {@link #saigner} a quelque chose à animer. */
    public static boolean saigne(List<Blessure> marques) {
        for (Blessure b : marques) if (b.saigne()) return true;
        return false;
    }

    /** Ajoute, sur une image déjà peinte, le sang qui coule à cet instant (en secondes) ; intensité de 1 (léger) à 3 (fort). */
    public static void saigner(int[] argb, int res, boolean fin, List<Blessure> marques, float temps, int intensite) {
        BlessurePeinture p = new BlessurePeinture(argb, res, fin);
        p.temps = temps;
        p.intensite = Math.max(1, Math.min(3, intensite)) - 1;
        p.tout(marques.stream().filter(Blessure::saigne).toList());
    }

    private void tout(List<Blessure> marques) {
        for (Blessure b : marques) {
            if (temps >= 0 || !b.a(Blessure.DESINFECTEE) || b.stade() > 2 || b.partie() < 0 || b.partie() >= TEXTURE.length) continue;
            this.b = b;
            antiseptique();
        }
        for (Blessure b : marques) {
            if (b.infection() == 0 || b.partie() < 0 || b.partie() >= TEXTURE.length) continue;
            this.b = b;
            infection();
        }
        // Les bleus dessous, puis les coupures, les balles et les morsures.
        for (int type = Blessure.BLEU; type < Blessure.TYPES; type++) {
            for (Blessure b : marques) {
                if (b.type() != type || b.partie() < 0 || b.partie() >= TEXTURE.length) continue;
                this.b = b;
                imbibe();
                switch (type) {
                    case Blessure.BLEU -> bleu();
                    case Blessure.COUPURE -> coupure();
                    case Blessure.MORSURE -> morsure();
                    case Blessure.FRACTURE -> fracture();
                    default -> balle();
                }
                if (b.a(Blessure.RECOUSUE)) points();
                if (b.infection() > 0) pus();
            }
        }
        // Les soins posés, par-dessus toutes les marques.
        if (temps < 0) {
            for (Blessure b : marques) {
                if (b.soins() == 0 || b.partie() < 0 || b.partie() >= TEXTURE.length) continue;
                this.b = b;
                soins();
                if (b.infection() > 0 && b.pansement() != 0) suinte();
                dx = dy = 0;
            }
            if (marques.stream().anyMatch(b -> b.infection() == 3)) fievre();
        }
    }

    // --- Les marques ------------------------------------------------------------------------

    /** Une blessure grave trempe la peau et les vêtements autour d'elle, une très grave les inonde ; nettoyée, plus rien. */
    private void imbibe() {
        if (b.taille() < 3 || b.stade() > 1 || b.type() == Blessure.BLEU || b.a(Blessure.DESINFECTEE) || b.pansement() != 0) return;
        boolean pire = b.taille() == 4;
        float r = pire ? 4.4F : 2.6F, bas = pire ? 1.9F : 1.4F;
        Forme tache = (x, y) -> {
            float d = dist(x, y > 0 ? y / bas : y * 1.6F) / r + (bruit(x * 0.8F, y * 0.45F, 21) - 0.5F) * 0.75F;
            return doux(1F - d, 0.3F);
        };
        float force = b.stade() == 0 ? 0.86F : 0.6F;
        trait(r * 1.3F, r * bas * 1.3F, b.stade() == 0 ? 0xFF6E0C0E : 0xFF4A1512, (x, y) -> force * tache.a(x, y));
        trait(r, r * bas, b.stade() == 0 ? 0xFF8E1214 : 0xFF571A15, (x, y) -> 0.7F * force * tache.a(x * 1.35F, y * 1.35F) * bruit(x * 1.5F, y * 0.9F, 22));
    }

    /** Ecchymose : violette, puis bleue, puis verte et jaune quand elle s'en va. */
    private void bleu() {
        float r = BLEU[b.taille() - 1];
        int s = Math.min(b.stade(), 3);
        int bord = new int[] {0xFF8E3A58, 0xFF5A4A86, 0xFF7C8A4A, 0xFFB09A4C}[s];
        int milieu = new int[] {0xFF5B2A66, 0xFF33396F, 0xFF56663F, 0xFF99884A}[s];
        float force = new float[] {0.72F, 0.74F, 0.5F, 0.26F}[s] * new float[] {0.6F, 0.85F, 1.08F, 1.22F}[b.taille() - 1];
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
        float demi = COUPURE[b.taille() - 1];
        boolean recousue = b.a(Blessure.RECOUSUE);
        float large = recousue ? 0.2F : new float[] {0.13F, 0.3F, 0.58F, 0.95F}[b.taille() - 1];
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
        if (b.taille() >= 3 && s == 0 && !recousue) trait(r, r, 0xFFC8443C, mul(fente.apply(-0.08F), 0.8F));
        trait(r, r, s == 0 ? 0xFF3A0506 : 0xFF2E0B08, mul(fente.apply(-large * 0.45F), 0.95F));
    }

    /** Balle : un trou rond et sombre, la chair autour, une auréole meurtrie et du sang qui coule. */
    private void balle() {
        float trou = BALLE[b.taille() - 1];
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
            for (int i = 0; i < 3 + b.taille() && !b.a(Blessure.DESINFECTEE); i++) {
                double a = hasard(30 + i) * Math.PI * 2;
                float d = trou * (2.2F + 2.6F * hasard(40 + i)), rr = 0.14F + 0.2F * hasard(50 + i);
                float cx = (float) Math.cos(a) * d, cy = (float) Math.sin(a) * d;
                trait(4, 4, s == 0 ? 0xFF8E1010 : 0xFF551510, (x, y) -> 0.85F * doux(1 - dist(x - cx, y - cy) / rr, 0.6F));
            }
        }
        if (b.a(Blessure.RECOUSUE)) {
            // Refermé : il ne reste qu'une fente sombre sous les points.
            trait(3, 3, 0xFFA83A34, rond(trou * 1.9F, 0.6F));
            trait(3, 3, 0xFF3A0A0A, (x, y) -> doux(1 - dist(x / (trou * 2F), y / 0.2F), 0.5F));
            return;
        }
        trait(3, 3, new int[] {0xFFB02420, 0xFF6B1D17, 0xFF6E2C22}[s], rond(trou * 1.9F, 0.95F));
        // Balle retirée : le trou est propre, on voit la chair au fond.
        if (b.a(Blessure.EXTRAITE)) trait(3, 3, new int[] {0xFF6E1414, 0xFF4A1210, 0xFF55201A}[s], rond(trou * 1.1F, 1F));
        else trait(3, 3, new int[] {0xFF1C0304, 0xFF240806, 0xFF3C1410}[s], rond(trou * 1.1F, 1F));
    }

    /** Morsure : deux arcs de trous de dents face à face, les crocs plus gros, la peau meurtrie autour. */
    private void morsure() {
        float rx = MORSURE[b.taille() - 1], ry = rx * 0.95F, dent = 0.17F + 0.035F * b.taille();
        int s = Math.min(b.stade(), 3), dents = 4 + b.taille() / 2;
        double angle = (hasard(1) - 0.5) * 1.1;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float r = rx + 1.2F;
        // Peau meurtrie, en anneau sous les dents.
        trait(r, r, new int[] {0xFF8A2A40, 0xFF6A3A5C, 0xFF9A6A50, 0xFFC08C7C}[s], (x, y) -> {
            float d = dist((x * cos + y * sin) / rx, (y * cos - x * sin) / ry);
            return new float[] {0.55F, 0.45F, 0.3F, 0.18F}[s] * (0.35F + 0.65F * Math.min(1, d)) * doux(1.5F - d + (bruit(x * 1.3F, y * 1.3F, 1) - 0.5F) * 0.5F, 0.7F);
        });
        // Les plus graves arrachent la peau entre les dents.
        if (b.taille() >= 3 && s < 3) {
            trait(r, r, new int[] {0xFFA81C1C, 0xFF63201A, 0xFFB0605A}[s], (x, y) ->
                    0.8F * doux((b.taille() == 4 ? 0.62F : 0.4F) - dist(x / rx, y / ry) + (bruit(x * 2F, y * 2F, 2) - 0.5F) * 0.6F, 0.3F));
        }
        for (int arc = -1; arc <= 1; arc += 2) {
            for (int i = 0; i < dents; i++) {
                double a = Math.PI * (0.2 + 0.6 * i / (dents - 1)) + (hasard(60 + i * 2 + arc) - 0.5) * 0.12;
                float ex = (float) Math.cos(a) * rx, ey = arc * (float) Math.sin(a) * ry;
                float cx = ex * cos - ey * sin, cy = ex * sin + ey * cos;
                boolean croc = i == 1 || i == dents - 2;
                float t = croc ? dent * 1.5F : dent;
                if (croc && s < 2 && (arc > 0 || b.taille() >= 3)) {
                    goutte(cx, cy, 0.8F + hasard(80 + i + arc) * (0.5F + 0.6F * b.taille()), s);
                }
                trait(r, r, new int[] {0xFFB02420, 0xFF6B1D17, 0xFFB0605A, 0xFFCB8A80}[s],
                        (x, y) -> (s == 3 ? 0.5F : 0.85F) * doux(1 - dist(x - cx, y - cy) / (t * 1.9F), 0.6F));
                if (s < 3) {
                    trait(r, r, new int[] {0xFF2A0405, 0xFF240806, 0xFF6E2C22}[s],
                            (x, y) -> doux(1 - dist(x - cx, y - cy) / (t * 1.15F), 0.5F));
                }
            }
        }
    }

    /** Fracture : la jambe enflée et violette ; ouverte, l'os brisé sort de la chair, avec ses éclats. */
    private void fracture() {
        int s = Math.min(b.stade(), 3);
        boolean ouverte = b.ouverte(), pire = b.taille() == 2 || b.taille() == 4;
        float r = pire ? 2.9F : 2.3F, force = new float[] {0.85F, 0.75F, 0.45F, 0.22F}[s];
        Forme enflure = (x, y) -> doux(1.05F - dist(x, y * 0.72F) / r + (bruit(x * 0.8F, y * 0.8F, 1) - 0.5F) * 0.45F, 0.5F);
        trait(r * 1.3F, r * 1.8F, new int[] {0xFF8A3450, 0xFF5C4478, 0xFF7C7A4A, 0xFFB09A5C}[s], (x, y) -> force * enflure.a(x, y));
        trait(r, r * 1.5F, new int[] {0xFF4C2258, 0xFF332F62, 0xFF565E40, 0xFF99844E}[s], (x, y) -> force * enflure.a(x * 1.5F, y * 1.4F) * (0.5F + 0.6F * bruit(x * 1.5F, y * 1.5F, 2)));
        float pente = hasard(1) > 0.5F ? 0.5F : -0.5F;
        if (!ouverte) {
            if (s > 1) return;
            // L'os déplacé pousse sous la peau : une bosse claire, son ombre dessous.
            trait(3, 3, 0xFF2A1430, (x, y) -> 0.75F * doux(1 - dist(x / 1.7F, (y - x * pente - 0.75F) / 0.5F), 0.6F));
            trait(3, 3, 0xFFE0A79C, (x, y) -> 0.7F * doux(1 - dist(x / 1.45F, (y - x * pente) / 0.55F), 0.7F));
            return;
        }
        if (s == 3) {
            trait(2, 2, 0xFFCB8A80, (x, y) -> 0.6F * doux(1 - dist(x / 1.6F, (y - x * pente) / 0.35F), 0.5F));
            return;
        }
        if (b.a(Blessure.RECOUSUE)) {
            trait(3, 3, 0xFFA83A34, (x, y) -> 0.7F * doux(1 - dist(x / 1.9F, y / 0.6F), 0.6F));
            trait(3, 3, 0xFF3A0A0A, (x, y) -> doux(1 - dist(x / 1.6F, y / 0.2F), 0.5F));
            return;
        }
        float plaie = pire ? 1.9F : 1.45F;
        if (s < 2) for (int i = 0; i < 3; i++) goutte((i - 1) * plaie * 0.6F, 0.4F, 2.4F + 2.6F * hasard(20 + i), s);
        Forme trou = (x, y) -> doux(1 - dist(x / plaie, y / (plaie * 0.8F)) + (bruit(x * 1.8F, y * 1.8F, 5) - 0.5F) * 0.6F, 0.35F);
        trait(4, 4, new int[] {0xFFA81C1C, 0xFF6B1D17, 0xFF7A3A30}[s], trou);
        trait(4, 4, new int[] {0xFF3A0506, 0xFF2E0B08, 0xFF4A1A14}[s], (x, y) -> 0.95F * trou.a(x * 1.45F, y * 1.45F));
        if (b.a(Blessure.EXTRAITE)) return;
        // Le bout de l'os, cassé en dents de scie, puis les éclats autour.
        os(0.1F, -0.15F, pire ? 1.75F : 1.3F, pire ? 0.52F : 0.42F, pente * 1.6F);
        for (int i = 0; i < (pire ? 4 : 2); i++) {
            double a = hasard(30 + i) * Math.PI * 2;
            os((float) Math.cos(a) * plaie * 0.85F, (float) Math.sin(a) * plaie * 0.7F, 0.42F + 0.2F * hasard(40 + i), 0.17F, hasard(50 + i) * 3);
        }
    }

    /** Morceau d'os de demi-longueur {@code l}, effilé et ébréché au bout. */
    private void os(float cx, float cy, float l, float w, float angle) {
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle), r = l + 0.5F;
        for (int c = 0; c < 3; c++) {
            float marge = c == 0 ? 0.16F : c == 1 ? 0 : -w * 0.45F;
            trait(Math.abs(cx) + r, Math.abs(cy) + r, c == 0 ? 0xFF4A1210 : c == 1 ? 0xFFD8C9A4 : 0xFFF6EEDA, (x, y) -> {
                float a = (x - cx) * cos + (y - cy) * sin, t = (y - cy) * cos - (x - cx) * sin;
                float bout = l + marge - Math.abs(a) - (a > 0 ? 0.5F * w * (1 + (float) Math.sin(t * 9 / w * 0.6F)) : 0);
                return Math.min(doux(bout / 0.14F, 1), doux((w + marge - Math.abs(t)) / 0.12F, 1));
            });
        }
    }

    // --- Les soins ------------------------------------------------------------------------------

    /** Fil noir de part et d'autre de la plaie refermée. */
    private void points() {
        boolean coupure = b.type() == Blessure.COUPURE;
        float demi = coupure ? COUPURE[b.taille() - 1] : b.type() == Blessure.BALLE ? 0.7F + 1.3F * BALLE[b.taille() - 1] : 1.5F;
        double angle = coupure ? (hasard(1) - 0.5) * 2.4 : 0;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float courbe = coupure ? (hasard(2) - 0.5F) * 0.22F : 0;
        int n = Math.max(3, Math.round(demi * 2 / 0.95F));
        float r = demi + 1.5F;
        int fil = b.stade() < 3 ? 0xFF14141C : 0xFF5A4A4A;
        for (int i = 0; i < n; i++) {
            float l = -demi * 0.86F + demi * 1.72F * i / (n - 1), t = courbe * (l * l / demi - demi * 0.4F), biais = (hasard(90 + i) - 0.5F) * 0.25F;
            trait(r, r, fil, (x, y) -> {
                float a = x * cos + y * sin - l, c = y * cos - x * sin - t;
                if (Math.abs(c) > 0.75F) return 0;
                float noeud = doux(1 - dist(a - biais * 0.6F, c - 0.6F) / 0.24F, 0.5F);
                return Math.max(noeud, 0.95F * doux(1 - Math.abs(a - biais * c) / 0.17F, 0.6F) * doux((0.75F - Math.abs(c)) / 0.2F, 1));
            });
        }
    }

    /** Teinte orangée de l'antiseptique, sous la plaie ; elle déborde un peu du pansement. */
    private void antiseptique() {
        float r = 1.5F + 0.55F * b.taille();
        trait(r * 1.4F, r * 1.4F, 0xFFB86A22, (x, y) -> 0.4F * doux(1.1F - dist(x, y * 1.15F) / r + (bruit(x * 0.8F, y * 0.8F, 11) - 0.5F) * 0.5F, 0.35F));
    }

    private void soins() {
        float t = b.taille();
        dx = dy = 0;
        switch (b.pansement()) {
            case Blessure.PANSEMENT -> pansement();
            case Blessure.BANDAGE -> bande(0xFFE6DDC8, 0xFFB9AC90, false);
            case Blessure.COMPRESSE -> compresse(1.15F + 0.32F * t);
            case Blessure.COMPRESSIF -> bande(0xFF8E8C62, 0xFF66653F, true);
            case Blessure.POMMADE -> pommade();
            case Blessure.ATTELLE -> attelle();
            case Blessure.GLACE -> {
                float r = 1.6F + 0.5F * t;
                trait(r, r, 0xFFCFE6F4, (x, y) -> 0.5F * doux(1 - dist(x, y) / r + (bruit(x, y, 12) - 0.5F) * 0.3F, 0.5F));
                trait(r, r, 0xFFFFFFFF, (x, y) -> bruit(x * 3.4F, y * 3.4F, 13) > 0.78F && dist(x, y) < r * 0.75F ? 0.7F : 0);
            }
            default -> {}
        }
        if (b.stade() >= 2 && b.aCouper()) {
            // Vieux pansement, jauni et taché de sang séché : il est temps de le couper.
            float r = rayon() + 0.9F;
            trait(r, r, 0xFF7C6640, (x, y) -> 0.55F * doux(1.1F - dist(x, y) / r, 0.3F) * (0.45F + 0.75F * bruit(x * 1.3F, y * 1.3F, 23)));
            if (b.pansement() != Blessure.ATTELLE) trait(r, r, 0xFF5A2A1C, (x, y) -> 0.75F * doux(0.75F - dist(x, y) / r + (bruit(x * 1.6F, y * 1.6F, 24) - 0.5F) * 0.7F, 0.35F));
        }
    }

    /** Rayon de la marque, que le pansement doit couvrir. */
    private float rayon() {
        int t = b.taille();
        return switch (b.type()) {
            case Blessure.COUPURE -> COUPURE[t - 1];
            case Blessure.MORSURE -> MORSURE[t - 1] + 0.3F;
            case Blessure.BALLE -> 0.6F + 1.4F * BALLE[t - 1];
            case Blessure.FRACTURE -> 1.9F;
            default -> BLEU[t - 1];
        };
    }

    /** Assez large pour faire le tour de n'importe quelle partie du corps. */
    private static final float TOUR = 32;

    /** Pansement adhésif : bande beige arrondie, coussinet au milieu, petits trous. */
    private void pansement() {
        boolean coupure = b.type() == Blessure.COUPURE;
        float l = Math.max(1.75F + 0.35F * b.taille(), rayon() + 0.35F);
        float h = coupure ? 0.68F + 0.1F * b.taille() : Math.max(0.68F + 0.1F * b.taille(), rayon() * 0.75F);
        // Collé dans le sens de la coupure.
        double angle = coupure ? (hasard(1) - 0.5) * 2.4 : (hasard(70) - 0.5) * 0.9;
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle), r = l + 0.6F;
        if (!coupure) caler(l, h + l * Math.abs(sin) * 0.8F);
        Forme bande = (x, y) -> doux((h - rect(x * cos + y * sin, y * cos - x * sin, l - h, 0)) / 0.18F, 1);
        trait(r, r, 0xFF6E4A34, (x, y) -> 0.35F * bande.a(x * 0.94F, (y - 0.12F) * 0.94F));
        trait(r, r, 0xFFDDB083, bande);
        trait(r, r, 0xFFEBC79F, (x, y) -> doux((h * 0.72F - rect(x * cos + y * sin, y * cos - x * sin, h * 0.35F, 0)) / 0.15F, 1));
        trait(r, r, 0xFFB98A5E, (x, y) -> {
            float a = x * cos + y * sin, c = y * cos - x * sin;
            if (Math.abs(a) < h * 1.25F || Math.abs(a) > l - 0.35F || Math.abs(c) > h * 0.7F) return 0;
            float ma = a - Math.round(a / 0.5F) * 0.5F, mc = c - Math.round(c / 0.5F) * 0.5F;
            return 0.8F * doux(1 - dist(ma, mc) / 0.15F, 0.7F);
        });
    }

    /** Carré de gaze blanche tenu par du ruban. */
    private void compresse(float base) {
        float c = Math.max(base, Math.min(b.partie() == Impact.TETE ? 2F : 2.9F, rayon() * (b.type() == Blessure.COUPURE ? 0.85F : 1) + 0.1F));
        caler(c + 0.6F, c + 0.3F);
        float r = c + 1;
        trait(r, r, 0xFF5A4A44, (x, y) -> 0.3F * doux((c + 0.12F - Math.max(Math.abs(x), Math.abs(y - 0.12F))) / 0.2F, 1));
        trait(r, r, 0xFFF1EFE9, (x, y) -> doux((c - Math.max(Math.abs(x), Math.abs(y))) / 0.15F, 1));
        // Trame du tissu.
        trait(r, r, 0xFFCFCBC0, (x, y) -> Math.max(Math.abs(x), Math.abs(y)) > c - 0.1F ? 0
                : 0.45F * Math.max(doux(1 - Math.abs(x - Math.round(x * 2) / 2F) / 0.12F, 0.8F), doux(1 - Math.abs(y - Math.round(y * 2) / 2F) / 0.12F, 0.8F)));
        tache(c * 0.55F);
        for (int i = -1; i <= 1; i += 2) {
            float cy = i * (c - 0.12F);
            trait(r, r + 0.5F, 0xFFE2D7B8, (x, y) -> 0.95F * doux((c + 0.65F - Math.abs(x)) / 0.12F, 1) * doux((0.33F - Math.abs(y - cy)) / 0.1F, 1));
        }
    }

    /** Bande enroulée autour du membre ; à la tête, elle passe au-dessus des yeux. */
    private void bande(int couleur, int ombre, boolean compressif) {
        if (b.face() > Impact.DOS) {
            compresse(1.4F + 0.3F * b.taille());
            return;
        }
        float h = Math.max(1.35F + 0.35F * b.taille(), rayon() * 0.9F), bas = 0;
        if (b.partie() == Impact.TETE) {
            h = Math.min(h, 1.2F);
            bas = 1.9F - b.v() * 8;
            if (Math.abs(bas) > 1.4F) compresse(1.1F + 0.15F * b.taille());
            dx = dy = 0;
        } else {
            caler(0, h);
        }
        float demi = h, y0 = bas, ry = Math.abs(bas) + h + 0.6F;
        trait(TOUR, ry, 0xFF4A3A34, (x, y) -> 0.35F * doux((demi + 0.3F - Math.abs(y - y0)) / 0.3F, 1));
        Forme bord = (x, y) -> doux((demi + (bruit(x * 0.9F, 0, 14) - 0.5F) * 0.25F - Math.abs(y - y0)) / 0.15F, 1);
        trait(TOUR, ry, couleur, bord);
        // Tours successifs, un peu de biais (la pente se referme en faisant le tour).
        trait(TOUR, ry, ombre, (x, y) -> {
            float p = (y - y0 + 0.35F * (float) Math.sin(x * Math.PI * 2 / 8)) / 0.95F;
            float f = p - (float) Math.floor(p);
            return bord.a(x, y) * (0.75F * doux(1 - f / 0.24F, 0.8F) + 0.14F * bruit(x * 5F, y * 5F, 15));
        });
        if (compressif) {
            // Tampon épais et boucle.
            float c = Math.min(1.25F, demi - 0.35F);
            trait(3, ry, 0xFFB5B38A, (x, y) -> doux((c - rect(x, y - y0, 0.5F, 0)) / 0.2F, 1));
            trait(4, ry, 0xFF2B2C28, (x, y) -> 0.9F * doux((0.22F - Math.abs(x - 2.1F)) / 0.1F, 1) * doux((demi * 0.7F - Math.abs(y - y0)) / 0.12F, 1));
        }
        if (Math.abs(bas) <= 1.4F) tache(compressif ? 0.75F : 0.6F + 0.14F * b.taille());
    }

    /** Un peu de sang a traversé le tissu, sauf sur un bleu ou une vieille plaie. */
    private void tache(float r) {
        if (b.type() == Blessure.BLEU || b.stade() > 1) return;
        trait(r * 1.5F, r * 1.5F, b.stade() == 0 ? 0xFFB03A34 : 0xFF8A4A3A, (x, y) -> (b.stade() == 0 ? 0.62F : 0.42F)
                * doux(1 - dist(x, y) / r + (bruit(x * 1.8F, y * 1.8F, 16) - 0.5F) * 0.7F, 0.6F));
    }

    /** Couche de crème brillante étalée au doigt. */
    private void pommade() {
        float r = 1.5F + 0.5F * b.taille();
        trait(r * 1.3F, r * 1.3F, 0xFFF4F1E6, (x, y) -> doux(1 - dist(x, y * 1.2F) / r + (bruit(x * 0.9F, y * 0.9F, 17) - 0.5F) * 0.7F, 0.45F)
                * (0.38F + 0.3F * bruit(x * 0.8F + y * 0.5F, y * 3.2F, 18)));
        trait(r, r, 0xFFFFFFFF, (x, y) -> 0.8F * doux(1 - dist(x + r * 0.3F, (y + r * 0.32F) * 2.2F) / (r * 0.38F), 0.8F));
    }

    /** Deux planchettes le long du membre, tenues par trois sangles. */
    private void attelle() {
        if (b.partie() < Impact.BRAS_DROIT || b.face() > Impact.DOS) {
            bande(0xFFE6DDC8, 0xFFB9AC90, false);
            return;
        }
        float milieu = 6 - b.v() * 12;
        for (int i = -1; i <= 1; i += 2) {
            float cx = i * 1.15F;
            trait(3, 12, 0xFF7A5630, (x, y) -> doux((0.62F - Math.abs(x - cx)) / 0.12F, 1) * doux((4.6F - Math.abs(y - milieu)) / 0.15F, 1));
            trait(3, 12, 0xFFC09058, (x, y) -> doux((0.46F - Math.abs(x - cx)) / 0.12F, 1) * doux((4.45F - Math.abs(y - milieu)) / 0.15F, 1)
                    * (0.75F + 0.25F * bruit(x * 6, y * 0.7F, 19)));
        }
        for (int i = -1; i <= 1; i++) {
            float cy = milieu + i * 3.1F;
            trait(TOUR, 12, 0xFFDCD3BE, (x, y) -> doux((0.6F - Math.abs(y - cy)) / 0.15F, 1));
            trait(TOUR, 12, 0xFFA89C82, (x, y) -> 0.7F * doux(1 - Math.abs(y - cy - 0.4F) / 0.18F, 0.7F));
        }
    }

    /** Décale le pansement (demi-côtés rx, ry) s'il dépassait en haut ou en bas ; la blessure reste dessous. */
    private void caler(float rx, float ry) {
        int[] t = TEXTURE[b.partie()];
        boolean tour = b.face() <= Impact.DOS, bras = b.partie() == Impact.BRAS_DROIT || b.partie() == Impact.BRAS_GAUCHE;
        dy = cale(b.v(), tour ? t[5] : t[6], ry);
        // Sur les côtés, il passe l'angle tout seul ; pas sur le dessus ni le dessous.
        dx = tour ? 0 : cale(b.u(), bras && fin ? 3 : t[4], rx);
    }

    private static float cale(float place, float longueur, float demi) {
        float c = place * longueur;
        return demi * 2 >= longueur ? longueur / 2 - c : Math.max(demi, Math.min(longueur - demi, c)) - c;
    }

    /** Distance au rectangle de demi-côtés a, b. */
    private static float rect(float x, float y, float a, float b) {
        return dist(Math.max(0, Math.abs(x) - a), Math.max(0, Math.abs(y) - b));
    }

    /** Peau rouge et gonflée autour de la plaie ; plus tard, des traînées rouges partent d'elle et le centre vire au violet. */
    private void infection() {
        int n = b.infection();
        float r = rayon() + 1.1F + 0.7F * n;
        trait(r * 1.3F, r * 1.3F, 0xFFC8382E, (x, y) -> (0.5F + 0.1F * n) * doux(1.1F - dist(x, y) / r + (bruit(x * 0.8F, y * 0.8F, 40) - 0.5F) * 0.5F, 0.6F));
        if (n >= 2) {
            float loin = r * 1.7F;
            trait(loin, loin, 0xFFA02A30, (x, y) -> {
                float d = dist(x, y), a = (float) Math.atan2(y, x);
                float rayons = (float) Math.pow(Math.abs(Math.cos(a * 3.5F + bruit(d * 0.7F, 0, 41) * 2.2F)), 14);
                return 0.75F * rayons * doux(1 - d / loin, 0.35F);
            });
        }
        if (n == 3) trait(r, r, 0xFF5A2A48, (x, y) -> 0.6F * doux(0.8F - dist(x, y) / r + (bruit(x * 1.1F, y * 1.1F, 42) - 0.5F) * 0.5F, 0.5F));
    }

    /** Pus jaunâtre sur la plaie elle-même. */
    private void pus() {
        int n = b.infection();
        float r = Math.max(0.7F, rayon() * 0.75F);
        trait(r * 1.4F, r * 1.4F, 0xFFC2A94A, (x, y) -> bruit(x * 1.7F, y * 1.7F, 43) > 0.74F - 0.06F * n ? 0.8F * doux(1.3F - dist(x, y) / r, 0.5F) : 0);
        trait(r * 1.4F, r * 1.4F, 0xFFE4D78C, (x, y) -> bruit(x * 1.7F, y * 1.7F, 43) > 0.84F - 0.06F * n ? 0.7F * doux(1.2F - dist(x, y) / r, 0.5F) : 0);
    }

    /** Le pansement d'une plaie infectée jaunit. */
    private void suinte() {
        float r = rayon() * 0.6F + 0.22F * b.infection();
        trait(r * 1.4F, r * 1.4F, 0xFFA89A3C, (x, y) -> 0.6F * doux(1.1F - dist(x, y) / r + (bruit(x * 1.4F, y * 1.4F, 44) - 0.5F) * 0.6F, 0.4F));
        trait(r, r, 0xFF7A4A2A, (x, y) -> 0.7F * doux(0.65F - dist(x, y) / r + (bruit(x * 1.6F, y * 1.6F, 45) - 0.5F) * 0.5F, 0.35F));
    }

    /** Visage d'un malade : teint pâle, joues rouges, yeux cernés, gouttes de sueur au front. */
    private void fievre() {
        membre(Impact.TETE, Impact.DEVANT);
        trait(4, 4, 0xFFC6CDB4, (x, y) -> 0.3F * doux(y + 2.2F, 1.2F));
        trait(4, 4, 0xFFC23A38, (x, y) -> 0.5F * doux(1 - dist((Math.abs(x) - 2.6F) / 1.3F, (y - 1.2F) / 0.75F), 0.6F));
        trait(4, 4, 0xFF5B3A58, (x, y) -> 0.6F * doux(1 - dist((Math.abs(x) - 2F) / 1.2F, (y - 0.45F) / 0.3F), 0.6F));
        for (int i = 0; i < 6; i++) {
            float cx = (hasard(60 + i) - 0.5F) * 7, cy = i < 4 ? -2.1F + 0.8F * hasard(70 + i) : 1.8F + 1.4F * hasard(70 + i);
            trait(4, 4, 0xFFE4F2FA, (x, y) -> 0.85F * doux(1 - dist((x - cx) / 0.2F, (y - cy) / 0.38F), 0.5F));
        }
    }

    /** Un membre entier : dessine autour du milieu de sa face avant. */
    private void membre(int partie, int face) {
        b = new Blessure(Blessure.BLEU, 1, partie, face, 0.5F, 0.5F, 977 + partie, 0, false, 0);
        dx = dy = 0;
    }

    /** Sang coupé : le noir part des doigts et remonte jusqu'au garrot, en veines puis d'un bloc. {@code n} de 0 à 1. */
    private void noircir(int partie, float n) {
        membre(partie, Impact.DEVANT);
        Forme front = (x, y) -> {
            float h = (y + 6) / 12;   // 0 en haut du membre, 1 au bout
            if (h < 0.12F) return 0;
            float veines = (float) Math.pow(1 - Math.abs(bruit(x * 0.9F, y * 0.35F, 31) - 0.5F) * 2, 5) * 0.55F;
            return n * 1.75F - (1 - h) + (bruit(x * 0.8F, y * 0.6F, 30) - 0.5F) * 0.35F + veines * Math.min(1, n * 3);
        };
        trait(TOUR, 6.5F, 0xFF4B2440, (x, y) -> 0.8F * doux(front.a(x, y) + 0.12F, 0.45F));
        trait(TOUR, 6.5F, 0xFF120E14, (x, y) -> 0.94F * doux(front.a(x, y) - 0.1F, 0.6F));
        membre(partie, Impact.BAS);
        trait(4, 4, 0xFF120E14, (x, y) -> Math.min(0.94F, 0.35F + 2 * n));
    }

    /** Sangle noire serrée en haut du membre, avec sa barre. */
    private void garrot(int partie) {
        membre(partie, Impact.DEVANT);
        float haut = -4.5F;
        trait(TOUR, 6, 0xFF17181B, (x, y) -> doux(1 - Math.abs(y - haut) / 0.62F, 0.2F));
        trait(TOUR, 6, 0xFF3A3D44, (x, y) -> 0.8F * doux(1 - Math.abs(y - haut + 0.3F) / 0.12F, 0.6F));
        trait(2, 6, 0xFFC4622A, (x, y) -> Math.abs(x) < 1.5F ? doux(1 - Math.abs(y - haut - x * 0.25F) / 0.27F, 0.4F) : 0);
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
        if (temps >= 0) {
            // Le sang descend, laisse une traînée brillante, puis elle s'éteint avant la goutte suivante.
            float h = hache(b.graine() * 31 + Math.round(cx * 97) + Math.round(longueur * 53));
            float p = (temps * (1 + 0.3F * intensite) / (2.8F + 2.2F * h) + h * 7) % 1;
            float lon = longueur * (1 + 0.5F * intensite) * (0.55F + 0.22F * b.taille()), large = 0.12F + 0.05F * b.taille() + 0.07F * intensite;
            float tete = Math.min(1.05F, p * 1.9F), eclat = p < 0.55F ? 1 : 1 - (p - 0.55F) / 0.45F;
            appliquer(Math.abs(cx) + 1, lon * 1.1F + Math.abs(cy) + 1, 0xFFC4201C, (x, y) -> {
                float t = (y - cy) / lon;
                if (y - cy < 0.3F || t > tete) return 0;
                float bout = doux(1 - (tete - t) * lon / 0.7F, 0.6F);
                float dx = x - cx - (bruit(0, y * 0.8F, 7) - 0.5F) * 0.35F;
                return eclat * (0.5F + 0.5F * bout) * doux(1 - Math.abs(dx) / (large + 0.14F * bout), 0.5F);
            });
            return;
        }
        if (b.a(Blessure.DESINFECTEE)) return;   // plaie nettoyée : plus de coulures
        trait(Math.abs(cx) + 1, longueur + Math.abs(cy) + 1, stade == 0 ? 0xFF8E1010 : 0xFF551510, (x, y) -> {
            float t = (y - cy) / longueur;
            if (t < 0 || t > 1.1F) return 0;
            float w = t > 0.88F ? 0.3F : 0.24F - 0.08F * t;
            float dx = x - cx - (bruit(0, y * 0.8F, 7) - 0.5F) * 0.35F;
            return 0.9F * doux(1 - Math.abs(dx) / w, 0.5F) * (1.1F - t * 0.3F);
        });
    }

    /** Coup de pinceau des marques fixes ; rien pendant l'animation du sang. */
    private void trait(float rx, float ry, int couleur, Forme forme) {
        if (temps < 0) appliquer(rx, ry, couleur, forme);
    }

    /** Un coup de pinceau dans le rectangle ±rx, ±ry autour de la marque, sur les deux couches du skin. */
    private void appliquer(float rx, float ry, int couleur, Forme forme) {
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
        cx += dx * k;
        float cy = b.v() * hauteur + dy * k;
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
