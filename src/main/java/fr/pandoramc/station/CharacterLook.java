package fr.pandoramc.station;

import java.util.Random;

/**
 * Créateur de personnage : un skin Minecraft (64×64) fabriqué à partir de choix simples
 * (peau, yeux, bouche, cheveux, barbe, haut, bas, chaussures, accessoire, bras fins).
 * Pur calcul de pixels (ARGB), sans dépendance au client : réutilisable plus tard pour
 * la création de personnage des joueurs à leur première connexion.
 */
public class CharacterLook {
    // --- Catalogue -------------------------------------------------------------------------

    public static final String[] SKIN_NAMES = {"Porcelaine", "Claire", "Rosée", "Beige", "Dorée", "Olive", "Halée",
            "Caramel", "Brune", "Ébène"};
    private static final int[] SKIN_TONES = {0xFFF6DCCB, 0xFFEFC9A9, 0xFFE8B49A, 0xFFD9A27A, 0xFFD2A066, 0xFFB8875A,
            0xFFA86F48, 0xFF8D5A37, 0xFF6B4226, 0xFF46291A};

    public static final String[] EYES = {"Classiques", "Grands", "Plissés", "Endormis", "Rieurs", "Pupilles",
            "Sérieux", "Étonnés"};
    public static final String[] EYE_COLOR_NAMES = {"Marron", "Noisette", "Vert", "Bleu", "Gris", "Noir", "Violet"};
    private static final int[] EYE_COLORS = {0xFF5B3A1E, 0xFF8A6A2B, 0xFF3E8E41, 0xFF3A78C2, 0xFF7D8A96, 0xFF1E1E1E,
            0xFF7E3FA8};

    public static final String[] MOUTHS = {"Neutre", "Sourire", "Grand sourire", "Aucune"};

    public static final String[] HAIR = {"Chauve", "Court", "Mi-long", "Long", "Frange", "Raie de côté",
            "Hérissé", "Crête", "Queue de cheval", "Volumineux", "Chignon", "Tresses"};
    public static final String[] HAIR_COLOR_NAMES = {"Noir", "Brun foncé", "Brun", "Châtain", "Roux", "Auburn",
            "Blond", "Blond platine", "Gris", "Blanc", "Bleu", "Rose"};
    private static final int[] HAIR_COLORS = {0xFF1C1A19, 0xFF3B2618, 0xFF5A3A22, 0xFF7A5230, 0xFFB5522A,
            0xFF7E2F1F, 0xFFD8B25E, 0xFFEDE3C2, 0xFF8C8C8C, 0xFFE8E8E8, 0xFF3D6FD1, 0xFFE07AB5};

    public static final String[] BEARDS = {"Aucune", "Moustache", "Bouc", "Barbe courte", "Barbe longue"};

    public static final String[] TOPS = {"T-shirt", "Débardeur", "Chemise", "Pull", "Veste ouverte", "Tunique",
            "Plastron", "Tablier", "Gilet", "Sweat capuche", "Robe", "Manteau long"};
    public static final String[] BOTTOMS = {"Pantalon", "Short", "Jupe", "Avec ceinture", "Salopette",
            "Bermuda", "Pantalon rayé"};
    public static final String[] SHOES = {"Pieds nus", "Chaussures", "Bottes", "Sandales", "Baskets"};
    public static final String[] ACCESSORIES = {"Aucun", "Lunettes", "Bandeau", "Bonnet", "Chapeau", "Écharpe",
            "Cape", "Boucles", "Cicatrice", "Couronne", "Masque"};
    public static final String[] COLOR_NAMES = {"Blanc", "Gris", "Noir", "Rouge", "Bordeaux", "Orange", "Jaune",
            "Vert", "Vert sapin", "Bleu ciel", "Bleu", "Marine", "Violet", "Marron"};
    private static final int[] COLORS = {0xFFEDEDED, 0xFF8C8F94, 0xFF2A2A2D, 0xFFD23B3B, 0xFF7A1F2B, 0xFFE8862E,
            0xFFE8C53A, 0xFF5BA84A, 0xFF2F5D3A, 0xFF6EC1E8, 0xFF2F64C7, 0xFF1F2E5C, 0xFF7B4BB0, 0xFF6B4528};

    // --- Choix (index dans les listes ci-dessus) -------------------------------------------

    public static final int SKIN = 0, EYE = 1, EYE_COLOR = 2, MOUTH = 3, HAIR_STYLE = 4, HAIR_COLOR = 5, BEARD = 6,
            TOP = 7, TOP_COLOR = 8, BOTTOM = 9, BOTTOM_COLOR = 10, SHOE = 11, SHOE_COLOR = 12, ACCESSORY = 13,
            ACCESSORY_COLOR = 14;
    public static final int FIELDS = 15;
    private static final String[][] OPTIONS = {SKIN_NAMES, EYES, EYE_COLOR_NAMES, MOUTHS, HAIR, HAIR_COLOR_NAMES,
            BEARDS, TOPS, COLOR_NAMES, BOTTOMS, COLOR_NAMES, SHOES, COLOR_NAMES, ACCESSORIES, COLOR_NAMES};

    public final int[] value = {3, 0, 0, 1, 1, 2, 0, 0, 10, 0, 11, 1, 13, 0, 3};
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
        // Quelques réglages plus probables, pour des PNJ crédibles.
        if (random.nextInt(3) > 0) value[ACCESSORY] = 0;
        if (random.nextInt(2) == 0) value[BEARD] = 0;
        if (random.nextInt(4) > 0 && value[HAIR_COLOR] >= 10) value[HAIR_COLOR] = random.nextInt(8);
        if (random.nextInt(3) > 0) value[SHOE] = 1 + random.nextInt(count(SHOE) - 1);
        slim = random.nextBoolean();
    }

    // --- Dessin ----------------------------------------------------------------------------

    /** Un pavé du modèle : position (u, v) dans l'image et dimensions largeur × hauteur × profondeur. */
    private record Box(int u, int v, int w, int h, int d) {}

    private enum Face { TOP, BOTTOM, RIGHT, FRONT, LEFT, BACK }

    private static final Box HEAD = new Box(0, 0, 8, 8, 8);
    private static final Box HAT = new Box(32, 0, 8, 8, 8);
    private static final Box BODY = new Box(16, 16, 8, 12, 4);
    private static final Box JACKET = new Box(16, 32, 8, 12, 4);
    private static final Box RIGHT_LEG = new Box(0, 16, 4, 12, 4);
    private static final Box RIGHT_PANTS = new Box(0, 32, 4, 12, 4);
    private static final Box LEFT_LEG = new Box(16, 48, 4, 12, 4);
    private static final Box LEFT_PANTS = new Box(0, 48, 4, 12, 4);

    private int[] px;
    private Box rightArm;
    private Box rightSleeve;
    private Box leftArm;
    private Box leftSleeve;

    /** Les 64 × 64 pixels du skin (ARGB, 0 = transparent), ligne par ligne. */
    public int[] paint() {
        px = new int[64 * 64];
        int a = slim ? 3 : 4;
        rightArm = new Box(40, 16, a, 12, 4);
        rightSleeve = new Box(40, 32, a, 12, 4);
        leftArm = new Box(32, 48, a, 12, 4);
        leftSleeve = new Box(48, 48, a, 12, 4);

        int skin = SKIN_TONES[value[SKIN]];
        for (Box b : new Box[] {HEAD, BODY, rightArm, leftArm, RIGHT_LEG, LEFT_LEG}) shadedBox(b, skin);
        paintBottom(COLORS[value[BOTTOM_COLOR]]);
        paintShoes(COLORS[value[SHOE_COLOR]]);
        paintTop(COLORS[value[TOP_COLOR]]);
        paintFace(skin);
        paintHair(HAIR_COLORS[value[HAIR_COLOR]]);
        paintBeard(shade(HAIR_COLORS[value[HAIR_COLOR]], 0.9F));
        paintAccessory(COLORS[value[ACCESSORY_COLOR]]);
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

    private void set(int x, int y, int color) {
        if (x >= 0 && x < 64 && y >= 0 && y < 64) px[y * 64 + x] = color;
    }

    private int get(int x, int y) {
        return px[y * 64 + x];
    }

    /** Pixel (fx, fy) d'une face. */
    private void dot(Box b, Face f, int fx, int fy, int color) {
        int[] r = rect(b, f);
        if (fx >= 0 && fx < r[2] && fy >= 0 && fy < r[3]) set(r[0] + fx, r[1] + fy, color);
    }

    private void face(Box b, Face f, int color) {
        int[] r = rect(b, f);
        for (int x = 0; x < r[2]; x++) for (int y = 0; y < r[3]; y++) set(r[0] + x, r[1] + y, color);
    }

    /** Lignes {@code y0} à {@code y1 - 1} des quatre côtés (+ dessus / dessous si inclus). */
    private void band(Box b, int y0, int y1, int color) {
        for (Face f : new Face[] {Face.RIGHT, Face.FRONT, Face.LEFT, Face.BACK}) {
            int[] r = rect(b, f);
            int sideShade = f == Face.RIGHT || f == Face.LEFT ? 1 : 0;
            for (int x = 0; x < r[2]; x++) {
                for (int y = Math.max(0, y0); y < Math.min(r[3], y1); y++) {
                    set(r[0] + x, r[1] + y, sideShade == 1 ? shade(color, 0.92F) : color);
                }
            }
        }
        if (y0 <= 0) face(b, Face.TOP, shade(color, 1.04F));
        if (y1 >= b.h) face(b, Face.BOTTOM, shade(color, 0.85F));
    }

    private void shadedBox(Box b, int color) {
        band(b, 0, b.h, color);
    }

    private static int shade(int argb, float factor) {
        int r = Math.clamp((int) (((argb >> 16) & 0xFF) * factor), 0, 255);
        int g = Math.clamp((int) (((argb >> 8) & 0xFF) * factor), 0, 255);
        int bl = Math.clamp((int) ((argb & 0xFF) * factor), 0, 255);
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    // --- Visage ----------------------------------------------------------------------------

    private void paintFace(int skin) {
        int white = 0xFFF5F5F5;
        int dark = 0xFF1E1E1E;
        int iris = EYE_COLORS[value[EYE_COLOR]];
        int lid = shade(skin, 0.78F);
        int brow = shade(HAIR_COLORS[value[HAIR_COLOR]], 0.8F);
        Face f = Face.FRONT;
        // Nez discret.
        dot(HEAD, f, 3, 5, shade(skin, 0.92F));
        dot(HEAD, f, 4, 5, shade(skin, 0.92F));
        switch (value[EYE]) {
            case 1 -> { // grands
                eyes(white, iris, 3);
                eyes(white, shade(iris, 0.7F), 4);
            }
            case 2 -> { // plissés
                for (int x : new int[] {1, 2, 5, 6}) dot(HEAD, f, x, 4, shade(skin, 0.55F));
            }
            case 3 -> { // endormis
                for (int x : new int[] {1, 2, 5, 6}) dot(HEAD, f, x, 3, lid);
                eyes(white, iris, 4);
            }
            case 4 -> { // rieurs
                dot(HEAD, f, 1, 4, dark);
                dot(HEAD, f, 2, 3, dark);
                dot(HEAD, f, 5, 3, dark);
                dot(HEAD, f, 6, 4, dark);
            }
            case 5 -> { // pupilles seules
                dot(HEAD, f, 2, 4, iris);
                dot(HEAD, f, 5, 4, iris);
            }
            case 6 -> { // sérieux
                eyes(white, iris, 4);
                for (int x : new int[] {1, 2, 5, 6}) dot(HEAD, f, x, 3, brow);
            }
            case 7 -> { // étonnés
                eyes(white, white, 3);
                eyes(white, iris, 4);
                for (int x : new int[] {1, 2, 5, 6}) dot(HEAD, f, x, 2, brow);
            }
            default -> eyes(white, iris, 4);
        }
        int mouth = shade(skin, 0.68F);
        switch (value[MOUTH]) {
            case 0 -> {
                dot(HEAD, f, 3, 6, mouth);
                dot(HEAD, f, 4, 6, mouth);
            }
            case 1 -> {
                for (int x = 3; x <= 4; x++) dot(HEAD, f, x, 7, mouth);
                dot(HEAD, f, 2, 6, mouth);
                dot(HEAD, f, 5, 6, mouth);
            }
            case 2 -> {
                for (int x = 2; x <= 5; x++) dot(HEAD, f, x, 6, white);
                dot(HEAD, f, 3, 7, 0xFF7A2E2E);
                dot(HEAD, f, 4, 7, 0xFF7A2E2E);
            }
            default -> { }
        }
    }

    /** Œil gauche et droit sur une ligne : blanc à l'extérieur, iris à l'intérieur. */
    private void eyes(int white, int iris, int row) {
        dot(HEAD, Face.FRONT, 1, row, white);
        dot(HEAD, Face.FRONT, 2, row, iris);
        dot(HEAD, Face.FRONT, 5, row, iris);
        dot(HEAD, Face.FRONT, 6, row, white);
    }

    // --- Cheveux ---------------------------------------------------------------------------

    /** Couleur de cheveux avec de légers reflets, pour éviter un aplat. */
    private static int strand(int color, int x, int y) {
        if ((x * 3 + y * 5) % 7 == 0) return shade(color, 1.15F);
        if ((x + y * 2) % 5 == 0) return shade(color, 0.86F);
        return color;
    }

    private void hairDot(Box b, Face f, int fx, int fy, int color) {
        int[] r = rect(b, f);
        dot(b, f, fx, fy, strand(color, r[0] + fx, r[1] + fy));
    }

    /** Dessus du crâne + {@code front} lignes devant, {@code sides} sur les côtés, {@code back} derrière. */
    private void hairCap(Box b, int front, int sides, int back, int color) {
        for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) hairDot(b, Face.TOP, x, y, color);
        for (int x = 0; x < 8; x++) {
            for (int y = 0; y < front; y++) hairDot(b, Face.FRONT, x, y, color);
            for (int y = 0; y < sides; y++) {
                hairDot(b, Face.RIGHT, x, y, color);
                hairDot(b, Face.LEFT, x, y, color);
            }
            for (int y = 0; y < back; y++) hairDot(b, Face.BACK, x, y, color);
        }
    }

    private void paintHair(int c) {
        switch (value[HAIR_STYLE]) {
            case 1 -> hairCap(HEAD, 1, 3, 4, c);
            case 2 -> {
                hairCap(HEAD, 1, 6, 7, c);
                for (int y = 1; y <= 3; y++) {
                    hairDot(HEAD, Face.FRONT, 0, y, c);
                    hairDot(HEAD, Face.FRONT, 7, y, c);
                }
            }
            case 3 -> {
                hairCap(HEAD, 1, 8, 8, c);
                for (int y = 1; y <= 5; y++) {
                    hairDot(HEAD, Face.FRONT, 0, y, c);
                    hairDot(HEAD, Face.FRONT, 7, y, c);
                }
                for (int x = 0; x < 8; x++) for (int y = 0; y < 5; y++) hairDot(JACKET, Face.BACK, x, y, c);
            }
            case 4 -> hairCap(HEAD, 3, 4, 6, c);
            case 5 -> {
                hairCap(HEAD, 1, 4, 6, c);
                for (int x = 0; x <= 4; x++) hairDot(HEAD, Face.FRONT, x, 1, c);
                hairDot(HEAD, Face.FRONT, 0, 2, c);
                hairDot(HEAD, Face.FRONT, 1, 2, c);
            }
            case 6 -> {
                hairCap(HEAD, 1, 3, 4, c);
                for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) {
                    if ((x + y) % 2 == 0) hairDot(HAT, Face.TOP, x, y, c);
                }
                for (int x = 0; x < 8; x += 2) {
                    hairDot(HAT, Face.FRONT, x, 0, c);
                    hairDot(HAT, Face.RIGHT, x, 0, c);
                    hairDot(HAT, Face.LEFT, x, 0, c);
                    hairDot(HAT, Face.BACK, x, 0, c);
                }
            }
            case 7 -> {
                for (int y = 0; y < 8; y++) {
                    hairDot(HEAD, Face.TOP, 3, y, c);
                    hairDot(HEAD, Face.TOP, 4, y, c);
                    hairDot(HAT, Face.TOP, 3, y, c);
                    hairDot(HAT, Face.TOP, 4, y, c);
                }
                for (int y = 0; y < 6; y++) {
                    hairDot(HEAD, Face.BACK, 3, y, c);
                    hairDot(HEAD, Face.BACK, 4, y, c);
                }
                hairDot(HEAD, Face.FRONT, 3, 0, c);
                hairDot(HEAD, Face.FRONT, 4, 0, c);
            }
            case 8 -> {
                hairCap(HEAD, 1, 3, 5, c);
                for (int y = 5; y < 8; y++) {
                    hairDot(HAT, Face.BACK, 3, y, c);
                    hairDot(HAT, Face.BACK, 4, y, c);
                }
                for (int y = 0; y < 5; y++) {
                    hairDot(JACKET, Face.BACK, 3, y, c);
                    hairDot(JACKET, Face.BACK, 4, y, c);
                }
            }
            case 9 -> {
                hairCap(HEAD, 2, 5, 7, c);
                hairCap(HAT, 1, 5, 7, shade(c, 1.06F));
            }
            case 10 -> {
                hairCap(HEAD, 1, 3, 5, c);
                for (int x = 2; x <= 5; x++) {
                    for (int y = 2; y <= 5; y++) hairDot(HAT, Face.TOP, x, y, c);
                    for (int y = 0; y <= 2; y++) hairDot(HAT, Face.BACK, x, y, c);
                }
            }
            case 11 -> {
                hairCap(HEAD, 1, 8, 8, c);
                for (int y = 1; y < 8; y++) {
                    int braid = y % 2 == 0 ? shade(c, 0.8F) : c;
                    dot(HEAD, Face.FRONT, 0, y, braid);
                    dot(HEAD, Face.FRONT, 7, y, braid);
                }
                for (int y = 0; y < 6; y++) {
                    int braid = y % 2 == 0 ? shade(c, 0.8F) : c;
                    dot(JACKET, Face.BACK, 1, y, braid);
                    dot(JACKET, Face.BACK, 6, y, braid);
                }
            }
            default -> { }
        }
    }

    private void paintBeard(int c) {
        int beard = value[BEARD];
        if (beard == 1 || beard == 4) {
            for (int x = 2; x <= 5; x++) dot(HEAD, Face.FRONT, x, 5, c);
        }
        if (beard == 2) {
            dot(HEAD, Face.FRONT, 3, 7, c);
            dot(HEAD, Face.FRONT, 4, 7, c);
        }
        if (beard >= 3) {
            for (int x = 0; x < 8; x++) dot(HEAD, Face.FRONT, x, 7, c);
            for (int y = 4; y < 7; y++) {
                dot(HEAD, Face.FRONT, 0, y, c);
                dot(HEAD, Face.FRONT, 7, y, c);
            }
            for (int x = 0; x < 8; x++) {
                for (int y = 5; y < 8; y++) {
                    dot(HEAD, Face.RIGHT, x, y, x >= 4 ? c : get(rect(HEAD, Face.RIGHT)[0] + x, rect(HEAD, Face.RIGHT)[1] + y));
                    dot(HEAD, Face.LEFT, x, y, x < 4 ? c : get(rect(HEAD, Face.LEFT)[0] + x, rect(HEAD, Face.LEFT)[1] + y));
                }
            }
            face(HEAD, Face.BOTTOM, c);
        }
        if (beard == 4) {
            for (int x = 2; x <= 5; x++) for (int y = 0; y < 3; y++) dot(JACKET, Face.FRONT, x, y, c);
        }
    }

    // --- Vêtements -------------------------------------------------------------------------

    private void sleeves(int rows, int color) {
        band(rightArm, 0, rows, color);
        band(leftArm, 0, rows, color);
    }

    private void legs(int y0, int y1, int color) {
        band(RIGHT_LEG, y0, y1, color);
        band(LEFT_LEG, y0, y1, color);
    }

    private void overlayLegs(int y0, int y1, int color) {
        band(RIGHT_PANTS, y0, y1, color);
        band(LEFT_PANTS, y0, y1, color);
    }

    private void paintBottom(int c) {
        int dark = shade(c, 0.78F);
        switch (value[BOTTOM]) {
            case 1 -> legs(0, 6, c);
            case 2 -> {
                legs(0, 4, c);
                overlayLegs(0, 7, c);
            }
            case 3 -> {
                legs(0, 12, c);
                band(BODY, 11, 12, 0xFF5A3A22);
                dot(BODY, Face.FRONT, 3, 11, 0xFFE0B23C);
                dot(BODY, Face.FRONT, 4, 11, 0xFFE0B23C);
            }
            case 4 -> {
                legs(0, 12, c);
                for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
                    for (int x = 1; x <= 6; x++) for (int y = 5; y < 12; y++) dot(BODY, f, x, y, c);
                    for (int y = 0; y < 5; y++) {
                        dot(BODY, f, 1, y, c);
                        dot(BODY, f, 6, y, c);
                    }
                }
            }
            case 5 -> {
                legs(0, 8, c);
                legs(7, 8, dark);
            }
            case 6 -> {
                legs(0, 12, c);
                for (Box b : new Box[] {RIGHT_LEG, LEFT_LEG}) {
                    for (Face f : new Face[] {Face.FRONT, Face.BACK, Face.RIGHT, Face.LEFT}) {
                        for (int y = 0; y < 12; y += 1) {
                            dot(b, f, 1, y, dark);
                            dot(b, f, 3, y, dark);
                        }
                    }
                }
            }
            default -> legs(0, 12, c);
        }
    }

    private void paintShoes(int c) {
        switch (value[SHOE]) {
            case 1 -> legs(10, 12, c);
            case 2 -> {
                legs(7, 12, c);
                legs(7, 8, shade(c, 0.78F));
            }
            case 3 -> {
                for (Box b : new Box[] {RIGHT_LEG, LEFT_LEG}) {
                    face(b, Face.BOTTOM, c);
                    for (int x = 0; x < 4; x += 2) dot(b, Face.FRONT, x, 11, c);
                    dot(b, Face.FRONT, 1, 10, c);
                }
            }
            case 4 -> {
                legs(10, 12, c);
                legs(11, 12, 0xFFF0F0F0);
            }
            default -> { }
        }
    }

    private void paintTop(int c) {
        int trim = shade(c, 0.78F);
        int white = 0xFFF0F0F0;
        int skin = SKIN_TONES[value[SKIN]];
        switch (value[TOP]) {
            case 1 -> { // débardeur
                band(BODY, 0, 12, c);
                for (int x = 2; x <= 5; x++) {
                    dot(BODY, Face.FRONT, x, 0, skin);
                    dot(BODY, Face.BACK, x, 0, skin);
                }
            }
            case 2 -> { // chemise
                band(BODY, 0, 12, c);
                sleeves(10, c);
                for (int y = 2; y < 12; y += 3) dot(BODY, Face.FRONT, 4, y, trim);
                dot(BODY, Face.FRONT, 2, 0, white);
                dot(BODY, Face.FRONT, 5, 0, white);
                dot(BODY, Face.FRONT, 3, 0, skin);
                dot(BODY, Face.FRONT, 4, 0, skin);
            }
            case 3 -> { // pull
                band(BODY, 0, 12, c);
                sleeves(10, c);
                band(BODY, 11, 12, trim);
                band(rightArm, 9, 10, trim);
                band(leftArm, 9, 10, trim);
                for (int x = 2; x <= 5; x++) dot(BODY, Face.FRONT, x, 0, trim);
            }
            case 4 -> { // veste ouverte
                band(BODY, 0, 12, c);
                sleeves(10, c);
                for (int y = 0; y < 12; y++) {
                    dot(BODY, Face.FRONT, 3, y, white);
                    dot(BODY, Face.FRONT, 4, y, white);
                    dot(BODY, Face.FRONT, 2, y, trim);
                    dot(BODY, Face.FRONT, 5, y, trim);
                }
            }
            case 5 -> { // tunique
                band(BODY, 0, 12, c);
                sleeves(6, c);
                band(BODY, 8, 9, 0xFF5A3A22);
                overlayLegs(0, 5, c);
            }
            case 6 -> { // plastron
                band(BODY, 0, 12, c);
                sleeves(4, trim);
                band(rightSleeve, 0, 3, c);
                band(leftSleeve, 0, 3, c);
                for (int y = 0; y < 12; y++) {
                    dot(BODY, Face.FRONT, 0, y, trim);
                    dot(BODY, Face.FRONT, 7, y, trim);
                }
                for (int x = 0; x < 8; x++) {
                    dot(BODY, Face.FRONT, x, 0, trim);
                    dot(BODY, Face.FRONT, x, 11, trim);
                }
                dot(BODY, Face.FRONT, 2, 3, shade(c, 1.25F));
                dot(BODY, Face.FRONT, 5, 3, shade(c, 1.25F));
            }
            case 7 -> { // tablier
                band(BODY, 0, 12, c);
                sleeves(4, c);
                int apron = 0xFFE8DCC0;
                for (int x = 1; x <= 6; x++) for (int y = 3; y < 12; y++) dot(BODY, Face.FRONT, x, y, apron);
                for (int y = 0; y < 3; y++) {
                    dot(BODY, Face.FRONT, 1, y, apron);
                    dot(BODY, Face.FRONT, 6, y, apron);
                }
                for (int x = 0; x < 4; x++) for (int y = 0; y < 7; y++) {
                    dot(RIGHT_LEG, Face.FRONT, x, y, apron);
                    dot(LEFT_LEG, Face.FRONT, x, y, apron);
                }
                band(BODY, 7, 8, shade(apron, 0.8F));
            }
            case 8 -> { // gilet sur chemise blanche
                band(BODY, 0, 12, c);
                sleeves(10, white);
                for (int y = 0; y < 12; y++) {
                    dot(BODY, Face.FRONT, 3, y, white);
                    dot(BODY, Face.FRONT, 4, y, white);
                }
                for (int y = 3; y < 12; y += 3) dot(BODY, Face.FRONT, 2, y, trim);
            }
            case 9 -> { // sweat à capuche
                band(BODY, 0, 12, c);
                sleeves(10, c);
                for (int x = 0; x < 8; x++) for (int y = 0; y < 4; y++) dot(JACKET, Face.BACK, x, y, trim);
                for (int x = 2; x <= 5; x++) for (int y = 7; y < 10; y++) dot(BODY, Face.FRONT, x, y, trim);
                for (int y = 1; y < 4; y++) {
                    dot(BODY, Face.FRONT, 3, y, white);
                    dot(BODY, Face.FRONT, 4, y, white);
                }
            }
            case 10 -> { // robe
                band(BODY, 0, 12, c);
                sleeves(3, c);
                legs(0, 10, c);
                overlayLegs(0, 9, shade(c, 1.05F));
                for (int x = 2; x <= 5; x++) dot(BODY, Face.FRONT, x, 0, skin);
            }
            case 11 -> { // manteau long
                band(BODY, 0, 12, c);
                sleeves(10, c);
                overlayLegs(0, 8, c);
                for (int y = 0; y < 12; y++) dot(BODY, Face.FRONT, 4, y, trim);
                for (int y = 0; y < 8; y++) {
                    dot(RIGHT_PANTS, Face.FRONT, 3, y, trim);
                    dot(LEFT_PANTS, Face.FRONT, 0, y, trim);
                }
            }
            default -> { // t-shirt
                band(BODY, 0, 12, c);
                sleeves(4, c);
                dot(BODY, Face.FRONT, 3, 0, skin);
                dot(BODY, Face.FRONT, 4, 0, skin);
            }
        }
    }

    private void paintAccessory(int c) {
        int dark = shade(c, 0.75F);
        switch (value[ACCESSORY]) {
            case 1 -> { // lunettes
                for (int x : new int[] {1, 2, 5, 6}) {
                    dot(HAT, Face.FRONT, x, 3, c);
                    dot(HAT, Face.FRONT, x, 5, c);
                }
                for (int x : new int[] {0, 3, 4, 7}) dot(HAT, Face.FRONT, x, 4, c);
                for (int x = 0; x < 8; x++) {
                    dot(HAT, Face.RIGHT, x, 4, c);
                    dot(HAT, Face.LEFT, x, 4, c);
                }
            }
            case 2 -> band(HAT, 2, 3, c);
            case 3 -> {
                face(HAT, Face.TOP, c);
                band(HAT, 0, 3, c);
                band(HAT, 3, 4, dark);
            }
            case 4 -> {
                face(HAT, Face.TOP, dark);
                band(HAT, 0, 2, c);
                band(HAT, 2, 3, dark);
            }
            case 5 -> {
                band(JACKET, 0, 2, c);
                for (int y = 2; y < 7; y++) {
                    dot(JACKET, Face.FRONT, 1, y, dark);
                    dot(JACKET, Face.FRONT, 2, y, c);
                }
            }
            case 6 -> {
                face(JACKET, Face.BACK, c);
                for (int y = 0; y < 3; y++) {
                    dot(JACKET, Face.FRONT, 0, y, c);
                    dot(JACKET, Face.FRONT, 7, y, c);
                }
                face(JACKET, Face.TOP, c);
            }
            case 7 -> {
                dot(HEAD, Face.RIGHT, 4, 5, c);
                dot(HEAD, Face.LEFT, 3, 5, c);
            }
            case 8 -> {
                int scar = 0xFF8E3B3B;
                dot(HEAD, Face.FRONT, 6, 2, scar);
                dot(HEAD, Face.FRONT, 5, 3, scar);
                dot(HEAD, Face.FRONT, 6, 5, scar);
                dot(HEAD, Face.FRONT, 5, 6, scar);
            }
            case 9 -> {
                band(HAT, 1, 2, c);
                for (Face f : new Face[] {Face.FRONT, Face.BACK, Face.RIGHT, Face.LEFT}) {
                    for (int x = 0; x < 8; x += 2) dot(HAT, f, x, 0, c);
                }
                dot(HAT, Face.FRONT, 3, 1, 0xFFD23B3B);
            }
            case 10 -> band(HAT, 5, 8, c);
            default -> { }
        }
    }
}
