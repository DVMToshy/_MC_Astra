package fr.pandoramc.station;

import java.util.Random;

/**
 * Créateur de personnage : un skin Minecraft (64×64) fabriqué à partir de choix simples.
 * Le personnage est « en caleçon » : tout le détail est dans le visage (forme, yeux, sourcils,
 * nez, bouche, lèvres, marques), les cheveux, la barbe et le corps (ombres, reflets, anatomie).
 * Pur calcul de pixels (ARGB), sans dépendance au client : réutilisable plus tard pour
 * la création de personnage des joueurs à leur première connexion.
 */
public class CharacterLook {
    // --- Catalogue -------------------------------------------------------------------------

    public static final String[] SKIN_NAMES = {"Porcelaine", "Ivoire", "Pêche", "Rosée", "Beige", "Dorée", "Olive",
            "Mate", "Halée", "Caramel", "Cannelle", "Brune", "Ébène", "Ébène foncé"};
    private static final int[] SKIN_TONES = {0xFFF7E0D2, 0xFFF1CDB3, 0xFFEDBB9E, 0xFFE4A98C, 0xFFD9A47E,
            0xFFCF9A63, 0xFFB98A5E, 0xFFAE7A52, 0xFF9E6844, 0xFF8A5636, 0xFF74462B, 0xFF603822, 0xFF472818,
            0xFF341D12};

    public static final String[] FACES = {"Doux", "Ovale", "Carré", "Anguleux", "Rond"};

    public static final String[] EYES = {"Classiques", "Expressifs", "Grands", "En amande", "Plissés", "Fatigués",
            "Rieurs", "Perçants", "Fermés", "Tombants", "Vairons"};
    public static final String[] EYE_COLOR_NAMES = {"Marron foncé", "Marron", "Noisette", "Ambre", "Vert",
            "Vert d'eau", "Bleu", "Bleu clair", "Gris", "Noir", "Violet", "Rouge"};
    private static final int[] EYE_COLORS = {0xFF3B2414, 0xFF6B4223, 0xFF8C6A30, 0xFFB07A1E, 0xFF3F7F3A,
            0xFF4FA08C, 0xFF2F6DB5, 0xFF6AA8E0, 0xFF7F8C99, 0xFF1A1717, 0xFF6E3FA0, 0xFFA02A2A};

    public static final String[] BROWS = {"Naturels", "Fins", "Épais", "Arqués", "Froncés", "Inquiets",
            "Monosourcil", "Discrets", "Entaillé"};
    public static final String[] NOSES = {"Droit", "Petit", "Large", "Retroussé", "Aquilin", "Rond", "Fin"};
    public static final String[] MOUTHS = {"Neutre", "Sourire", "Grand sourire", "Pulpeuse", "Moue", "Sérieuse",
            "En coin", "Étonnée", "Fine"};
    public static final String[] LIP_NAMES = {"Naturelles", "Rosées", "Rouges", "Bordeaux", "Pâles", "Foncées"};
    private static final int[] LIP_TINTS = {0xFFB05A5E, 0xFFE0708A, 0xFFC0202E, 0xFF6A1424, 0xFFE8B8B0, 0xFF4A2024};
    private static final float[] LIP_AMOUNTS = {0.35F, 0.5F, 0.75F, 0.75F, 0.4F, 0.45F};
    public static final String[] MARKS = {"Aucun", "Rousseur", "Joues rosées", "Grain de beauté", "Cicatrice",
            "Balafre", "Cernes", "Rides", "Fossettes", "Pommettes"};

    public static final String[] HAIR = {"Chauve", "Rasé", "Court", "Raie de côté", "Mèche sur l'œil",
            "Frange droite", "Frange effilée", "Mi-long", "Long", "Carré", "Bouclés", "Afro", "Hérissé", "Crête",
            "Dégradé", "Queue haute", "Chignon", "Tresses", "Dégarni"};
    public static final String[] HAIR_COLOR_NAMES = {"Noir", "Brun noir", "Brun foncé", "Brun", "Châtain",
            "Châtain clair", "Blond foncé", "Blond", "Blond platine", "Roux", "Cuivré", "Auburn", "Gris", "Blanc",
            "Bleu nuit", "Rose"};
    private static final int[] HAIR_COLORS = {0xFF24201F, 0xFF2E1E15, 0xFF3F2A1C, 0xFF5A3A22, 0xFF7A5230,
            0xFF98703F, 0xFFB08A4A, 0xFFD6B160, 0xFFEAE0C0, 0xFFB5522A, 0xFFC86A30, 0xFF7E2F1F, 0xFF8C8C8C,
            0xFFE6E6E6, 0xFF2A3A6A, 0xFFE07AB5};

    public static final String[] BEARDS = {"Aucune", "De 3 jours", "Moustache", "Moustache fine", "Bouc",
            "Collier", "Courte", "Pleine", "Longue", "Favoris"};
    public static final String[] BODIES = {"Normale", "Athlétique", "Fine", "Ronde"};
    public static final String[] UNDERWEAR = {"Uni", "Rayé", "À carreaux", "À pois", "Boxer", "Uni et haut",
            "Boxer et haut"};
    public static final String[] COLOR_NAMES = {"Blanc", "Gris", "Noir", "Rouge", "Bordeaux", "Orange", "Jaune",
            "Vert", "Vert sapin", "Bleu ciel", "Bleu", "Marine", "Violet", "Marron"};
    private static final int[] COLORS = {0xFFEDEDED, 0xFF8C8F94, 0xFF2A2A2D, 0xFFD23B3B, 0xFF7A1F2B, 0xFFE8862E,
            0xFFE8C53A, 0xFF5BA84A, 0xFF2F5D3A, 0xFF6EC1E8, 0xFF2F64C7, 0xFF1F2E5C, 0xFF7B4BB0, 0xFF6B4528};

    // --- Choix (index dans les listes ci-dessus) -------------------------------------------

    public static final int SKIN = 0, FACE = 1, EYE = 2, EYE_COLOR = 3, BROW = 4, NOSE = 5, MOUTH = 6, LIP = 7,
            MARK = 8, HAIR_STYLE = 9, HAIR_COLOR = 10, BEARD = 11, BODY_SHAPE = 12, UNDERWEAR_STYLE = 13,
            UNDERWEAR_COLOR = 14;
    public static final int FIELDS = 15;
    private static final String[][] OPTIONS = {SKIN_NAMES, FACES, EYES, EYE_COLOR_NAMES, BROWS, NOSES, MOUTHS,
            LIP_NAMES, MARKS, HAIR, HAIR_COLOR_NAMES, BEARDS, BODIES, UNDERWEAR, COLOR_NAMES};

    public final int[] value = {4, 0, 0, 1, 0, 0, 0, 0, 0, 2, 3, 0, 0, 0, 11};
    public boolean slim = false;

    public static int count(int field) {
        return OPTIONS[field].length;
    }

    public String name(int field) {
        return OPTIONS[field][value[field]];
    }

    public void step(int field, int delta) {
        value[field] = Math.floorMod(value[field] + delta, count(field));
    }

    /** Couleur (ARGB) affichée pour un champ de couleur. */
    public int swatch(int field) {
        return switch (field) {
            case SKIN -> SKIN_TONES[value[SKIN]];
            case EYE_COLOR -> EYE_COLORS[value[EYE_COLOR]];
            case HAIR_COLOR -> HAIR_COLORS[value[HAIR_COLOR]];
            case LIP -> lipColor();
            default -> COLORS[value[field]];
        };
    }

    public CharacterLook copy() {
        CharacterLook copy = new CharacterLook();
        System.arraycopy(value, 0, copy.value, 0, FIELDS);
        copy.slim = slim;
        return copy;
    }

    public void randomize(Random random) {
        for (int i = 0; i < FIELDS; i++) value[i] = random.nextInt(count(i));
        slim = random.nextBoolean();
        // Quelques réglages plus probables, pour des PNJ crédibles.
        if (random.nextInt(2) == 0) value[MARK] = 0;
        if (random.nextInt(3) > 0) value[LIP] = slim ? random.nextInt(3) : 0;
        if (random.nextInt(8) > 0 && value[HAIR_COLOR] >= 14) value[HAIR_COLOR] = random.nextInt(12);
        if (random.nextInt(8) > 0 && value[EYE_COLOR] >= 10) value[EYE_COLOR] = random.nextInt(10);
        if (random.nextInt(6) > 0 && value[EYE] == 10) value[EYE] = random.nextInt(10);
        if (slim) {
            if (random.nextInt(5) > 0) value[BEARD] = 0;
            if (value[UNDERWEAR_STYLE] >= 5) value[BEARD] = 0;
            if (random.nextInt(3) > 0) value[UNDERWEAR_STYLE] = 5 + random.nextInt(2);
        } else {
            if (random.nextInt(2) == 0) value[BEARD] = 0;
            if (value[UNDERWEAR_STYLE] >= 5) value[UNDERWEAR_STYLE] -= 5;
        }
    }

    // --- Géométrie du skin -----------------------------------------------------------------

    /** Un pavé du modèle : position (u, v) dans l'image et dimensions largeur × hauteur × profondeur. */
    private record Box(int u, int v, int w, int h, int d) {}

    private enum Face { TOP, BOTTOM, RIGHT, FRONT, LEFT, BACK }

    private static final Face[] AROUND = {Face.RIGHT, Face.FRONT, Face.LEFT, Face.BACK};

    private static final Box HEAD = new Box(0, 0, 8, 8, 8);
    private static final Box HAT = new Box(32, 0, 8, 8, 8);
    private static final Box BODY = new Box(16, 16, 8, 12, 4);
    private static final Box JACKET = new Box(16, 32, 8, 12, 4);
    private static final Box RIGHT_LEG = new Box(0, 16, 4, 12, 4);
    private static final Box LEFT_LEG = new Box(16, 48, 4, 12, 4);

    private int[] px;
    private boolean[] hairMask;
    private Box rightArm;
    private Box leftArm;

    // Palette de peau : reflet, base, trois ombres.
    private int sHi;
    private int sBase;
    private int s1;
    private int s2;
    private int s3;
    // Palette de cheveux : du plus sombre (0) au plus clair (4).
    private final int[] h = new int[5];

    /** Les 64 × 64 pixels du skin (ARGB, 0 = transparent), ligne par ligne. */
    public int[] paint() {
        px = new int[64 * 64];
        hairMask = new boolean[64 * 64];
        int a = slim ? 3 : 4;
        rightArm = new Box(40, 16, a, 12, 4);
        leftArm = new Box(32, 48, a, 12, 4);

        int base = SKIN_TONES[value[SKIN]];
        float light = luminance(base);
        sBase = base;
        // Les peaux foncées ont des ombres et des reflets plus marqués, sinon les traits disparaissent.
        float dark = 1F - light;
        sHi = mix(base, 0xFFFFF1E0, 0.12F + 0.16F * dark);
        s1 = mix(shade(base, 0.9F - 0.06F * dark), 0xFFB04A50, 0.06F);
        s2 = mix(shade(base, 0.78F - 0.1F * dark), 0xFF8A3040, 0.1F);
        s3 = mix(shade(base, 0.62F - 0.14F * dark), 0xFF5A2030, 0.14F);
        int hc = HAIR_COLORS[value[HAIR_COLOR]];
        h[0] = mix(shade(hc, 0.55F), 0xFF10101A, 0.2F);
        h[1] = shade(hc, 0.76F);
        h[2] = hc;
        h[3] = mix(hc, 0xFFFFF4E0, 0.16F);
        h[4] = mix(hc, 0xFFFFFFFF, 0.34F);

        paintHead();
        paintTorso();
        paintArm(rightArm, true);
        paintArm(leftArm, false);
        paintLeg(RIGHT_LEG, true);
        paintLeg(LEFT_LEG, false);
        paintMarks(false);
        paintEyes();
        paintBrows();
        paintNose();
        paintMouth();
        paintMarks(true);
        paintUnderwear();
        paintBeard();
        paintHair();
        castHairShadow();
        return px;
    }

    private static int[] rect(Box b, Face f) {
        return switch (f) {
            case TOP -> new int[] {b.u + b.d, b.v, b.w, b.d};
            case BOTTOM -> new int[] {b.u + b.d + b.w, b.v, b.w, b.d};
            case RIGHT -> new int[] {b.u, b.v + b.d, b.d, b.h};
            case FRONT -> new int[] {b.u + b.d, b.v + b.d, b.w, b.h};
            case LEFT -> new int[] {b.u + b.d + b.w, b.v + b.d, b.d, b.h};
            case BACK -> new int[] {b.u + b.d + b.w + b.d, b.v + b.d, b.w, b.h};
        };
    }

    /** Pixel (fx, fy) d'une face. */
    private void dot(Box b, Face f, int fx, int fy, int color) {
        int[] r = rect(b, f);
        if (fx >= 0 && fx < r[2] && fy >= 0 && fy < r[3]) px[(r[1] + fy) * 64 + r[0] + fx] = color;
    }

    private int at(Box b, Face f, int fx, int fy) {
        int[] r = rect(b, f);
        if (fx < 0 || fx >= r[2] || fy < 0 || fy >= r[3]) return 0;
        return px[(r[1] + fy) * 64 + r[0] + fx];
    }

    /** Pixel du visage (face avant de la tête). */
    private void fc(int x, int y, int color) {
        dot(HEAD, Face.FRONT, x, y, color);
    }

    /** Même pixel sur les deux moitiés du visage (x et son symétrique). */
    private void fc2(int x, int y, int color) {
        fc(x, y, color);
        fc(7 - x, y, color);
    }

    private void fill(Box b, Face f, int color) {
        int[] r = rect(b, f);
        for (int x = 0; x < r[2]; x++) for (int y = 0; y < r[3]; y++) dot(b, f, x, y, color);
    }

    private static int shade(int argb, float factor) {
        int r = Math.clamp((int) (((argb >> 16) & 0xFF) * factor), 0, 255);
        int g = Math.clamp((int) (((argb >> 8) & 0xFF) * factor), 0, 255);
        int bl = Math.clamp((int) ((argb & 0xFF) * factor), 0, 255);
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t));
        int g = (int) (((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t));
        int bl = (int) ((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * t));
        return (a & 0xFF000000) | (Math.clamp(r, 0, 255) << 16) | (Math.clamp(g, 0, 255) << 8) | Math.clamp(bl, 0, 255);
    }

    private static float luminance(int c) {
        return (0.3F * ((c >> 16) & 0xFF) + 0.59F * ((c >> 8) & 0xFF) + 0.11F * (c & 0xFF)) / 255F;
    }

    // --- Tête ------------------------------------------------------------------------------

    private void paintHead() {
        for (Face f : AROUND) fill(HEAD, f, sBase);
        fill(HEAD, Face.TOP, sHi);
        fill(HEAD, Face.BOTTOM, s2);
        // Dessous de la mâchoire et nuque un peu plus sombres.
        for (int x = 0; x < 8; x++) {
            dot(HEAD, Face.BACK, x, 7, s1);
            dot(HEAD, Face.RIGHT, x, 7, s1);
            dot(HEAD, Face.LEFT, x, 7, s1);
        }
        // Oreilles (colonnes 3-4 du côté, rangées 3 à 5), le creux plus sombre.
        int[][] ear = {{s1, s1}, {s2, s3}, {s1, s2}};
        for (int y = 0; y < 3; y++) {
            for (int i = 0; i < 2; i++) {
                dot(HEAD, Face.RIGHT, 3 + i, 3 + y, ear[y][i]);
                dot(HEAD, Face.LEFT, 4 - i, 3 + y, ear[y][i]);
            }
            dot(HEAD, Face.RIGHT, 5, 3 + y, shade(sBase, 0.96F));
            dot(HEAD, Face.LEFT, 2, 3 + y, shade(sBase, 0.96F));
        }
        // Front et menton éclairés.
        fc(3, 1, sHi);
        fc(4, 1, sHi);
        fc(3, 7, mix(sBase, sHi, 0.5F));
        fc(4, 7, mix(sBase, sHi, 0.5F));
        // Forme du visage : ombres sur les bords, pommettes, mâchoire.
        switch (value[FACE]) {
            case 1 -> { // ovale
                for (int y = 2; y < 8; y++) fc2(0, y, s1);
                fc2(0, 6, s2);
                fc2(0, 7, s2);
                fc2(1, 7, s1);
            }
            case 2 -> { // carré
                for (int y = 2; y < 8; y++) fc2(0, y, s1);
                for (int x = 1; x < 7; x++) fc(x, 7, x == 3 || x == 4 ? sBase : s1);
                fc2(0, 7, s2);
                fill(HEAD, Face.BOTTOM, s3);
            }
            case 3 -> { // anguleux
                for (int y = 2; y < 5; y++) fc2(0, y, s1);
                for (int y = 5; y < 8; y++) fc2(0, y, s2);
                fc2(1, 5, sHi);
                fc2(1, 6, s1);
                fc2(1, 7, s1);
            }
            case 4 -> { // rond
                for (int y = 3; y < 7; y++) fc2(0, y, s1);
                fc2(1, 5, mix(sBase, sHi, 0.6F));
                fc2(1, 6, mix(sBase, sHi, 0.3F));
            }
            default -> { // doux
                for (int y = 2; y < 8; y++) fc2(0, y, s1);
                fc2(1, 7, s1);
            }
        }
        // Creux des orbites, juste au-dessus des yeux.
        fc2(1, 3, mix(sBase, s1, 0.5F));
        fc2(2, 3, mix(sBase, s1, 0.5F));
    }

    private void paintMarks(boolean after) {
        int mark = value[MARK];
        int scar = mix(sBase, 0xFFC07070, 0.5F);
        int scarDark = mix(sBase, 0xFF7A3030, 0.45F);
        if (!after) {
            switch (mark) {
                case 1 -> { // taches de rousseur (visage, épaules, bras)
                    int fr = mix(sBase, 0xFF8A4A28, 0.35F);
                    fc(1, 5, fr);
                    fc(2, 6, fr);
                    fc(5, 6, fr);
                    fc(6, 5, fr);
                    fc(2, 4, mix(sBase, fr, 0.5F));
                    for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
                        dot(BODY, f, 1, 1, fr);
                        dot(BODY, f, 6, 0, fr);
                        dot(BODY, f, 2, 2, fr);
                        dot(rightArm, f, 1, 1, fr);
                        dot(leftArm, f, 1, 2, fr);
                    }
                }
                case 2 -> { // joues rosées
                    int blush = mix(sBase, 0xFFE0606A, 0.28F);
                    fc2(1, 5, blush);
                    fc2(2, 5, mix(sBase, blush, 0.5F));
                }
                case 6 -> { // cernes
                    int bag = mix(s1, 0xFF6A4A70, 0.25F);
                    fc2(1, 5, bag);
                    fc2(2, 5, bag);
                }
                case 7 -> { // rides
                    fc2(0, 4, s2);
                    fc2(2, 6, s1);
                    for (int x = 2; x < 6; x++) fc(x, 1, s1);
                }
                case 9 -> { // pommettes marquées
                    fc2(1, 5, sHi);
                    fc2(1, 6, s1);
                    fc2(0, 6, s2);
                }
                default -> { }
            }
            return;
        }
        switch (mark) {
            case 3 -> fc(6, 6, mix(sBase, 0xFF3A2018, 0.6F)); // grain de beauté
            case 4 -> { // cicatrice sur l'œil droit
                fc(5, 1, scar);
                fc(5, 2, scarDark);
                fc(5, 5, scar);
                fc(6, 6, scarDark);
            }
            case 5 -> { // balafre sur la joue
                fc(0, 4, scar);
                fc(1, 5, scarDark);
                fc(1, 6, scar);
            }
            case 8 -> fc2(1, 6, s2); // fossettes
            default -> { }
        }
    }

    private void paintEyes() {
        int white = 0xFFF4F2EE;
        int whiteShade = 0xFFD8D6D4;
        int pupil = 0xFF151012;
        int lash = 0xFF2A1A18;
        int iris = EYE_COLORS[value[EYE_COLOR]];
        int irisDark = shade(iris, 0.65F);
        int irisLight = mix(iris, 0xFFFFFFFF, 0.3F);
        // Œil gauche : colonnes 1 (extérieur) et 2 (iris) ; l'œil droit est symétrique.
        switch (value[EYE]) {
            case 1, 10 -> { // expressifs (et vairons : un œil d'une autre couleur)
                fc2(1, 3, whiteShade);
                fc2(2, 3, irisDark);
                fc2(1, 4, white);
                fc2(2, 4, iris);
                if (value[EYE] == 10) {
                    int other = EYE_COLORS[(value[EYE_COLOR] + 4) % EYE_COLORS.length];
                    fc(5, 3, shade(other, 0.65F));
                    fc(5, 4, other);
                }
            }
            case 2 -> { // grands
                fc2(1, 3, irisDark);
                fc2(2, 3, pupil);
                fc2(1, 4, iris);
                fc2(2, 4, irisLight);
                fc2(0, 3, lash);
            }
            case 3 -> { // en amande, avec cils
                fc2(0, 3, lash);
                fc2(1, 3, lash);
                fc2(2, 3, mix(lash, sBase, 0.4F));
                fc2(1, 4, white);
                fc2(2, 4, iris);
            }
            case 4 -> { // plissés
                fc2(1, 3, s2);
                fc2(2, 3, s2);
                fc2(1, 4, s3);
                fc2(2, 4, irisDark);
            }
            case 5 -> { // fatigués : paupière lourde et cernes
                fc2(1, 3, s2);
                fc2(2, 3, s2);
                fc2(1, 4, whiteShade);
                fc2(2, 4, iris);
                fc2(1, 5, mix(s1, 0xFF6A4A70, 0.2F));
                fc2(2, 5, mix(s1, 0xFF6A4A70, 0.2F));
            }
            case 6 -> { // rieurs
                fc2(1, 4, s3);
                fc2(2, 3, s3);
                fc2(2, 4, mix(sBase, s1, 0.5F));
            }
            case 7 -> { // perçants
                fc2(1, 3, s3);
                fc2(2, 3, s3);
                fc2(1, 4, white);
                fc2(2, 4, irisDark);
            }
            case 8 -> { // fermés
                fc2(1, 4, s3);
                fc2(2, 4, s3);
                fc2(0, 4, mix(s3, lash, 0.5F));
            }
            case 9 -> { // tombants
                fc2(1, 3, s2);
                fc2(2, 3, s1);
                fc2(0, 4, s2);
                fc2(1, 4, white);
                fc2(2, 4, iris);
            }
            default -> { // classiques
                fc2(1, 3, s1);
                fc2(2, 3, s1);
                fc2(1, 4, white);
                fc2(2, 4, iris);
            }
        }
    }

    private void paintBrows() {
        int brow = luminance(h[2]) > 0.6F ? h[1] : h[2];
        int dark = luminance(h[2]) > 0.6F ? h[0] : h[1];
        int thin = mix(brow, sBase, 0.45F);
        switch (value[BROW]) {
            case 1 -> { // fins
                fc2(1, 2, thin);
                fc2(2, 2, thin);
            }
            case 2 -> { // épais
                fc2(0, 2, brow);
                fc2(1, 2, dark);
                fc2(2, 2, dark);
                fc2(1, 1, mix(brow, sBase, 0.5F));
            }
            case 3 -> { // arqués
                fc2(0, 3, thin);
                fc2(1, 2, brow);
                fc2(2, 2, brow);
            }
            case 4 -> { // froncés
                fc2(1, 2, brow);
                fc2(2, 3, dark);
            }
            case 5 -> { // inquiets
                fc2(1, 3, thin);
                fc2(2, 2, brow);
            }
            case 6 -> { // monosourcil
                for (int x = 1; x < 7; x++) fc(x, 2, x == 3 || x == 4 ? thin : brow);
            }
            case 7 -> { // discrets
                fc2(1, 2, mix(brow, sBase, 0.6F));
                fc2(2, 2, mix(brow, sBase, 0.6F));
            }
            case 8 -> { // entaillé (sourcil droit coupé)
                fc2(1, 2, brow);
                fc2(2, 2, brow);
                fc(5, 2, sHi);
            }
            default -> { // naturels
                fc2(1, 2, brow);
                fc2(2, 2, dark);
            }
        }
    }

    private void paintNose() {
        switch (value[NOSE]) {
            case 1 -> { // petit
                fc(3, 5, s1);
                fc(4, 5, s1);
            }
            case 2 -> { // large
                fc(3, 4, sHi);
                fc(2, 5, s1);
                fc(3, 5, s2);
                fc(4, 5, s2);
                fc(5, 5, s1);
            }
            case 3 -> { // retroussé
                fc(3, 4, sHi);
                fc(4, 4, sHi);
                fc(3, 5, s2);
                fc(4, 5, s2);
            }
            case 4 -> { // aquilin
                fc(4, 3, s1);
                fc(3, 4, sHi);
                fc(4, 4, s2);
                fc(3, 5, s1);
                fc(4, 5, s3);
            }
            case 5 -> { // rond
                fc(3, 4, sHi);
                fc(4, 4, sHi);
                fc(2, 5, s1);
                fc(3, 5, sHi);
                fc(4, 5, s1);
                fc(5, 5, s2);
            }
            case 6 -> { // fin
                fc(4, 4, s1);
                fc(4, 5, s2);
            }
            default -> { // droit
                fc(3, 4, sHi);
                fc(4, 4, s1);
                fc(3, 5, s1);
                fc(4, 5, s2);
            }
        }
    }

    private int lipColor() {
        int l = value[LIP];
        return mix(SKIN_TONES[value[SKIN]], LIP_TINTS[l], LIP_AMOUNTS[l]);
    }

    private void paintMouth() {
        int lip = lipColor();
        int lipDark = shade(lip, 0.72F);
        int lipLight = mix(lip, sHi, 0.35F);
        int teeth = 0xFFF0ECE4;
        switch (value[MOUTH]) {
            case 1 -> { // sourire
                fc2(2, 6, lipDark);
                fc2(3, 6, lip);
                fc2(3, 7, lipDark);
            }
            case 2 -> { // grand sourire
                fc2(2, 6, lipDark);
                fc2(3, 6, teeth);
                fc2(3, 7, lip);
            }
            case 3 -> { // pulpeuse
                fc2(2, 6, mix(lip, sBase, 0.5F));
                fc2(3, 6, lip);
                fc2(3, 7, lipLight);
            }
            case 4 -> { // moue
                fc2(3, 6, lipDark);
                fc2(2, 7, s2);
                fc2(3, 7, mix(sBase, lip, 0.3F));
            }
            case 5 -> { // sérieuse
                fc2(2, 6, mix(lipDark, sBase, 0.4F));
                fc2(3, 6, lipDark);
            }
            case 6 -> { // en coin
                fc(2, 6, mix(lipDark, sBase, 0.5F));
                fc(3, 6, lipDark);
                fc(4, 6, lipDark);
                fc(5, 5, lipDark);
                fc(3, 7, mix(sBase, lip, 0.3F));
            }
            case 7 -> { // étonnée
                fc2(3, 6, 0xFF3A1518);
                fc2(3, 7, lip);
            }
            case 8 -> fc2(3, 6, mix(lipDark, sBase, 0.45F)); // fine
            default -> { // neutre
                fc2(3, 6, lipDark);
                fc2(3, 7, mix(sBase, lip, 0.3F));
            }
        }
    }

    // --- Corps -----------------------------------------------------------------------------

    private void paintTorso() {
        for (Face f : AROUND) fill(BODY, f, sBase);
        fill(BODY, Face.TOP, sHi);
        fill(BODY, Face.BOTTOM, s2);
        Face fr = Face.FRONT;
        Face bk = Face.BACK;
        // Cou : ombre de la tête, creux entre les clavicules, clavicules éclairées.
        for (int x = 2; x < 6; x++) dot(BODY, fr, x, 0, s1);
        dot(BODY, fr, 3, 1, s1);
        dot(BODY, fr, 4, 1, s1);
        for (int x : new int[] {1, 2, 5, 6}) {
            dot(BODY, fr, x, 1, sHi);
            dot(BODY, fr, x, 2, mix(sBase, s1, 0.5F));
        }
        // Dos : omoplates, colonne, creux des reins.
        for (int x : new int[] {1, 2, 5, 6}) dot(BODY, bk, x, 2, sHi);
        dot(BODY, bk, 2, 4, s1);
        dot(BODY, bk, 5, 4, s1);
        for (int y = 2; y < 10; y++) {
            dot(BODY, bk, 3, y, mix(sBase, s1, 0.5F));
            dot(BODY, bk, 4, y, mix(sBase, s1, 0.5F));
        }
        dot(BODY, bk, 2, 9, s1);
        dot(BODY, bk, 5, 9, s1);
        // Côtés : un peu plus sombres vers l'arrière.
        for (int y = 0; y < 12; y++) {
            dot(BODY, Face.RIGHT, 0, y, s1);
            dot(BODY, Face.LEFT, 3, y, s1);
        }
        switch (value[BODY_SHAPE]) {
            case 1 -> { // athlétique : pectoraux et abdominaux
                for (int x : new int[] {1, 2, 5, 6}) {
                    dot(BODY, fr, x, 2, sHi);
                    dot(BODY, fr, x, 3, sBase);
                    dot(BODY, fr, x, 4, s2);
                }
                dot(BODY, fr, 3, 3, s1);
                dot(BODY, fr, 4, 3, s1);
                dot(BODY, fr, 3, 4, s1);
                dot(BODY, fr, 4, 4, s1);
                for (int x = 2; x < 6; x++) {
                    dot(BODY, fr, x, 5, x == 2 || x == 5 ? sHi : sBase);
                    dot(BODY, fr, x, 6, s1);
                    dot(BODY, fr, x, 7, x == 2 || x == 5 ? sHi : sBase);
                    dot(BODY, fr, x, 8, s1);
                }
                for (int y = 4; y < 10; y++) {
                    dot(BODY, fr, 0, y, s1);
                    dot(BODY, fr, 7, y, s1);
                }
                dot(BODY, fr, 1, 7, s1);
                dot(BODY, fr, 6, 7, s1);
                dot(BODY, fr, 3, 9, s2);
                for (int x : new int[] {1, 2, 5, 6}) dot(BODY, bk, x, 3, sHi);
            }
            case 2 -> { // fine
                for (int y = 1; y < 12; y++) {
                    dot(BODY, fr, 0, y, s1);
                    dot(BODY, fr, 7, y, s1);
                }
                dot(BODY, fr, 1, 5, s1);
                dot(BODY, fr, 6, 5, s1);
                dot(BODY, fr, 3, 8, s2);
            }
            case 3 -> { // ronde : ventre
                for (int x : new int[] {1, 2, 5, 6}) dot(BODY, fr, x, 4, s1);
                for (int x = 2; x < 6; x++) dot(BODY, fr, x, 6, sHi);
                for (int x = 1; x < 7; x++) dot(BODY, fr, x, 9, s1);
                for (int y = 4; y < 10; y++) {
                    dot(BODY, fr, 0, y, s1);
                    dot(BODY, fr, 7, y, s1);
                }
                dot(BODY, fr, 3, 8, s2);
            }
            default -> { // normale
                for (int x : new int[] {1, 2, 5, 6}) dot(BODY, fr, x, 4, s1);
                for (int y = 5; y < 10; y++) {
                    dot(BODY, fr, 0, y, s1);
                    dot(BODY, fr, 7, y, s1);
                }
                dot(BODY, fr, 3, 8, s2);
            }
        }
    }

    /** Bras : épaule éclairée, côté intérieur plus sombre, coude, main et doigts. */
    private void paintArm(Box arm, boolean right) {
        int w = arm.w;
        for (Face f : AROUND) fill(arm, f, sBase);
        fill(arm, Face.TOP, sHi);
        fill(arm, Face.BOTTOM, s1);
        int innerFront = right ? w - 1 : 0;
        int innerBack = right ? 0 : w - 1;
        int outerFront = right ? 0 : w - 1;
        for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
            int inner = f == Face.FRONT ? innerFront : innerBack;
            for (int x = 0; x < w; x++) dot(arm, f, x, 0, sHi);
            for (int y = 1; y < 9; y++) dot(arm, f, inner, y, mix(sBase, s1, 0.6F));
            dot(arm, f, inner, 5, s1);
            // Main : jointure, doigts séparés.
            dot(arm, f, inner, 8, s1);
            for (int x = 0; x < w; x++) dot(arm, f, x, 11, x % 2 == 0 ? s1 : sBase);
        }
        dot(arm, Face.FRONT, outerFront, 1, sHi);
        if (value[BODY_SHAPE] == 1) {
            dot(arm, Face.FRONT, 1, 3, sHi);
            dot(arm, Face.FRONT, 1, 4, sHi);
            dot(arm, Face.FRONT, 1, 5, s1);
        }
        // Côtés : intérieur (contre le corps) plus sombre.
        Face innerSide = right ? Face.LEFT : Face.RIGHT;
        for (int y = 1; y < 12; y++) for (int x = 0; x < 4; x++) dot(arm, innerSide, x, y, mix(sBase, s1, 0.7F));
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT}) {
            for (int x = 0; x < 4; x++) {
                dot(arm, f, x, 0, sHi);
                dot(arm, f, x, 11, x % 2 == 0 ? s1 : mix(sBase, s1, 0.5F));
            }
        }
    }

    /** Jambe : genou, tibia, cheville, orteils, plante du pied. */
    private void paintLeg(Box leg, boolean right) {
        for (Face f : AROUND) fill(leg, f, sBase);
        fill(leg, Face.TOP, sBase);
        fill(leg, Face.BOTTOM, mix(sBase, sHi, 0.3F));
        int inner = right ? 3 : 0;
        int outer = right ? 0 : 3;
        Face fr = Face.FRONT;
        for (int y = 3; y < 11; y++) dot(leg, fr, inner, y, mix(sBase, s1, 0.6F));
        // Genou.
        dot(leg, fr, 1, 6, sHi);
        dot(leg, fr, 2, 6, sHi);
        dot(leg, fr, 1, 7, s1);
        dot(leg, fr, 2, 7, s1);
        // Tibia, cheville.
        dot(leg, fr, right ? 1 : 2, 8, mix(sBase, sHi, 0.6F));
        dot(leg, fr, right ? 1 : 2, 9, mix(sBase, sHi, 0.4F));
        dot(leg, fr, outer, 10, s1);
        // Orteils.
        for (int x = 0; x < 4; x++) dot(leg, fr, x, 11, x % 2 == (right ? 1 : 0) ? s1 : mix(sBase, sHi, 0.4F));
        // Arrière : creux du genou, mollet.
        dot(leg, Face.BACK, 1, 6, s1);
        dot(leg, Face.BACK, 2, 6, s1);
        dot(leg, Face.BACK, 1, 8, sHi);
        dot(leg, Face.BACK, 2, 8, sHi);
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT, Face.BACK}) for (int x = 0; x < 4; x++) dot(leg, f, x, 11, s1);
        Face innerSide = right ? Face.LEFT : Face.RIGHT;
        for (int y = 0; y < 12; y++) for (int x = 0; x < 4; x++) dot(leg, innerSide, x, y, mix(sBase, s1, 0.7F));
    }

    // --- Caleçon ---------------------------------------------------------------------------

    /** Couleur du tissu en (x, y) d'une face, selon le motif choisi. */
    private int cloth(int x, int y, int c) {
        return switch (value[UNDERWEAR_STYLE]) {
            case 1 -> x % 2 == 0 ? mix(c, 0xFFFFFFFF, 0.45F) : c; // rayé
            case 2 -> ((x >> 1) + (y >> 1)) % 2 == 0 ? mix(c, 0xFFFFFFFF, 0.3F) : shade(c, 0.85F); // carreaux
            case 3 -> (x + y * 2) % 4 == 0 ? mix(c, 0xFFFFFFFF, 0.6F) : c; // pois
            default -> c;
        };
    }

    /** Lignes y0 à y1-1 des quatre côtés d'un pavé, en tissu (motif + ombres). */
    private void clothBand(Box b, int y0, int y1, int c) {
        for (Face f : AROUND) {
            int[] r = rect(b, f);
            float side = f == Face.RIGHT || f == Face.LEFT ? 0.9F : 1F;
            for (int x = 0; x < r[2]; x++) {
                for (int y = y0; y < Math.min(y1, r[3]); y++) dot(b, f, x, y, shade(cloth(x, y, c), side));
            }
        }
    }

    private void paintUnderwear() {
        int c = COLORS[value[UNDERWEAR_COLOR]];
        int style = value[UNDERWEAR_STYLE];
        boolean boxer = style == 4 || style == 6;
        boolean top = style >= 5;
        int band = luminance(c) > 0.55F ? shade(c, 0.6F) : mix(c, 0xFFFFFFFF, 0.55F);
        int fold = shade(c, 0.78F);
        // Ceinture élastique + bas du ventre.
        clothBand(BODY, 10, 12, c);
        for (Face f : AROUND) {
            int[] r = rect(BODY, f);
            for (int x = 0; x < r[2]; x++) dot(BODY, f, x, 10, band);
        }
        fill(BODY, Face.BOTTOM, fold);
        // Jambes.
        int length = boxer ? 3 : 5;
        for (Box leg : new Box[] {RIGHT_LEG, LEFT_LEG}) {
            boolean right = leg == RIGHT_LEG;
            clothBand(leg, 0, length, c);
            fill(leg, Face.TOP, fold);
            int inner = right ? 3 : 0;
            for (int y = 0; y < length; y++) dot(leg, Face.FRONT, inner, y, shade(cloth(inner, y, c), 0.82F));
            for (Face f : AROUND) {
                int[] r = rect(leg, f);
                for (int x = 0; x < r[2]; x++) {
                    dot(leg, f, x, length - 1, boxer ? band : shade(cloth(x, length - 1, c), 0.8F));
                }
            }
            if (!boxer) {
                // Plis du tissu.
                dot(leg, Face.FRONT, right ? 1 : 2, 1, mix(cloth(1, 1, c), 0xFFFFFFFF, 0.18F));
                dot(leg, Face.FRONT, right ? 2 : 1, 3, shade(cloth(2, 3, c), 0.82F));
                dot(leg, Face.BACK, 1, 0, mix(cloth(1, 0, c), 0xFFFFFFFF, 0.18F));
                dot(leg, Face.BACK, 2, 0, mix(cloth(2, 0, c), 0xFFFFFFFF, 0.18F));
            }
        }
        // Braguette.
        dot(RIGHT_LEG, Face.FRONT, 3, 0, fold);
        dot(RIGHT_LEG, Face.FRONT, 3, 1, fold);
        if (!boxer) dot(LEFT_LEG, Face.FRONT, 0, 0, mix(c, 0xFFFFFFFF, 0.5F));
        if (top) {
            // Brassière : bonnets, bande élastique, bretelles.
            clothBand(BODY, 2, 6, c);
            for (Face f : AROUND) {
                int[] r = rect(BODY, f);
                for (int x = 0; x < r[2]; x++) dot(BODY, f, x, 5, band);
            }
            dot(BODY, Face.FRONT, 3, 2, sBase);
            dot(BODY, Face.FRONT, 4, 2, sBase);
            dot(BODY, Face.FRONT, 3, 3, fold);
            dot(BODY, Face.FRONT, 4, 3, fold);
            for (int x : new int[] {1, 2, 5, 6}) dot(BODY, Face.FRONT, x, 4, fold);
            for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
                for (int y = 0; y < 2; y++) {
                    dot(BODY, f, 1, y, band);
                    dot(BODY, f, 6, y, band);
                }
            }
        }
    }

    // --- Cheveux et barbe ------------------------------------------------------------------

    private static final int[] STRAND = {0, -1, 0, 1, 0, 0, -1, 1};

    /** Teinte d'une mèche : reflet en haut, pointes sombres, variations par colonne. */
    private int hairShade(int x, int y, int len, int seed) {
        int s = STRAND[(x + seed) & 7];
        if (y == 0) s += 1;
        if (y == 1 && (x + seed) % 3 != 0) s += 1;
        if (len > 1 && y == len - 1) s -= 1;
        return h[Math.clamp(2 + s, 0, 4)];
    }

    /** Teinte d'une boucle (cheveux bouclés, afro) : petites boucles rondes de 2 × 2 en quinconce. */
    private int curlShade(int x, int y) {
        int row = y >> 1;
        int cx = x + (row % 2 == 0 ? 0 : 1);
        int cell = (cx >> 1) * 3 + row * 5;
        int i = (cx & 1) + (y & 1) * 2;
        int[] curl = {3, 2, 2, 1};
        int s = curl[i];
        if (i == 0 && cell % 4 == 0) s = 4;
        if (i == 3 && cell % 3 == 0) s = 0;
        return h[s];
    }

    private void hairDot(Box b, Face f, int x, int y, int color) {
        int[] r = rect(b, f);
        if (x < 0 || x >= r[2] || y < 0 || y >= r[3]) return;
        px[(r[1] + y) * 64 + r[0] + x] = color;
        if (b == HEAD) hairMask[(r[1] + y) * 64 + r[0] + x] = true;
    }

    /**
     * Cheveux sur les côtés de la tête. {@code front} : nombre de rangées couvertes par colonne du visage ;
     * {@code side} : idem sur les côtés, de l'avant (0) vers l'arrière (7) ; {@code back} : à l'arrière.
     */
    private void hairSides(int[] front, int[] side, int[] back, boolean curly) {
        for (int x = 0; x < 8; x++) {
            for (int y = 0; y < front[x]; y++) {
                hairDot(HEAD, Face.FRONT, x, y, curly ? curlShade(x, y) : hairShade(x, y, front[x], 0));
            }
            int rightLen = side[7 - x];
            for (int y = 0; y < rightLen; y++) {
                hairDot(HEAD, Face.RIGHT, x, y, curly ? curlShade(x, y) : hairShade(x, y, rightLen, 3));
            }
            int leftLen = side[x];
            for (int y = 0; y < leftLen; y++) {
                hairDot(HEAD, Face.LEFT, x, y, curly ? curlShade(x + 1, y) : hairShade(x, y, leftLen, 5));
            }
            for (int y = 0; y < back[x]; y++) {
                hairDot(HEAD, Face.BACK, x, y, curly ? curlShade(x + 2, y) : hairShade(x, y, back[x], 2));
            }
        }
    }

    /** Dessus du crâne ; {@code part} = colonne de la raie (-1 = aucune), {@code fromRow} = début (arrière = 0). */
    private void hairTop(int part, int fromRow, boolean curly) {
        for (int x = 0; x < 8; x++) {
            for (int y = fromRow; y < 8; y++) {
                int color;
                if (curly) {
                    color = curlShade(x, y);
                } else if (x == part && y >= 2) {
                    color = mix(h[0], sBase, 0.35F);
                } else {
                    int s = STRAND[(x + 1) & 7] + (y >= 5 ? 1 : 0) - (y <= 1 ? 1 : 0);
                    color = h[Math.clamp(2 + s, 0, 4)];
                }
                hairDot(HEAD, Face.TOP, x, y, color);
            }
        }
    }

    /** Cheveux ras : mélange de peau et de cheveux, piqueté. */
    private void buzz(int[] front, int[] side, int[] back, boolean top) {
        for (Face f : AROUND) {
            for (int x = 0; x < 8; x++) {
                int len = switch (f) {
                    case FRONT -> front[x];
                    case RIGHT -> side[7 - x];
                    case LEFT -> side[x];
                    default -> back[x];
                };
                for (int y = 0; y < len; y++) {
                    hairDot(HEAD, f, x, y, mix(sBase, h[1], (x + y) % 2 == 0 ? 0.6F : 0.45F));
                }
            }
        }
        if (top) {
            for (int x = 0; x < 8; x++) {
                for (int y = 0; y < 8; y++) hairDot(HEAD, Face.TOP, x, y, mix(sHi, h[1], (x + y) % 2 == 0 ? 0.6F : 0.45F));
            }
        }
    }

    private static int[] all(int n) {
        return new int[] {n, n, n, n, n, n, n, n};
    }

    private void paintHair() {
        int[] shortSide = {4, 3, 2, 2, 2, 3, 4, 4};
        int[] shortBack = {4, 5, 5, 5, 5, 5, 5, 4};
        int[] slick = {2, 1, 1, 1, 1, 1, 1, 2};
        int[] tiedSide = {3, 2, 2, 2, 2, 3, 4, 5};
        switch (value[HAIR_STYLE]) {
            case 1 -> buzz(all(1), new int[] {3, 2, 2, 2, 2, 3, 4, 4}, all(5), true); // rasé
            case 2 -> { // court
                hairSides(slick, shortSide, shortBack, false);
                hairTop(-1, 0, false);
            }
            case 3 -> { // raie de côté
                hairSides(new int[] {3, 3, 2, 2, 1, 1, 1, 2}, shortSide, shortBack, false);
                hairTop(5, 0, false);
                for (int x = 0; x < 4; x++) hairDot(HAT, Face.FRONT, x, 0, hairShade(x, 0, 1, 0));
            }
            case 4 -> { // mèche sur l'œil
                hairSides(new int[] {5, 5, 4, 3, 2, 1, 1, 2}, new int[] {4, 3, 2, 2, 3, 3, 4, 4}, all(5), false);
                hairTop(6, 0, false);
                hairDot(HAT, Face.FRONT, 0, 1, h[3]);
                hairDot(HAT, Face.FRONT, 1, 0, h[3]);
            }
            case 5 -> { // frange droite
                hairSides(all(3), new int[] {5, 4, 3, 3, 4, 5, 6, 6}, all(6), false);
                hairTop(-1, 0, false);
            }
            case 6 -> { // frange effilée
                hairSides(new int[] {2, 3, 2, 3, 3, 2, 3, 2}, new int[] {5, 4, 3, 3, 4, 5, 5, 6}, all(6), false);
                hairTop(-1, 0, false);
                for (int x = 0; x < 8; x += 2) hairDot(HAT, Face.FRONT, x, 0, h[3]);
            }
            case 7 -> { // mi-long
                hairSides(new int[] {6, 2, 1, 1, 1, 1, 2, 6}, new int[] {7, 6, 6, 6, 6, 7, 7, 7}, all(7), false);
                hairTop(4, 0, false);
            }
            case 8 -> { // long
                hairSides(new int[] {8, 3, 1, 1, 1, 1, 3, 8}, all(8), all(8), false);
                hairTop(4, 0, false);
                int[] down = {6, 7, 8, 8, 8, 8, 7, 6};
                for (int x = 0; x < 8; x++) {
                    for (int y = 0; y < down[x]; y++) hairDot(JACKET, Face.BACK, x, y, hairShade(x, y + 2, down[x] + 2, 2));
                }
                for (int y = 0; y < 3; y++) {
                    hairDot(JACKET, Face.FRONT, 0, y, hairShade(0, y + 4, 7, 0));
                    hairDot(JACKET, Face.FRONT, 7, y, hairShade(7, y + 4, 7, 0));
                }
            }
            case 9 -> { // carré
                hairSides(new int[] {6, 2, 2, 2, 2, 2, 2, 6}, all(7), all(7), false);
                hairTop(-1, 0, false);
                for (Face f : new Face[] {Face.RIGHT, Face.LEFT, Face.BACK}) {
                    for (int x = 0; x < 8; x++) {
                        hairDot(HAT, f, x, 5, hairShade(x, 3, 7, 4));
                        hairDot(HAT, f, x, 6, hairShade(x, 6, 7, 4));
                    }
                }
                for (int y = 4; y < 7; y++) {
                    hairDot(HAT, Face.FRONT, 0, y, hairShade(0, y, 7, 0));
                    hairDot(HAT, Face.FRONT, 7, y, hairShade(7, y, 7, 0));
                }
            }
            case 10 -> { // bouclés
                hairSides(new int[] {3, 2, 2, 1, 2, 1, 2, 3}, new int[] {5, 4, 4, 4, 4, 5, 5, 5}, all(6), true);
                hairTop(-1, 0, true);
                for (int x = 0; x < 8; x++) {
                    for (int y = 0; y < 8; y++) if ((x + y) % 2 == 0) hairDot(HAT, Face.TOP, x, y, curlShade(x, y));
                    if (x % 2 == 0) hairDot(HAT, Face.FRONT, x, 0, curlShade(x, 0));
                    for (int y = 0; y < 4; y++) {
                        if ((x + y) % 2 == 1) {
                            hairDot(HAT, Face.RIGHT, x, y, curlShade(x, y));
                            hairDot(HAT, Face.LEFT, x, y, curlShade(x, y));
                            hairDot(HAT, Face.BACK, x, y, curlShade(x, y));
                        }
                    }
                }
            }
            case 11 -> { // afro
                hairSides(slick, new int[] {5, 4, 4, 4, 4, 5, 6, 6}, all(7), true);
                hairTop(-1, 0, true);
                for (int x = 0; x < 8; x++) {
                    for (int y = 0; y < 8; y++) hairDot(HAT, Face.TOP, x, y, curlShade(x + 3, y));
                    hairDot(HAT, Face.FRONT, x, 0, curlShade(x, 0));
                    if (x % 3 != 1) hairDot(HAT, Face.FRONT, x, 1, curlShade(x, 1));
                    for (int y = 0; y < 7; y++) {
                        if (x < 4 && y > 4) continue;
                        hairDot(HAT, Face.RIGHT, x, y, curlShade(x + 1, y));
                        hairDot(HAT, Face.LEFT, 7 - x, y, curlShade(x + 2, y));
                    }
                    for (int y = 0; y < 8; y++) hairDot(HAT, Face.BACK, x, y, curlShade(x + 4, y));
                }
                for (int y = 2; y < 5; y++) {
                    hairDot(HAT, Face.FRONT, 0, y, curlShade(0, y));
                    hairDot(HAT, Face.FRONT, 7, y, curlShade(7, y));
                }
            }
            case 12 -> { // hérissé
                hairSides(slick, shortSide, shortBack, false);
                hairTop(-1, 0, false);
                for (int x = 0; x < 8; x++) {
                    for (int y = 0; y < 8; y++) if ((x + y) % 2 == 0) hairDot(HAT, Face.TOP, x, y, (x + y) % 4 == 0 ? h[4] : h[3]);
                    if (x % 2 == 1) {
                        hairDot(HAT, Face.FRONT, x, 0, h[3]);
                        hairDot(HAT, Face.RIGHT, x, 0, h[2]);
                        hairDot(HAT, Face.LEFT, x, 0, h[2]);
                        hairDot(HAT, Face.BACK, x, 0, h[2]);
                    }
                }
            }
            case 13 -> { // crête
                buzz(all(0), new int[] {2, 2, 2, 2, 2, 3, 4, 4}, all(5), true);
                for (int y = 0; y < 8; y++) {
                    for (int x = 3; x <= 4; x++) {
                        hairDot(HEAD, Face.TOP, x, y, hairShade(x, 7 - y, 8, 1));
                        hairDot(HAT, Face.TOP, x, y, y % 2 == 0 ? h[4] : h[3]);
                    }
                }
                for (int x = 3; x <= 4; x++) {
                    hairDot(HEAD, Face.FRONT, x, 0, h[3]);
                    hairDot(HAT, Face.FRONT, x, 0, h[3]);
                    for (int y = 0; y < 4; y++) hairDot(HEAD, Face.BACK, x, y, hairShade(x, y, 4, 1));
                    hairDot(HAT, Face.BACK, x, 0, h[2]);
                }
            }
            case 14 -> { // dégradé : dessus long, côtés rasés
                buzz(all(0), new int[] {3, 3, 3, 3, 3, 4, 5, 5}, all(6), false);
                hairSides(new int[] {2, 2, 2, 1, 1, 1, 1, 2}, all(1), all(1), false);
                hairTop(-1, 0, false);
                for (int x = 1; x < 7; x++) {
                    for (int y = 3; y < 8; y++) if ((x + y) % 2 == 0) hairDot(HAT, Face.TOP, x, y, h[3]);
                    hairDot(HAT, Face.FRONT, x, 0, hairShade(x, 0, 1, 0));
                }
            }
            case 15 -> { // queue haute
                hairSides(slick, tiedSide, all(6), false);
                hairTop(-1, 0, false);
                for (int x = 3; x <= 4; x++) {
                    hairDot(HEAD, Face.BACK, x, 2, h[0]);
                    for (int y = 2; y < 8; y++) hairDot(HAT, Face.BACK, x, y, y == 2 ? h[0] : hairShade(x, y, 8, 0));
                    for (int y = 0; y < 5; y++) {
                        if (y == 4 && x == 4) continue;
                        hairDot(JACKET, Face.BACK, x, y, hairShade(x, y + 2, 7, 0));
                    }
                }
            }
            case 16 -> { // chignon
                hairSides(slick, tiedSide, all(6), false);
                hairTop(-1, 0, false);
                for (int x = 2; x <= 5; x++) {
                    for (int y = 0; y < 3; y++) hairDot(HAT, Face.TOP, x, y, curlShade(x, y));
                    for (int y = 0; y < 3; y++) hairDot(HAT, Face.BACK, x, y, (x == 2 || x == 5) && y != 1 ? h[1] : curlShade(x, y + 1));
                }
            }
            case 17 -> { // tresses sur les épaules
                hairSides(new int[] {7, 2, 1, 1, 1, 1, 2, 7}, all(8), all(8), false);
                hairTop(4, 0, false);
                for (int x : new int[] {1, 6}) {
                    for (int y = 0; y < 7; y++) {
                        int braid = y == 6 ? h[0] : y % 2 == 0 ? h[3] : h[1];
                        hairDot(JACKET, Face.FRONT, x, y, braid);
                    }
                }
                for (int x = 0; x < 8; x++) {
                    for (int y = 0; y < 3; y++) hairDot(JACKET, Face.BACK, x, y, hairShade(x, y + 5, 8, 2));
                }
            }
            case 18 -> { // dégarni : seulement l'arrière et les côtés
                hairSides(all(0), new int[] {0, 1, 2, 3, 3, 4, 4, 4}, all(5), false);
                for (int x = 0; x < 8; x++) {
                    for (int y = 0; y < 4; y++) {
                        if (y == 3 && x % 2 == 0) continue;
                        hairDot(HEAD, Face.TOP, x, y, hairShade(x, 3 - y, 4, 3));
                    }
                }
            }
            default -> { } // chauve
        }
    }

    /** Ombre portée des cheveux : la rangée de peau juste sous chaque mèche est assombrie. */
    private void castHairShadow() {
        for (Face f : AROUND) {
            int[] r = rect(HEAD, f);
            for (int x = 0; x < 8; x++) {
                int y = 0;
                while (y < 8 && hairMask[(r[1] + y) * 64 + r[0] + x]) y++;
                if (y > 0 && y < 8) {
                    int i = (r[1] + y) * 64 + r[0] + x;
                    px[i] = shade(px[i], 0.84F);
                }
            }
        }
    }

    private void paintBeard() {
        int beard = value[BEARD];
        if (beard == 0) return;
        if (beard == 1) { // barbe de 3 jours
            for (int x = 0; x < 8; x++) {
                for (int y = 5; y < 8; y++) {
                    boolean mouth = y == 6 && (x == 3 || x == 4) || y == 5 && (x == 3 || x == 4) || y == 7 && (x == 3 || x == 4) && value[MOUTH] != 0 && value[MOUTH] != 5 && value[MOUTH] != 8;
                    if (mouth) continue;
                    fc(x, y, mix(at(HEAD, Face.FRONT, x, y), h[1], (x + y) % 2 == 0 ? 0.42F : 0.28F));
                }
            }
            for (int i = 0; i < 4; i++) {
                for (int y = 4; y < 8; y++) {
                    dot(HEAD, Face.RIGHT, 7 - i, y, mix(sBase, h[1], (i + y) % 2 == 0 ? 0.4F : 0.25F));
                    dot(HEAD, Face.LEFT, i, y, mix(sBase, h[1], (i + y) % 2 == 0 ? 0.4F : 0.25F));
                }
            }
            fill(HEAD, Face.BOTTOM, mix(s2, h[1], 0.35F));
            return;
        }
        boolean mustache = beard == 2 || beard == 4 || beard >= 6 && beard <= 8;
        if (mustache) {
            for (int x = 2; x < 6; x++) fc(x, 5, x == 2 || x == 5 ? h[1] : hairShade(x, 0, 2, 0));
        }
        if (beard == 3) { // moustache fine
            fc(2, 5, mix(h[1], sBase, 0.5F));
            fc(3, 5, h[1]);
            fc(4, 5, h[1]);
            fc(5, 5, mix(h[1], sBase, 0.5F));
        }
        if (beard == 4) { // bouc
            for (int x = 2; x < 6; x++) fc(x, 7, hairShade(x, 1, 3, 1));
            fc(2, 6, h[1]);
            fc(5, 6, h[1]);
        }
        if (beard == 5 || beard >= 6 && beard <= 8) { // collier et barbes pleines : le long de la mâchoire
            for (int y = 4; y < 8; y++) fc2(0, y, hairShade(0, y - 4, 4, 2));
            for (int x = 1; x < 7; x++) fc(x, 7, hairShade(x, 1, 3, 1));
            for (int i = 0; i < 4; i++) {
                for (int y = 3 + (3 - i); y < 8; y++) {
                    dot(HEAD, Face.RIGHT, 7 - i, y, hairShade(i, y - 3, 5, 3));
                    dot(HEAD, Face.LEFT, i, y, hairShade(i, y - 3, 5, 5));
                }
            }
            fill(HEAD, Face.BOTTOM, h[1]);
        }
        if (beard >= 6 && beard <= 8) { // courte, pleine, longue
            fc2(1, 6, hairShade(1, 0, 3, 0));
            fc2(2, 6, hairShade(2, 0, 3, 0));
            fc2(1, 7, hairShade(1, 2, 3, 0));
            fc2(2, 7, hairShade(2, 2, 3, 0));
            if (beard >= 7) fc2(1, 5, hairShade(1, 1, 3, 0));
        }
        if (beard == 7) {
            for (int x = 2; x < 6; x++) dot(JACKET, Face.FRONT, x, 0, hairShade(x, 2, 3, 0));
        }
        if (beard == 8) {
            int[][] rows = {{1, 6}, {1, 6}, {2, 5}, {3, 4}};
            for (int y = 0; y < rows.length; y++) {
                for (int x = rows[y][0]; x <= rows[y][1]; x++) dot(JACKET, Face.FRONT, x, y, hairShade(x, y + 1, 5, 0));
            }
        }
        if (beard == 9) { // favoris
            for (int y = 3; y < 7; y++) fc2(0, y, hairShade(0, y - 3, 4, 2));
            fc2(1, 6, h[1]);
            for (int y = 2; y < 7; y++) {
                dot(HEAD, Face.RIGHT, 7, y, hairShade(7, y - 2, 5, 3));
                dot(HEAD, Face.RIGHT, 6, y, hairShade(6, y - 2, 5, 3));
                dot(HEAD, Face.LEFT, 0, y, hairShade(0, y - 2, 5, 5));
                dot(HEAD, Face.LEFT, 1, y, hairShade(1, y - 2, 5, 5));
            }
        }
    }
}
