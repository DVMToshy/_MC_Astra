package fr.pandoramc.station;

import java.util.Random;

/**
 * Créateur de personnage : un skin en haute définition (128×128, soit un visage de 16×16 pixels)
 * fabriqué à partir de choix simples. Le personnage est en caleçon ; le détail est dans le visage
 * (forme, yeux, sourcils, nez, bouche, lèvres, marques), les cheveux, la barbe et le corps, avec
 * des ombres douces et un léger grain de peau, dans un style réaliste et sobre.
 * Pur calcul de pixels (ARGB), sans dépendance au client : réutilisable plus tard pour
 * la création de personnage des joueurs à leur première connexion.
 */
public class CharacterLook {
    /** Facteur de résolution : 2 = skin 128×128 (deux fois plus fin qu'un skin classique). */
    public static final int K = 2;
    public static final int RES = 64 * K;

    // --- Catalogue -------------------------------------------------------------------------

    public static final String[] SKIN_NAMES = {"Porcelaine", "Ivoire", "Pêche", "Rosée", "Beige", "Sable", "Dorée",
            "Olive", "Mate", "Halée", "Caramel", "Cannelle", "Brune", "Ébène", "Noisette", "Lait", "Rosée claire", "Abricot", "Miel", "Ambrée",
            "Cuivrée", "Bronze", "Moka", "Café", "Acajou", "Cacao", "Expresso", "Olive claire", "Olive foncée"};
    private static final int[] SKIN_TONES = {0xFFE9D6C6, 0xFFE0C8B2, 0xFFD9B79C, 0xFFD3AA92, 0xFFC4AE94,
            0xFFC9A27F, 0xFFBF9670, 0xFFA88B6A, 0xFF9C7A5C, 0xFF8C6A4E, 0xFF7A5A40, 0xFF674A34, 0xFF52392A,
            0xFF3E2B20, 0xFFAE8060, 0xFFF2E4D8, 0xFFEED0C4, 0xFFE0B494, 0xFFCC9E74, 0xFFB98A5C, 0xFFA8704A,
            0xFF94643E, 0xFF805438, 0xFF6E4630, 0xFF5E3A28, 0xFF4C3022, 0xFF3A261C, 0xFFC8B08A, 0xFF8A7454};

    public static final String[] FACES = {"Doux", "Ovale", "Carré", "Anguleux", "Rond", "Long", "Triangle", "Cœur",
            "Large", "Fin", "Mâchoire forte", "Menton fendu", "Joufflu", "Creusé", "Marqué", "Ovale long",
            "Pommettes hautes", "Front haut", "Rectangulaire", "Poupin"};

    public static final String[] EYES = {"Classiques", "Expressifs", "Grands", "En amande", "Plissés", "Fatigués",
            "Rieurs", "Perçants", "Fermés", "Tombants", "Vairons", "Ronds", "Bridés", "Maquillés", "Doux",
            "Étroits", "Écarquillés", "Clin d'œil", "Cils longs", "Regard de côté", "Inquiets", "Mi-clos", "Fardés",
            "Pétillants", "Cernés", "Yeux de chat"};
    public static final String[] EYE_COLOR_NAMES = {"Marron foncé", "Marron", "Noisette", "Ambre", "Vert",
            "Vert d'eau", "Bleu", "Bleu clair", "Gris", "Noir", "Violet", "Rouge", "Gris-bleu", "Vert olive", "Miel", "Bleu glacier", "Bleu acier", "Turquoise",
            "Émeraude", "Vert clair", "Noisette dorée", "Brun clair", "Chocolat", "Ambre clair", "Gris clair", "Lavande",
            "Or"};
    private static final int[] EYE_COLORS = {0xFF3B2A20, 0xFF5A4030, 0xFF7E6236, 0xFF9C7028, 0xFF4E7A44,
            0xFF4F8E80, 0xFF3C6A9E, 0xFF74A2CC, 0xFF7C8690, 0xFF221E1C, 0xFF6A4A8E, 0xFF8E3030, 0xFF6A8098,
            0xFF6A7240, 0xFFB08A3A, 0xFFA8CCE0, 0xFF5A7890, 0xFF3AA0A0, 0xFF2E8A52, 0xFF8AB060, 0xFF9C7A3A,
            0xFF8A6440, 0xFF4A3024, 0xFFC89040, 0xFFA8B0B8, 0xFF9A88C0, 0xFFC8A848};

    public static final String[] BROWS = {"Naturels", "Fins", "Épais", "Arqués", "Froncés", "Inquiets",
            "Monosourcil", "Discrets", "Entaillé", "Droits", "Épais arqués", "Courbés", "Clairsemés", "Courts",
            "Broussailleux", "Fins arqués", "Épais droits", "Tombants", "Haussés", "Asymétriques", "Rasés", "Plumes",
            "Carrés", "Pâles"};
    public static final String[] NOSES = {"Droit", "Petit", "Large", "Retroussé", "Aquilin", "Rond", "Fin", "Court",
            "Long", "Pointu", "Épaté", "Cassé", "Grec", "Bossu", "Mutin",
            "Large et plat", "Fin et long", "Arrondi", "Crochu", "Petit retroussé", "Boxeur", "Romain"};
    public static final String[] MOUTHS = {"Neutre", "Sourire", "Grand sourire", "Pulpeuse", "Moue", "Sérieuse",
            "En coin", "Étonnée", "Fine", "Boudeuse", "Triste", "Dents serrées", "Rictus", "Pincée", "Charnue",
            "Sourire timide", "Ouverte", "Langue tirée", "Grimace", "Lèvre mordue", "Sourire à gauche", "Sifflote",
            "Mince sourire", "Large"};
    public static final String[] LIP_NAMES = {"Naturelles", "Rosées", "Rouges", "Bordeaux", "Pâles", "Foncées", "Corail",
            "Prune", "Nude", "Cerise", "Mauve", "Brique", "Framboise", "Chocolat", "Pêche", "Rose vif", "Orangé", "Lilas", "Noir", "Rose poudré", "Bronze"};
    private static final int[] LIP_TINTS = {0xFF9A6A62, 0xFFC9798A, 0xFFB02A36, 0xFF6A1E2A, 0xFFD8B0A8, 0xFF4A2A28,
            0xFFE0705A, 0xFF5A2440, 0xFFC89880, 0xFFC81E3C, 0xFF9A6A9A, 0xFF9A4030, 0xFFC03070, 0xFF5A3020, 0xFFE8A088,
            0xFFE0507A, 0xFFD8602A, 0xFFB088C0, 0xFF2A1A1E, 0xFFD8A0A8, 0xFFA06A48};
    private static final float[] LIP_AMOUNTS = {0.3F, 0.45F, 0.7F, 0.7F, 0.35F, 0.45F, 0.5F, 0.6F, 0.4F, 0.7F,
            0.5F, 0.6F, 0.6F, 0.55F, 0.45F, 0.6F, 0.55F, 0.45F, 0.7F, 0.45F, 0.5F};
    public static final String[] MARKS = {"Aucun", "Rousseur", "Joues rosées", "Grain de beauté", "Cicatrice",
            "Balafre", "Cernes", "Rides", "Fossettes", "Pommettes", "Tache de vin", "Piercing au nez",
            "Piercing au sourcil", "Larme tatouée", "Nez rougi", "Taches de son", "Cicatrice au menton",
            "Cicatrice au front", "Grain près de la lèvre", "Acné", "Étoile tatouée", "Tatouage au cou", "Peau burinée",
            "Coup de soleil", "Œil au beurre noir"};

    public static final String[] HAIR = {"Chauve", "Rasé", "Court", "Raie de côté", "Mèche sur l'œil",
            "Frange droite", "Frange effilée", "Mi-long", "Long", "Carré", "Bouclés", "Afro", "Hérissé", "Crête",
            "Dégradé", "Queue haute", "Chignon", "Tresses", "Dégarni", "Brosse", "Banane", "Plaqués en arrière",
            "Raie au milieu", "Mulet", "Mi-long ondulé", "Coupe au bol", "Couettes", "Nattes fines", "Dreadlocks",
            "Asymétrique", "Pixie", "Dégradé bouclé", "Chignon bas", "Carré bouclé",
            // Coiffures pour les filles (tout sur la tête, rien dans le dos).
            "Longs lisses", "Longs ondulés", "Longs frangés", "Carré plongeant", "Carré frangé", "Queue basse",
            "Demi-queue", "Deux chignons", "Longs méchés", "Longs raie de côté", "Grandes boucles",
            "Frange rideau", "Tresse sur l'épaule", "Garçonne"};
    public static final String[] HAIR_COLOR_NAMES = {"Noir", "Brun noir", "Brun foncé", "Brun", "Châtain",
            "Châtain clair", "Blond foncé", "Blond", "Blond platine", "Roux", "Cuivré", "Auburn", "Gris", "Blanc",
            "Bleu nuit", "Rose", "Noir bleuté", "Brun chaud", "Châtain doré", "Blond vénitien", "Blond cendré",
            "Blond miel", "Roux vif", "Acajou", "Poivre et sel", "Argent", "Bleu", "Vert", "Violet", "Rouge", "Turquoise"};
    private static final int[] HAIR_COLORS = {0xFF221E1D, 0xFF2E2019, 0xFF3E2B1D, 0xFF573A25, 0xFF74533A,
            0xFF957049, 0xFFAD8A55, 0xFFCDAE6E, 0xFFE2D6B4, 0xFFA8502C, 0xFFBE6A34, 0xFF74301F, 0xFF8A8886,
            0xFFDEDCD8, 0xFF2C3A62, 0xFFD27CA8, 0xFF1A1E28, 0xFF6A4228, 0xFF8A6438, 0xFFC08A50, 0xFFB8AE90,
            0xFFC8A060, 0xFFC04820, 0xFF6A2A22, 0xFF6E6C6A, 0xFFB8B8BC, 0xFF3A6AB0, 0xFF3A8A5A, 0xFF6A3A9A, 0xFFB02A30,
            0xFF3AA0A8};

    public static final String[] MAKEUPS = {"Aucun", "Naturel", "Eye-liner", "Smoky noir", "Smoky brun", "Fard rose",
            "Fard doré", "Fard bleu", "Fard vert", "Fard violet", "Rouge à joues", "Pommettes dorées", "Glamour",
            "Paillettes", "Gothique", "Arc-en-ciel"};
    public static final String[] BEARDS = {"Aucune", "De 3 jours", "Moustache", "Moustache fine", "Bouc",
            "Collier", "Courte", "Pleine", "Longue", "Favoris", "Mouche", "Barbiche", "Moustache épaisse", "Ancre",
            "Fer à cheval", "Naissante", "3 jours et moustache", "Collier fin", "Hollywood", "En pointe", "Guidon",
            "Morse", "Bouc carré", "Hipster", "Rouflaquettes"};
    public static final String[] BODIES = {"Normale", "Athlétique", "Fine", "Ronde", "Musclée", "Sèche", "Costaude",
            "Maigre", "Bedonnante", "Trapue", "Svelte", "Poilue", "Athlétique poilue", "Ronde poilue", "Musclée poilue",
            "Bodybuilder", "Épaules larges", "Ventre plat", "Fine poilue"};
    // Pour chaque corpulence : forme de base (0 normale, 1 athlétique, 2 fine, 3 ronde), relief des muscles,
    // poils, détail en plus (0 rien, 1 côtes, 2 ventre, 3 épaules, 4 taille fine).
    private static final int[] BODY_BASE = {0, 1, 2, 3, 1, 1, 3, 2, 3, 0, 2, 0, 1, 3, 1, 1, 0, 1, 2};
    private static final float[] BODY_RELIEF = {1F, 1.6F, 0.6F, 1F, 2F, 1.3F, 1.5F, 0.5F, 0.8F, 1.2F, 0.8F, 1F, 1.6F,
            1F, 2F, 2.4F, 1.2F, 1F, 0.6F};
    private static final boolean[] BODY_HAIR = {false, false, false, false, false, false, false, false, false, false,
            false, true, true, true, true, false, false, false, true};
    private static final int[] BODY_EXTRA = {0, 0, 0, 0, 0, 0, 0, 1, 2, 3, 4, 0, 0, 0, 0, 3, 3, 0, 0};
    public static final String[] UNDERWEAR = {"Caleçon", "Rayé", "À carreaux", "À pois", "Boxer", "Caleçon et haut",
            "Boxer et haut", "Slip", "Caleçon long", "Rayures larges", "Camouflage", "Losanges", "Débardeur",
            "Brassière sport", "Slip et haut", "Boxer rayé", "Boxer camouflage", "Short de bain", "Rayures fines",
            "Tie-dye", "Boxer à pois", "Débardeur rayé"};
    /** Sous-vêtements avec un haut (brassière ou débardeur). */
    private static final int[] TOPS = {5, 6, 12, 13, 14, 21};
    private static final int[] BOTTOMS = {0, 1, 2, 3, 4, 7, 8, 9, 10, 11, 15, 16, 17, 18, 19, 20};
    /** Motif du tissu : 0 uni, 1 rayé, 2 carreaux, 3 pois, 4 rayures larges, 5 camouflage, 6 losanges, 7 fines, 8 tie-dye. */
    private static final int[] UNDERWEAR_PATTERN = {0, 1, 2, 3, 0, 0, 0, 0, 0, 4, 5, 6, 0, 0, 0, 1, 5, 0, 7, 8, 3, 1};
    /** Longueur sur la cuisse (pixels HD) : boxer 3, slip 2, caleçon 10, long 16, short 7. */
    private static final int[] UNDERWEAR_LENGTH = {10, 10, 10, 10, 3, 10, 3, 2, 16, 10, 10, 10, 10, 3, 2, 3, 3, 7, 10,
            10, 3, 10};

    private static boolean hasTop(int style) {
        for (int t : TOPS) if (t == style) return true;
        return false;
    }
    public static final String[] COLOR_NAMES = {"Blanc", "Gris", "Anthracite", "Noir", "Rouge", "Bordeaux",
            "Orange", "Jaune", "Vert", "Vert sapin", "Bleu ciel", "Bleu", "Marine", "Violet", "Marron", "Crème", "Beige",
            "Kaki", "Olive", "Corail", "Rose", "Fuchsia", "Lilas", "Turquoise", "Menthe", "Citron", "Moutarde", "Rouille",
            "Chocolat", "Bleu roi"};
    private static final int[] COLORS = {0xFFE6E6E4, 0xFF8C8E92, 0xFF424244, 0xFF242426, 0xFFB83A3A, 0xFF6E2430,
            0xFFD27E36, 0xFFD8B840, 0xFF5A9048, 0xFF2E5638, 0xFF74B4D8, 0xFF3460A8, 0xFF22304E, 0xFF6C4C9C,
            0xFF6A4A30, 0xFFEDE4CC, 0xFFC8B894, 0xFF7A7A4E, 0xFF5A6038, 0xFFE07060, 0xFFE08AA8, 0xFFC03A80,
            0xFFB098D0, 0xFF3AB0B0, 0xFF8AD0B0, 0xFFE8E060, 0xFFC8A030, 0xFFA0502A, 0xFF4A3024, 0xFF2A50C8};

    // --- Choix (index dans les listes ci-dessus) -------------------------------------------

    public static final int SKIN = 0, FACE = 1, EYE = 2, EYE_COLOR = 3, BROW = 4, NOSE = 5, MOUTH = 6, LIP = 7,
            MARK = 8, HAIR_STYLE = 9, HAIR_COLOR = 10, BEARD = 11, BODY_SHAPE = 12, UNDERWEAR_STYLE = 13,
            UNDERWEAR_COLOR = 14, MAKEUP = 15;
    /**
     * Tatouages : {@link #TATTOO_SLOTS} emplacements de 4 valeurs à partir de {@link #TATTOO} — motif, endroit du
     * corps, puis x et y du centre du motif (pixels HD de la face).
     */
    public static final int TATTOO = 16, TATTOO_SLOTS = 4;
    public static final int FIELDS = TATTOO + 4 * TATTOO_SLOTS;
    private static final String[][] OPTIONS = {SKIN_NAMES, FACES, EYES, EYE_COLOR_NAMES, BROWS, NOSES, MOUTHS,
            LIP_NAMES, MARKS, HAIR, HAIR_COLOR_NAMES, BEARDS, BODIES, UNDERWEAR, COLOR_NAMES, MAKEUPS,
            Tattoos.names(Tattoos.ALL), Tattoos.PLACES, numbers(32), numbers(32),
            Tattoos.names(Tattoos.ALL), Tattoos.PLACES, numbers(32), numbers(32),
            Tattoos.names(Tattoos.ALL), Tattoos.PLACES, numbers(32), numbers(32),
            Tattoos.names(Tattoos.ALL), Tattoos.PLACES, numbers(32), numbers(32)};

    private static String[] numbers(int n) {
        String[] s = new String[n];
        for (int i = 0; i < n; i++) s[i] = Integer.toString(i);
        return s;
    }

    /** Par défaut : le personnage de référence d'Ethan (peau beige, cheveux bruns courts, athlétique, boxer). */
    public final int[] value = java.util.Arrays.copyOf(new int[] {4, 0, 0, 1, 7, 0, 0, 0, 0, 2, 2, 0, 1, 4, 2, 0}, FIELDS);
    public boolean slim = false;

    public static int count(int field) {
        return OPTIONS[field].length;
    }

    /** Nom de l'option {@code i} d'un champ. */
    public static String option(int field, int i) {
        return OPTIONS[field][Math.floorMod(i, OPTIONS[field].length)];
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
        boolean fancy = value[HAIR_COLOR] == 14 || value[HAIR_COLOR] == 15 || value[HAIR_COLOR] >= 26;
        if (random.nextInt(8) > 0 && fancy) value[HAIR_COLOR] = random.nextInt(12);
        if (random.nextInt(8) > 0 && (value[EYE_COLOR] == 10 || value[EYE_COLOR] == 11)) value[EYE_COLOR] = random.nextInt(10);
        if (random.nextInt(6) > 0 && value[EYE] == 10) value[EYE] = random.nextInt(10);
        if (slim) {
            if (random.nextInt(5) > 0) value[BEARD] = 0;
            if (random.nextInt(3) > 0) value[UNDERWEAR_STYLE] = TOPS[random.nextInt(TOPS.length)];
            if (hasTop(value[UNDERWEAR_STYLE])) value[BEARD] = 0;
            if (random.nextInt(2) == 0) value[MAKEUP] = 0;
        } else {
            value[MAKEUP] = 0;
            if (random.nextInt(2) == 0) value[BEARD] = 0;
            if (hasTop(value[UNDERWEAR_STYLE])) value[UNDERWEAR_STYLE] = BOTTOMS[random.nextInt(BOTTOMS.length)];
        }
        // Les tatouages restent rares : au plus un, à son endroit habituel.
        for (int t = TATTOO; t < FIELDS; t++) value[t] = 0;
        if (random.nextInt(4) == 0) {
            value[TATTOO] = 1 + random.nextInt(Tattoos.ALL.length);
            changed(TATTOO);
        }
    }

    /** À appeler après avoir changé un choix : un nouveau motif ou endroit recentre le tatouage. */
    public void changed(int field) {
        if (field < TATTOO || field >= FIELDS) return;
        int slot = TATTOO + (field - TATTOO) / 4 * 4;
        int part = (field - TATTOO) % 4;
        if (part > 1) return;
        int design = value[slot];
        if (design <= 0 || design > Tattoos.ALL.length) return;
        Tattoos.Design t = Tattoos.ALL[design - 1];
        if (part == 0) value[slot + 1] = Tattoos.defaultPlace(t);
        int[] r = rect(placeBox(value[slot + 1]), placeFace(value[slot + 1]));
        boolean usual = value[slot + 1] == Tattoos.defaultPlace(t) && t.zone() != Tattoos.BAND;
        int cx = usual && t.x() >= 0 ? t.x() + t.width() / 2 : r[2] / 2;
        int cy = usual || t.zone() == Tattoos.BAND ? t.y() + t.art().length / 2 : r[3] / 2;
        value[slot + 2] = Math.min(cx, r[2] - 1);
        value[slot + 3] = Math.min(cy, r[3] - 1);
    }

    /** Parties du modèle : 0 tête, 1 corps, 2 bras droit, 3 bras gauche, 4 jambe droite, 5 jambe gauche. */
    private static final int[] PLACE_PART = {1, 1, 2, 2, 2, 3, 3, 3, 4, 4, 4, 5, 5, 5, 0, 0, 0, 0, 1, 1, 2, 3, 4, 5};
    /** Faces : 0 devant, 1 dos, 2 côté droit, 3 côté gauche. */
    private static final int[] PLACE_FACE = {0, 1, 0, 2, 1, 0, 3, 1, 0, 2, 1, 0, 3, 1, 2, 3, 1, 0, 2, 3, 3, 2, 3, 2};
    private static final Face[] SIDES = {Face.FRONT, Face.BACK, Face.RIGHT, Face.LEFT};

    /** Endroit (index de {@link Tattoos#PLACES}) d'une face d'une partie du modèle, ou -1. */
    public static int place(int part, int face) {
        for (int p = 0; p < PLACE_PART.length; p++) {
            if (PLACE_PART[p] == part && PLACE_FACE[p] == face) return p;
        }
        return -1;
    }

    /** Largeur et hauteur (pixels HD) d'un motif de tatouage ; un bracelet fait tout le tour. */
    public static int[] tattooSize(int design) {
        if (design <= 0 || design > Tattoos.ALL.length) return new int[] {0, 0};
        Tattoos.Design t = Tattoos.ALL[design - 1];
        return new int[] {t.zone() == Tattoos.BAND ? 64 : t.width(), t.art().length};
    }

    /** Largeur et hauteur (pixels HD) d'un endroit du corps. */
    public int[] placeSize(int place) {
        int[] r = rect(placeBox(place), placeFace(place));
        return new int[] {r[2], r[3]};
    }

    private Box placeBox(int place) {
        int a = slim ? 3 : 4;
        return switch (PLACE_PART[Math.floorMod(place, PLACE_PART.length)]) {
            case 1 -> BODY;
            case 2 -> new Box(40, 16, a, 12, 4);
            case 3 -> new Box(32, 48, a, 12, 4);
            case 4 -> RIGHT_LEG;
            case 5 -> LEFT_LEG;
            default -> HEAD;
        };
    }

    private static Face placeFace(int place) {
        return SIDES[PLACE_FACE[Math.floorMod(place, PLACE_FACE.length)]];
    }

    // --- Géométrie du skin -----------------------------------------------------------------

    /** Un pavé du modèle : position (u, v) et dimensions largeur × hauteur × profondeur, en pixels 64×64. */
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

    // Peau : reflet, base, ombre profonde (les nuances intermédiaires sont mélangées).
    private int sHi;
    private int sBase;
    private int sDeep;
    // Cheveux : du plus sombre (0) au plus clair (4).
    private final int[] h = new int[5];

    /** Les RES × RES pixels du skin (ARGB, 0 = transparent), ligne par ligne. */
    public int[] paint() {
        px = new int[RES * RES];
        hairMask = new boolean[RES * RES];
        int a = slim ? 3 : 4;
        rightArm = new Box(40, 16, a, 12, 4);
        leftArm = new Box(32, 48, a, 12, 4);

        int base = SKIN_TONES[value[SKIN]];
        float dark = 1F - luminance(base);
        sBase = base;
        sHi = mix(base, 0xFFFFF4E8, 0.22F + 0.18F * dark);
        sDeep = mix(shade(base, 0.52F - 0.12F * dark), 0xFF3A2620, 0.15F);
        int hc = HAIR_COLORS[value[HAIR_COLOR]];
        h[0] = mix(shade(hc, 0.55F), 0xFF0C0A0A, 0.25F);
        h[1] = shade(hc, 0.78F);
        h[2] = hc;
        h[3] = mix(hc, 0xFFFFF0DC, 0.16F);
        h[4] = mix(hc, 0xFFFFFFFF, 0.32F);

        paintHead();
        paintTorso();
        paintArm(rightArm, true);
        paintArm(leftArm, false);
        paintLeg(RIGHT_LEG, true);
        paintLeg(LEFT_LEG, false);
        paintMarks(false);
        paintEyes();
        paintMakeup();
        paintBrows();
        paintNose();
        paintMouth();
        paintMarks(true);
        paintTattoos();
        paintUnderwear();
        paintBeard();
        paintHair();
        castHairShadow();
        return px;
    }

    /** Rectangle d'une face (x, y, largeur, hauteur) en pixels HD. */
    private static int[] rect(Box b, Face f) {
        int[] r = switch (f) {
            case TOP -> new int[] {b.u + b.d, b.v, b.w, b.d};
            case BOTTOM -> new int[] {b.u + b.d + b.w, b.v, b.w, b.d};
            case RIGHT -> new int[] {b.u, b.v + b.d, b.d, b.h};
            case FRONT -> new int[] {b.u + b.d, b.v + b.d, b.w, b.h};
            case LEFT -> new int[] {b.u + b.d + b.w, b.v + b.d, b.d, b.h};
            case BACK -> new int[] {b.u + b.d + b.w + b.d, b.v + b.d, b.w, b.h};
        };
        return new int[] {r[0] * K, r[1] * K, r[2] * K, r[3] * K};
    }

    private int index(Box b, Face f, int x, int y) {
        int[] r = rect(b, f);
        if (x < 0 || x >= r[2] || y < 0 || y >= r[3]) return -1;
        return (r[1] + y) * RES + r[0] + x;
    }

    private void set(Box b, Face f, int x, int y, int color) {
        int i = index(b, f, x, y);
        if (i >= 0) px[i] = color;
    }

    private int get(Box b, Face f, int x, int y) {
        int i = index(b, f, x, y);
        return i >= 0 ? px[i] : 0;
    }

    /** Mélange {@code color} sur le pixel avec une force {@code a} (0 à 1). */
    private void blend(Box b, Face f, int x, int y, int color, float a) {
        int i = index(b, f, x, y);
        if (i < 0 || a <= 0) return;
        px[i] = px[i] == 0 ? (a >= 0.5F ? color : 0) : mix(px[i], color, Math.min(1F, a));
    }

    /** Éclaircit (amount &gt; 0) ou assombrit (amount &lt; 0) un pixel de peau. */
    private void tone(Box b, Face f, int x, int y, float amount) {
        if (amount > 0) blend(b, f, x, y, sHi, amount);
        else blend(b, f, x, y, sDeep, -amount);
    }

    /** Ombre ou lumière douce en forme d'ellipse, centrée en (cx, cy), rayons rx × ry. */
    private void soft(Box b, Face f, float cx, float cy, float rx, float ry, float amount) {
        int[] r = rect(b, f);
        for (int x = 0; x < r[2]; x++) {
            for (int y = 0; y < r[3]; y++) {
                float dx = (x + 0.5F - cx) / rx;
                float dy = (y + 0.5F - cy) / ry;
                float d = dx * dx + dy * dy;
                if (d < 1) tone(b, f, x, y, amount * (1 - d) * (1 - d));
            }
        }
    }

    /** Trait d'ombre ou de lumière entre deux points. */
    private void stroke(Box b, Face f, float x0, float y0, float x1, float y1, float amount) {
        int steps = (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))) + 1;
        int lastX = Integer.MIN_VALUE;
        int lastY = Integer.MIN_VALUE;
        for (int i = 0; i < steps; i++) {
            float t = steps == 1 ? 0 : i / (float) (steps - 1);
            int x = Math.round(x0 + (x1 - x0) * t);
            int y = Math.round(y0 + (y1 - y0) * t);
            if (x == lastX && y == lastY) continue;
            tone(b, f, x, y, amount);
            lastX = x;
            lastY = y;
        }
    }

    private static int shade(int argb, float factor) {
        int r = Math.clamp((int) (((argb >> 16) & 0xFF) * factor), 0, 255);
        int g = Math.clamp((int) (((argb >> 8) & 0xFF) * factor), 0, 255);
        int bl = Math.clamp((int) ((argb & 0xFF) * factor), 0, 255);
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    private static int mix(int a, int b, float t) {
        t = Math.clamp(t, 0F, 1F);
        int r = (int) (((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t));
        int g = (int) (((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t));
        int bl = (int) ((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * t));
        return 0xFF000000 | (Math.clamp(r, 0, 255) << 16) | (Math.clamp(g, 0, 255) << 8) | Math.clamp(bl, 0, 255);
    }

    private static float luminance(int c) {
        return (0.3F * ((c >> 16) & 0xFF) + 0.59F * ((c >> 8) & 0xFF) + 0.11F * (c & 0xFF)) / 255F;
    }

    /** Bruit pseudo-aléatoire fixe, entre -1 et 1. */
    private static float noise(int x, int y, int seed) {
        int n = x * 374761393 + y * 668265263 + seed * 1442695041;
        n = (n ^ (n >>> 13)) * 1274126177;
        n ^= n >>> 16;
        return ((n & 0xFFFF) / 32767.5F) - 1F;
    }

    /** Bruit doux (interpolé) : des taches de la taille de {@code cell} pixels. */
    private static float smoothNoise(float x, float y, float cell, int seed) {
        float fx = x / cell;
        float fy = y / cell;
        int ix = (int) Math.floor(fx);
        int iy = (int) Math.floor(fy);
        float tx = fx - ix;
        float ty = fy - iy;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        float a = noise(ix, iy, seed) + (noise(ix + 1, iy, seed) - noise(ix, iy, seed)) * tx;
        float b = noise(ix, iy + 1, seed) + (noise(ix + 1, iy + 1, seed) - noise(ix, iy + 1, seed)) * tx;
        return a + (b - a) * ty;
    }

    /** Peau unie avec un très léger grain. */
    private void skin(Box b, Face f, int seed) {
        int[] r = rect(b, f);
        for (int x = 0; x < r[2]; x++) {
            for (int y = 0; y < r[3]; y++) {
                float n = noise(x, y, seed) * 0.018F + smoothNoise(x, y, 5, seed + 7) * 0.02F;
                set(b, f, x, y, shade(sBase, 1F + n));
            }
        }
    }

    // --- Tête (visage : 16 × 16 pixels) ------------------------------------------------------

    private static final Box H = HEAD;
    private static final Face FR = Face.FRONT;

    private void paintHead() {
        int seed = 11;
        for (Face f : Face.values()) skin(H, f, seed++);
        soft(H, Face.TOP, 8, 8, 9, 9, 0.12F);
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) tone(H, Face.BOTTOM, x, y, -0.25F);
        // Côtés : nuque et mâchoire plus sombres en bas, oreille au milieu.
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT, Face.BACK}) {
            for (int x = 0; x < 16; x++) {
                tone(H, f, x, 15, -0.18F);
                tone(H, f, x, 14, -0.08F);
            }
        }
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT}) {
            boolean right = f == Face.RIGHT;
            float ex = right ? 7F : 9F; // l'oreille est un peu vers l'arrière
            float out = right ? -1F : 1F; // vers l'arrière de la tête
            soft(H, f, ex, 9.5F, 2.8F, 3.8F, -0.14F);                    // ombre autour de l'oreille
            soft(H, f, ex + 0.9F * out, 9.2F, 1.2F, 3F, 0.16F);          // bord (hélix) éclairé
            soft(H, f, ex - 0.3F * out, 9.6F, 0.9F, 2.2F, -0.22F);       // creux de l'oreille
            soft(H, f, ex, 12.2F, 1F, 0.9F, 0.08F);                     // lobe
            soft(H, f, right ? 13F : 3F, 12F, 3F, 4F, 0.05F); // joue vue de côté
        }
        // Visage : bords plus sombres, front et joues éclairés, orbites creusées.
        for (int y = 0; y < 16; y++) {
            float side = y < 4 ? 0.5F : 1F;
            tone(H, FR, 0, y, -0.22F * side);
            tone(H, FR, 15, y, -0.22F * side);
            tone(H, FR, 1, y, -0.09F * side);
            tone(H, FR, 14, y, -0.09F * side);
        }
        for (int x = 0; x < 16; x++) {
            tone(H, FR, x, 15, -0.16F);
            tone(H, FR, x, 14, -0.06F);
        }
        soft(H, FR, 8, 3, 6, 3, 0.1F);
        soft(H, FR, 4, 9.5F, 2.6F, 2F, 0.07F);
        soft(H, FR, 12, 9.5F, 2.6F, 2F, 0.07F);
        soft(H, FR, 4, 5.5F, 3F, 1.6F, -0.08F);
        soft(H, FR, 12, 5.5F, 3F, 1.6F, -0.08F);
        soft(H, FR, 8, 14, 2.5F, 1.2F, 0.08F); // menton
        switch (value[FACE]) {
            case 1 -> { // ovale : menton affiné
                soft(H, FR, 0, 16, 4, 4.5F, -0.3F);
                soft(H, FR, 16, 16, 4, 4.5F, -0.3F);
            }
            case 2 -> { // carré : mâchoire marquée
                for (int x = 1; x < 15; x++) tone(H, FR, x, 15, -0.1F);
                for (int y = 10; y < 16; y++) {
                    tone(H, FR, 1, y, -0.1F);
                    tone(H, FR, 14, y, -0.1F);
                }
                for (Face f : new Face[] {Face.RIGHT, Face.LEFT}) for (int x = 0; x < 16; x++) tone(H, f, x, 15, -0.12F);
            }
            case 3 -> { // anguleux : pommettes hautes, joues creusées
                soft(H, FR, 3.5F, 8.5F, 2.2F, 1.2F, 0.16F);
                soft(H, FR, 12.5F, 8.5F, 2.2F, 1.2F, 0.16F);
                soft(H, FR, 3, 11.5F, 1.6F, 2F, -0.22F);
                soft(H, FR, 13, 11.5F, 1.6F, 2F, -0.22F);
                soft(H, FR, 0, 15, 3, 3, -0.2F);
                soft(H, FR, 16, 15, 3, 3, -0.2F);
            }
            case 4 -> { // rond : joues pleines
                soft(H, FR, 3.5F, 10.5F, 3.2F, 2.6F, 0.1F);
                soft(H, FR, 12.5F, 10.5F, 3.2F, 2.6F, 0.1F);
            }
            case 5 -> { // long : joues étirées, menton bas
                soft(H, FR, 0, 12, 2.5F, 6, -0.2F);
                soft(H, FR, 16, 12, 2.5F, 6, -0.2F);
                soft(H, FR, 8, 14.5F, 2, 1.2F, 0.1F);
            }
            case 6 -> { // triangle : front étroit, mâchoire large
                soft(H, FR, 0, 2, 3, 4, -0.2F);
                soft(H, FR, 16, 2, 3, 4, -0.2F);
                soft(H, FR, 2, 13, 2.2F, 2.5F, 0.1F);
                soft(H, FR, 14, 13, 2.2F, 2.5F, 0.1F);
            }
            case 7 -> { // cœur : tempes larges, menton pointu
                soft(H, FR, 0, 16, 4.5F, 5, -0.32F);
                soft(H, FR, 16, 16, 4.5F, 5, -0.32F);
                soft(H, FR, 3, 5, 2.5F, 2, 0.08F);
                soft(H, FR, 13, 5, 2.5F, 2, 0.08F);
            }
            case 8 -> { // large : joues pleines jusqu'aux bords
                soft(H, FR, 2.5F, 10.5F, 3, 3, 0.12F);
                soft(H, FR, 13.5F, 10.5F, 3, 3, 0.12F);
            }
            case 9 -> { // fin : côtés du visage dans l'ombre
                soft(H, FR, 0, 11, 2, 7, -0.18F);
                soft(H, FR, 16, 11, 2, 7, -0.18F);
            }
            case 10 -> { // mâchoire forte
                stroke(H, FR, 1, 12, 4, 15, -0.18F);
                stroke(H, FR, 14, 12, 11, 15, -0.18F);
                soft(H, FR, 8, 14.5F, 3, 1.2F, 0.12F);
                for (Face f : new Face[] {Face.RIGHT, Face.LEFT}) for (int x = 0; x < 16; x++) tone(H, f, x, 15, -0.1F);
            }
            case 11 -> { // menton fendu
                soft(H, FR, 0, 16, 3, 3, -0.15F);
                soft(H, FR, 16, 16, 3, 3, -0.15F);
                tone(H, FR, 7, 15, -0.25F);
                tone(H, FR, 8, 15, -0.15F);
                tone(H, FR, 7, 14, -0.12F);
            }
            case 12 -> { // joufflu
                soft(H, FR, 4, 11, 3.6F, 3, 0.14F);
                soft(H, FR, 12, 11, 3.6F, 3, 0.14F);
                soft(H, FR, 4, 13.8F, 2.5F, 0.8F, -0.12F);
                soft(H, FR, 12, 13.8F, 2.5F, 0.8F, -0.12F);
            }
            case 13 -> { // creusé : joues et orbites creuses
                soft(H, FR, 3, 11, 2, 2.4F, -0.28F);
                soft(H, FR, 13, 11, 2, 2.4F, -0.28F);
                soft(H, FR, 4, 6, 2.5F, 1.4F, -0.12F);
                soft(H, FR, 12, 6, 2.5F, 1.4F, -0.12F);
            }
            case 14 -> { // marqué : sillons du nez à la bouche
                stroke(H, FR, 5, 10, 4, 13, -0.14F);
                stroke(H, FR, 10, 10, 11, 13, -0.14F);
                soft(H, FR, 0, 16, 3, 3, -0.15F);
                soft(H, FR, 16, 16, 3, 3, -0.15F);
            }
            case 15 -> { // ovale long
                soft(H, FR, 0, 13, 3, 6, -0.24F);
                soft(H, FR, 16, 13, 3, 6, -0.24F);
                soft(H, FR, 8, 14.5F, 1.8F, 1.2F, 0.1F);
            }
            case 16 -> { // pommettes hautes
                soft(H, FR, 3.5F, 8, 2.4F, 1, 0.2F);
                soft(H, FR, 12.5F, 8, 2.4F, 1, 0.2F);
                soft(H, FR, 3.5F, 10.5F, 2, 1.2F, -0.14F);
                soft(H, FR, 12.5F, 10.5F, 2, 1.2F, -0.14F);
            }
            case 17 -> { // front haut
                soft(H, FR, 8, 2, 7, 3, 0.14F);
                soft(H, FR, 0, 16, 3, 3, -0.15F);
                soft(H, FR, 16, 16, 3, 3, -0.15F);
            }
            case 18 -> { // rectangulaire
                for (int y = 6; y < 16; y++) {
                    tone(H, FR, 1, y, -0.1F);
                    tone(H, FR, 14, y, -0.1F);
                }
                for (int x = 1; x < 15; x++) tone(H, FR, x, 15, -0.12F);
            }
            case 19 -> { // poupin : visage rond et lisse
                soft(H, FR, 4, 10.5F, 3.4F, 2.8F, 0.12F);
                soft(H, FR, 12, 10.5F, 3.4F, 2.8F, 0.12F);
                soft(H, FR, 8, 13.5F, 2.5F, 1.5F, 0.08F);
            }
            default -> { // doux
                soft(H, FR, 0, 16, 3, 3, -0.15F);
                soft(H, FR, 16, 16, 3, 3, -0.15F);
            }
        }
    }

    private static float sq(float v) {
        return v * v;
    }

    private void tone2(int x, int y, float amount) {
        tone(H, FR, x, y, amount);
        tone(H, FR, 15 - x, y, amount);
    }

    private void paintMarks(boolean after) {
        int mark = value[MARK];
        int scar = mix(sBase, 0xFFD8A0A0, 0.45F);
        if (!after) {
            switch (mark) {
                case 1 -> { // taches de rousseur (visage, épaules, bras)
                    int fr = mix(sBase, 0xFF8A4A28, 0.3F);
                    for (int x = 1; x < 15; x++) {
                        for (int y = 7; y < 12; y++) {
                            boolean cheek = x < 6 || x > 9 || y < 9;
                            if (cheek && noise(x, y, 51) > 0.55F) blend(H, FR, x, y, fr, 0.5F + 0.3F * noise(x, y, 52));
                        }
                    }
                    for (Box b : new Box[] {BODY, rightArm, leftArm}) {
                        for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
                            int[] r = rect(b, f);
                            for (int x = 0; x < r[2]; x++) for (int y = 0; y < 6; y++) {
                                if (noise(x, y, b.u + f.ordinal()) > 0.7F) blend(b, f, x, y, fr, 0.45F);
                            }
                        }
                    }
                }
                case 2 -> { // joues rosées
                    for (int side = 0; side < 2; side++) {
                        float cx = side == 0 ? 3.5F : 12.5F;
                        for (int x = 0; x < 16; x++) for (int y = 7; y < 13; y++) {
                            float dx = (x + 0.5F - cx) / 2.6F;
                            float dy = (y + 0.5F - 10F) / 1.6F;
                            float d = dx * dx + dy * dy;
                            if (d < 1) blend(H, FR, x, y, 0xFFD86A78, 0.22F * (1 - d));
                        }
                    }
                }
                case 6 -> { // cernes
                    for (int x = 2; x < 6; x++) {
                        blend(H, FR, x, 8, 0xFF5A4060, 0.2F);
                        blend(H, FR, 15 - x, 8, 0xFF5A4060, 0.2F);
                        blend(H, FR, x, 9, 0xFF5A4060, 0.08F);
                        blend(H, FR, 15 - x, 9, 0xFF5A4060, 0.08F);
                    }
                }
                case 7 -> { // rides
                    for (int x = 4; x < 12; x++) {
                        tone(H, FR, x, 2, -0.12F);
                        tone(H, FR, x, 4, -0.08F);
                    }
                    tone2(1, 6, -0.2F);
                    tone2(1, 7, -0.25F);
                    tone2(1, 8, -0.15F);
                    stroke(H, FR, 5, 10, 4, 13, -0.18F);
                    stroke(H, FR, 10, 10, 11, 13, -0.18F);
                }
                case 10 -> { // tache de vin sur la joue droite
                    for (int x = 9; x < 16; x++) for (int y = 6; y < 13; y++) {
                        float dx = (x + 0.5F - 12.5F) / 2.6F;
                        float dy = (y + 0.5F - 9.5F) / 2.2F;
                        float d = dx * dx + dy * dy + 0.25F * noise(x, y, 53);
                        if (d < 1) blend(H, FR, x, y, 0xFFB0506A, 0.32F);
                    }
                }
                case 15 -> { // taches de son : visage seulement, plus denses
                    int fr = mix(sBase, 0xFF7A3E20, 0.35F);
                    for (int x = 1; x < 15; x++) for (int y = 5; y < 12; y++) {
                        if (noise(x, y, 54) > 0.35F) blend(H, FR, x, y, fr, 0.45F + 0.3F * noise(x, y, 55));
                    }
                }
                case 19 -> { // acné
                    for (int x = 1; x < 15; x++) for (int y = 1; y < 15; y++) {
                        boolean zone = y < 4 || x < 5 || x > 10;
                        if (zone && noise(x, y, 56) > 0.78F) blend(H, FR, x, y, 0xFFC86060, 0.4F);
                    }
                }
                case 22 -> { // peau burinée
                    for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) tone(H, FR, x, y, -0.06F * (1 + noise(x, y, 57)) / 2);
                    for (int x = 3; x < 13; x++) {
                        tone(H, FR, x, 1, -0.12F);
                        tone(H, FR, x, 3, -0.1F);
                    }
                    tone2(1, 7, -0.2F);
                    tone2(1, 8, -0.15F);
                }
                case 23 -> { // coup de soleil : nez, joues, front, épaules
                    for (int x = 0; x < 16; x++) for (int y = 0; y < 12; y++) {
                        float d = Math.min(sq((x + 0.5F - 8) / 2.5F) + sq((y + 0.5F - 9) / 2F),
                                Math.min(sq((x + 0.5F - 8) / 6F) + sq((y + 0.5F - 2) / 2F),
                                        Math.min(sq((x + 0.5F - 3.5F) / 2.2F), sq((x + 0.5F - 12.5F) / 2.2F)) + sq((y + 0.5F - 10) / 1.5F)));
                        if (d < 1) blend(H, FR, x, y, 0xFFD85A4A, 0.2F * (1 - d));
                    }
                    for (Box b : new Box[] {rightArm, leftArm}) {
                        int[] r = rect(b, Face.TOP);
                        for (int x = 0; x < r[2]; x++) for (int y = 0; y < r[3]; y++) blend(b, Face.TOP, x, y, 0xFFD85A4A, 0.2F);
                    }
                }
                case 24 -> { // œil au beurre noir (œil droit)
                    for (int x = 9; x < 15; x++) for (int y = 4; y < 10; y++) {
                        float d = sq((x + 0.5F - 11.8F) / 2.8F) + sq((y + 0.5F - 7F) / 2.6F);
                        if (d < 1) blend(H, FR, x, y, 0xFF4A3050, 0.38F * (1 - d * 0.6F));
                    }
                }
                case 9 -> { // pommettes marquées
                    soft(H, FR, 3.5F, 8.8F, 2.2F, 1F, 0.2F);
                    soft(H, FR, 12.5F, 8.8F, 2.2F, 1F, 0.2F);
                    soft(H, FR, 3.5F, 11.5F, 2F, 1.2F, -0.2F);
                    soft(H, FR, 12.5F, 11.5F, 2F, 1.2F, -0.2F);
                }
                default -> { }
            }
            return;
        }
        switch (mark) {
            case 3 -> blend(H, FR, 12, 12, 0xFF3A2418, 0.7F); // grain de beauté
            case 4 -> { // cicatrice verticale sur l'œil droit
                for (int y : new int[] {2, 3, 4, 8, 9, 10}) {
                    blend(H, FR, 12, y, scar, 0.7F);
                    tone(H, FR, 13, y, -0.12F);
                }
            }
            case 5 -> { // balafre sur la joue gauche
                for (int i = 0; i < 4; i++) {
                    blend(H, FR, 2 + i, 8 + i, scar, 0.7F);
                    tone(H, FR, 2 + i, 9 + i, -0.15F);
                }
            }
            case 8 -> { // fossettes
                tone2(4, 13, -0.3F);
                tone2(4, 12, -0.1F);
            }
            case 11 -> { // anneau au nez
                set(H, FR, 9, 10, 0xFFDADADE);
                set(H, FR, 9, 11, 0xFF9A9AA0);
            }
            case 12 -> { // piercing au sourcil droit
                set(H, FR, 13, 3, 0xFFDADADE);
                set(H, FR, 13, 5, 0xFFA0A0A6);
            }
            case 13 -> { // larme tatouée sous l'œil gauche
                blend(H, FR, 3, 9, 0xFF262636, 0.6F);
                blend(H, FR, 3, 10, 0xFF262636, 0.85F);
            }
            case 16 -> { // cicatrice au menton
                blend(H, FR, 9, 14, scar, 0.7F);
                blend(H, FR, 10, 15, scar, 0.7F);
                tone(H, FR, 10, 14, -0.12F);
            }
            case 17 -> { // cicatrice au front
                for (int[] p : new int[][] {{5, 2}, {6, 2}, {7, 3}, {8, 3}, {9, 3}}) {
                    blend(H, FR, p[0], p[1], scar, 0.7F);
                    tone(H, FR, p[0], p[1] + 1, -0.1F);
                }
            }
            case 18 -> blend(H, FR, 10, 11, 0xFF3A2418, 0.7F); // grain de beauté près de la lèvre
            case 20 -> { // petite étoile tatouée sous l'œil gauche
                for (int[] p : new int[][] {{3, 10}, {2, 11}, {3, 11}, {4, 11}, {3, 12}}) blend(H, FR, p[0], p[1], 0xFF262636, 0.75F);
            }
            case 21 -> { // tatouage au cou (motif tribal)
                for (int x = 4; x < 12; x++) {
                    blend(BODY, Face.FRONT, x, 1, 0xFF262636, x % 2 == 0 ? 0.7F : 0.5F);
                    if (x % 3 == 0) blend(BODY, Face.FRONT, x, 2, 0xFF262636, 0.6F);
                }
                for (int x = 2; x < 6; x++) {
                    blend(HEAD, Face.RIGHT, x, 14, 0xFF262636, 0.55F);
                    blend(HEAD, Face.LEFT, 15 - x, 14, 0xFF262636, 0.55F);
                }
            }
            case 14 -> { // nez et joues rougis
                for (int x = 0; x < 16; x++) for (int y = 6; y < 12; y++) {
                    float dn = sq((x + 0.5F - 8F) / 2F) + sq((y + 0.5F - 9.5F) / 1.6F);
                    float dc = Math.min(sq((x + 0.5F - 3.5F) / 2.2F), sq((x + 0.5F - 12.5F) / 2.2F)) + sq((y + 0.5F - 10F) / 1.4F);
                    if (dn < 1) blend(H, FR, x, y, 0xFFD86A6A, 0.3F * (1 - dn));
                    if (dc < 1) blend(H, FR, x, y, 0xFFD86A6A, 0.16F * (1 - dc));
                }
            }
            default -> { }
        }
    }

    private void paintEyes() {
        int w1 = 0xFFE8E6E2;
        int w2 = 0xFFCFCBC6;
        int pupil = 0xFF141110;
        int shine = 0xFFF6F6F4;
        int lash = 0xFF2C2826;
        int lid = mix(sDeep, 0xFF2A1E18, 0.55F);
        int iris = EYE_COLORS[value[EYE_COLOR]];
        int other = value[EYE] == 10 ? EYE_COLORS[(value[EYE_COLOR] + 4) % EYE_COLORS.length] : iris;
        int style = value[EYE];
        // Œil gauche : colonnes 2 à 5 ; œil droit : 10 à 13. Le reflet est à droite de la pupille pour les deux.
        for (int e = 0; e < 2; e++) {
            int x0 = e == 0 ? 2 : 10;
            int c = e == 0 ? iris : other;
            int cDark = shade(c, 0.62F);
            int cLight = mix(c, 0xFFFFFFFF, 0.22F);
            int outer = e == 0 ? x0 : x0 + 3;
            int inner = e == 0 ? x0 + 3 : x0;
            int sx = e == 0 ? -1 : 1; // vers l'extérieur
            int st = style == 17 ? (e == 1 ? 8 : 0) : style; // clin d'œil : l'œil droit est fermé
            switch (st) {
                case 1 -> { // expressifs : plus hauts
                    row(x0, 5, lash, lid, lid, lash);
                    row(x0, 6, w1, cDark, cDark, w1);
                    row(x0, 7, w1, pupil, shine, w2);
                    row(x0, 8, w2, c, cLight, w2);
                    for (int x = x0; x < x0 + 4; x++) tone(H, FR, x, 9, -0.08F);
                }
                case 2 -> { // grands
                    row(x0, 5, lash, lash, lash, lash);
                    set(H, FR, outer + sx, 5, lash);
                    row(x0, 6, cDark, pupil, shine, cDark);
                    row(x0, 7, c, pupil, c, c);
                    row(x0, 8, w2, c, cLight, w2);
                }
                case 3 -> { // en amande, avec cils
                    row(x0, 5, lash, lash, lash, lash);
                    set(H, FR, outer + sx, 5, lash);
                    set(H, FR, outer + sx, 4, mix(lash, sBase, 0.5F));
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                    set(H, FR, inner, 7, mix(w2, sDeep, 0.3F));
                    set(H, FR, outer, 7, mix(sBase, sDeep, 0.35F));
                }
                case 4 -> { // plissés
                    row(x0, 5, lid, lid, lid, lid);
                    row(x0, 6, lash, lash, lash, lash);
                    row(x0, 7, mix(w2, sDeep, 0.4F), cDark, cDark, mix(w2, sDeep, 0.4F));
                    for (int x = x0; x < x0 + 4; x++) tone(H, FR, x, 8, -0.1F);
                }
                case 5 -> { // fatigués : paupière lourde et cernes
                    for (int x = x0; x < x0 + 4; x++) tone(H, FR, x, 4, -0.15F);
                    row(x0, 5, lid, lid, lid, lid);
                    row(x0, 6, lash, cDark, cDark, lash);
                    row(x0, 7, w2, c, cLight, w2);
                    for (int x = x0; x < x0 + 4; x++) {
                        blend(H, FR, x, 8, 0xFF5A4060, 0.22F);
                        blend(H, FR, x, 9, 0xFF5A4060, 0.1F);
                    }
                }
                case 6 -> { // rieurs : yeux plissés par le sourire
                    set(H, FR, x0, 7, lash);
                    set(H, FR, x0 + 1, 6, lash);
                    set(H, FR, x0 + 2, 6, lash);
                    set(H, FR, x0 + 3, 7, lash);
                    for (int x = x0; x < x0 + 4; x++) tone(H, FR, x, 8, 0.1F);
                }
                case 7 -> { // perçants
                    for (int x = x0; x < x0 + 4; x++) tone(H, FR, x, 4, -0.25F);
                    row(x0, 5, lash, lash, lash, lash);
                    row(x0, 6, w1, pupil, cDark, w1);
                    row(x0, 7, mix(w2, sDeep, 0.3F), c, c, mix(w2, sDeep, 0.3F));
                }
                case 8 -> { // fermés
                    for (int x = x0; x < x0 + 4; x++) {
                        tone(H, FR, x, 6, -0.12F);
                        set(H, FR, x, 7, lash);
                    }
                    set(H, FR, outer + sx, 7, mix(lash, sBase, 0.5F));
                }
                case 9 -> { // tombants
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                    set(H, FR, inner, 5, lash);
                    set(H, FR, x0 + 1, 5, lid);
                    set(H, FR, x0 + 2, 5, lid);
                    set(H, FR, outer, 5, lid);
                    set(H, FR, outer, 6, lash);
                    set(H, FR, outer + sx, 6, mix(lash, sBase, 0.4F));
                }
                case 11 -> { // ronds
                    set(H, FR, x0 + 1, 5, lash);
                    set(H, FR, x0 + 2, 5, lash);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w1, cDark, c, w1);
                    set(H, FR, x0 + 1, 8, w2);
                    set(H, FR, x0 + 2, 8, w2);
                }
                case 12 -> { // bridés : fente fine qui remonte vers l'extérieur
                    row(x0, 6, lash, cDark, cDark, lash);
                    set(H, FR, outer, 5, lash);
                    row(x0, 7, mix(sBase, sDeep, 0.25F), c, c, mix(sBase, sDeep, 0.25F));
                    set(H, FR, outer, 7, sBase);
                    tone(H, FR, inner, 5, -0.12F);
                }
                case 13 -> { // maquillés : trait d'eye-liner en virgule
                    row(x0, 5, lash, lash, lash, lash);
                    set(H, FR, outer + sx, 5, lash);
                    set(H, FR, outer + sx, 4, lash);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                    for (int x = x0; x < x0 + 4; x++) blend(H, FR, x, 8, lash, 0.35F);
                }
                case 14 -> { // doux : paupière claire, regard rond
                    for (int x = x0; x < x0 + 4; x++) blend(H, FR, x, 5, lid, 0.5F);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w1, c, cLight, w1);
                    for (int x = x0; x < x0 + 4; x++) tone(H, FR, x, 8, 0.08F);
                }
                case 15 -> { // étroits
                    row(x0, 6, lash, lash, lash, lash);
                    row(x0, 7, w2, pupil, c, w2);
                }
                case 16 -> { // écarquillés
                    row(x0, 5, lash, lash, lash, lash);
                    row(x0, 6, w1, w1, w1, w1);
                    row(x0, 7, w1, pupil, shine, w1);
                    row(x0, 8, w1, c, cLight, w1);
                }
                case 18 -> { // cils longs
                    row(x0, 5, lash, lid, lid, lash);
                    set(H, FR, outer, 4, lash);
                    set(H, FR, outer + sx, 4, mix(lash, sBase, 0.4F));
                    set(H, FR, x0 + 1, 4, mix(lash, sBase, 0.5F));
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                }
                case 19 -> { // regard de côté
                    row(x0, 5, lash, lid, lid, lash);
                    row(x0, 6, w1, w1, pupil, shine);
                    row(x0, 7, w2, w2, cDark, c);
                }
                case 20 -> { // inquiets : paupière relevée vers le nez
                    set(H, FR, inner, 4, lash);
                    row(x0, 5, lash, lash, lash, lash);
                    set(H, FR, inner, 5, lid);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                }
                case 21 -> { // mi-clos
                    row(x0, 5, lid, lid, lid, lid);
                    row(x0, 6, lash, lash, lash, lash);
                    row(x0, 7, w2, c, cLight, w2);
                }
                case 22 -> { // fardés : ombre à paupières
                    for (int x = x0 - 1; x < x0 + 5; x++) {
                        blend(H, FR, x, 4, 0xFF7A4A8A, 0.22F);
                        blend(H, FR, x, 5, 0xFF7A4A8A, 0.4F);
                    }
                    row(x0, 5, lash, mix(lid, 0xFF7A4A8A, 0.4F), mix(lid, 0xFF7A4A8A, 0.4F), lash);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                }
                case 23 -> { // pétillants : deux reflets
                    row(x0, 5, lash, lid, lid, lash);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, shine, w2);
                }
                case 24 -> { // cernés
                    row(x0, 5, lash, lid, lid, lash);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                    for (int x = x0 - 1; x < x0 + 5; x++) {
                        blend(H, FR, x, 8, 0xFF4A3050, 0.32F);
                        blend(H, FR, x, 9, 0xFF4A3050, 0.16F);
                    }
                }
                case 25 -> { // yeux de chat : grand iris et pupille fendue
                    row(x0, 5, lash, lash, lash, lash);
                    set(H, FR, outer + sx, 4, lash);
                    row(x0, 6, c, pupil, cLight, cDark);
                    row(x0, 7, cDark, pupil, c, c);
                }
                default -> { // classiques (comme le personnage de référence)
                    row(x0, 5, lash, lid, lid, lash);
                    row(x0, 6, w1, pupil, shine, w1);
                    row(x0, 7, w2, cDark, c, w2);
                    for (int x = x0; x < x0 + 4; x++) tone(H, FR, x, 8, -0.06F);
                }
            }
        }
    }

    // --- Maquillage ------------------------------------------------------------------------

    /** Fard à paupières au-dessus des deux yeux (et un peu au coin extérieur). */
    private void shadow(int color, float a) {
        a = Math.min(1F, a * 1.5F);
        for (int e = 0; e < 2; e++) {
            int x0 = e == 0 ? 2 : 10;
            int outer = e == 0 ? x0 - 1 : x0 + 4;
            for (int x = x0 - 1; x < x0 + 5; x++) {
                blend(H, FR, x, 4, color, a);
                blend(H, FR, x, 3, color, a * 0.4F);
            }
            blend(H, FR, outer, 5, color, a * 0.7F);
            blend(H, FR, x0 + 1, 5, color, a * 0.45F);
            blend(H, FR, x0 + 2, 5, color, a * 0.45F);
        }
    }

    /** Trait d'eye-liner avec une petite virgule vers l'extérieur. */
    private void liner(float a) {
        for (int e = 0; e < 2; e++) {
            int x0 = e == 0 ? 2 : 10;
            int outer = e == 0 ? x0 - 1 : x0 + 4;
            for (int x = x0; x < x0 + 4; x++) blend(H, FR, x, 5, 0xFF141012, a);
            blend(H, FR, outer, 5, 0xFF141012, a);
            blend(H, FR, e == 0 ? outer - 1 : outer + 1, 4, 0xFF141012, a * 0.8F);
        }
    }

    /** Fard sous les yeux. */
    private void under(int color, float a) {
        for (int x = 1; x < 15; x++) if (x < 7 || x > 8) blend(H, FR, x, 8, color, a);
    }

    private void blush(int color, float a) {
        for (int x = 0; x < 16; x++) for (int y = 8; y < 13; y++) {
            float d = Math.min(sq((x + 0.5F - 3.5F) / 2.4F), sq((x + 0.5F - 12.5F) / 2.4F)) + sq((y + 0.5F - 10F) / 1.4F);
            if (d < 1) blend(H, FR, x, y, color, a * (1 - d));
        }
    }

    // --- Tatouages ---------------------------------------------------------------------------

    private void paintTattoos() {
        for (int slot = 0; slot < TATTOO_SLOTS; slot++) {
            int f = TATTOO + 4 * slot;
            int design = value[f];
            if (design <= 0 || design > Tattoos.ALL.length) continue;
            drawTattoo(Tattoos.ALL[design - 1], value[f + 1], value[f + 2], value[f + 3]);
        }
    }

    /** Dessine un motif centré en (cx, cy) sur un endroit du corps ; ce qui dépasse de la face est coupé. */
    private void drawTattoo(Tattoos.Design t, int place, int cx, int cy) {
        Box box = placeBox(place);
        Face face = placeFace(place);
        int[] r = rect(box, face);
        cx = Math.min(cx, r[2] - 1);
        cy = Math.min(cy, r[3] - 1);
        int y0 = cy - t.art().length / 2;
        if (t.zone() == Tattoos.BAND) {
            // Motif répété tout autour du membre.
            int x = 0;
            for (Face f : AROUND) {
                int w = rect(box, f)[2];
                for (int i = 0; i < w; i++, x++) {
                    for (int y = 0; y < t.art().length; y++) {
                        String row = t.art()[y];
                        inkAt(box, f, i, y0 + y, row.charAt(x % row.length()));
                    }
                }
            }
            return;
        }
        int x0 = cx - t.width() / 2;
        for (int y = 0; y < t.art().length; y++) {
            String row = t.art()[y];
            for (int x = 0; x < row.length(); x++) inkAt(box, face, x0 + x, y0 + y, row.charAt(x));
        }
    }

    private void inkAt(Box b, Face f, int x, int y, char c) {
        float a = Tattoos.alpha(c);
        if (a > 0) blend(b, f, x, y, Tattoos.color(c), a);
    }

    private void paintMakeup() {
        switch (value[MAKEUP]) {
            case 1 -> { // naturel
                shadow(0xFF9A6A50, 0.22F);
                blush(0xFFD8808A, 0.12F);
            }
            case 2 -> liner(0.85F);
            case 3, 14 -> { // smoky noir, gothique
                boolean goth = value[MAKEUP] == 14;
                shadow(0xFF201A20, goth ? 0.75F : 0.5F);
                liner(0.9F);
                under(0xFF201A20, goth ? 0.5F : 0.25F);
            }
            case 4 -> { // smoky brun
                shadow(0xFF5A3A2A, 0.5F);
                liner(0.7F);
                under(0xFF5A3A2A, 0.22F);
            }
            case 5 -> shadow(0xFFE07A9A, 0.45F);
            case 6 -> shadow(0xFFD8B050, 0.5F);
            case 7 -> shadow(0xFF4A7AD0, 0.45F);
            case 8 -> shadow(0xFF4AA070, 0.45F);
            case 9 -> shadow(0xFF8A5AB8, 0.45F);
            case 10 -> blush(0xFFE06A80, 0.3F);
            case 11 -> { // pommettes dorées
                for (int x = 0; x < 16; x++) for (int y = 7; y < 10; y++) {
                    float d = Math.min(sq((x + 0.5F - 3.5F) / 2.2F), sq((x + 0.5F - 12.5F) / 2.2F)) + sq((y + 0.5F - 8.5F) / 1F);
                    if (d < 1) blend(H, FR, x, y, 0xFFF0D088, 0.35F * (1 - d));
                }
            }
            case 12 -> { // glamour : liner, fard brun doré, joues
                shadow(0xFFB08050, 0.4F);
                liner(0.9F);
                blush(0xFFD8707A, 0.18F);
            }
            case 13 -> { // paillettes
                shadow(0xFFC8A8D8, 0.4F);
                for (int x = 1; x < 15; x++) for (int y = 3; y < 5; y++) {
                    if (noise(x, y, 99) > 0.4F) blend(H, FR, x, y, 0xFFFFFFFF, 0.6F);
                }
            }
            case 15 -> { // arc-en-ciel
                int[] colors = {0xFFE04A4A, 0xFFE0A040, 0xFFE0D040, 0xFF50B060, 0xFF4A80D8, 0xFF8A5AB8};
                for (int e = 0; e < 2; e++) {
                    int x0 = e == 0 ? 1 : 9;
                    for (int i = 0; i < 6; i++) {
                        int x = e == 0 ? x0 + 5 - i : x0 + i;
                        blend(H, FR, x, 4, colors[i], 0.5F);
                        blend(H, FR, x, 3, colors[i], 0.2F);
                    }
                }
            }
            default -> { }
        }
    }

    private void row(int x0, int y, int a, int b, int c, int d) {
        set(H, FR, x0, y, a);
        set(H, FR, x0 + 1, y, b);
        set(H, FR, x0 + 2, y, c);
        set(H, FR, x0 + 3, y, d);
    }

    /** Sourcil gauche défini par des points (x, y, force) ; le droit est symétrique. */
    private void brow(int color, float[][] points) {
        for (float[] p : points) {
            blend(H, FR, (int) p[0], (int) p[1], color, p[2]);
            blend(H, FR, 15 - (int) p[0], (int) p[1], color, p[2]);
        }
    }

    private void paintBrows() {
        int c = luminance(h[2]) > 0.55F ? h[1] : mix(h[2], h[0], 0.3F);
        switch (value[BROW]) {
            case 1 -> brow(c, new float[][] {{2, 4, 0.45F}, {3, 4, 0.55F}, {4, 4, 0.55F}, {5, 4, 0.45F}});
            case 2 -> brow(c, new float[][] {{1, 4, 0.7F}, {2, 4, 0.9F}, {3, 4, 0.95F}, {4, 4, 0.95F}, {5, 4, 0.9F},
                    {2, 3, 0.5F}, {3, 3, 0.7F}, {4, 3, 0.7F}, {5, 3, 0.6F}});
            case 3 -> brow(c, new float[][] {{1, 4, 0.6F}, {2, 3, 0.8F}, {3, 3, 0.85F}, {4, 3, 0.8F}, {5, 4, 0.7F}});
            case 4 -> brow(c, new float[][] {{1, 3, 0.7F}, {2, 3, 0.8F}, {3, 4, 0.85F}, {4, 4, 0.9F}, {5, 5, 0.85F}});
            case 5 -> brow(c, new float[][] {{1, 5, 0.6F}, {2, 4, 0.75F}, {3, 4, 0.8F}, {4, 3, 0.8F}, {5, 3, 0.7F}});
            case 6 -> brow(c, new float[][] {{2, 4, 0.85F}, {3, 4, 0.9F}, {4, 4, 0.9F}, {5, 4, 0.9F}, {6, 4, 0.75F},
                    {7, 4, 0.6F}});
            case 7 -> brow(c, new float[][] {{2, 4, 0.25F}, {3, 4, 0.35F}, {4, 4, 0.35F}, {5, 4, 0.3F}});
            case 8 -> {
                brow(c, new float[][] {{2, 4, 0.7F}, {3, 4, 0.85F}, {4, 4, 0.85F}, {5, 4, 0.8F}});
                set(H, FR, 12, 4, mix(sBase, sHi, 0.6F));
            }
            case 9 -> brow(c, new float[][] {{1, 4, 0.75F}, {2, 4, 0.85F}, {3, 4, 0.85F}, {4, 4, 0.85F}, {5, 4, 0.85F},
                    {6, 4, 0.6F}});
            case 10 -> brow(c, new float[][] {{1, 4, 0.8F}, {2, 3, 0.95F}, {3, 3, 0.95F}, {4, 3, 0.95F}, {5, 4, 0.85F},
                    {2, 4, 0.6F}, {3, 4, 0.7F}, {4, 4, 0.7F}});
            case 11 -> brow(c, new float[][] {{1, 5, 0.6F}, {2, 4, 0.75F}, {3, 3, 0.8F}, {4, 3, 0.8F}, {5, 4, 0.75F},
                    {6, 5, 0.5F}});
            case 12 -> brow(c, new float[][] {{2, 4, 0.35F}, {3, 4, 0.6F}, {4, 4, 0.3F}, {5, 4, 0.55F}, {3, 3, 0.2F}});
            case 13 -> brow(c, new float[][] {{3, 4, 0.8F}, {4, 4, 0.85F}, {5, 4, 0.8F}});
            case 14 -> brow(c, new float[][] {{1, 4, 0.85F}, {2, 4, 0.95F}, {3, 4, 0.95F}, {4, 4, 0.95F}, {5, 4, 0.95F},
                    {6, 4, 0.7F}, {1, 3, 0.5F}, {2, 3, 0.8F}, {3, 3, 0.85F}, {4, 3, 0.85F}, {5, 3, 0.75F}, {2, 5, 0.4F},
                    {4, 5, 0.35F}});
            case 15 -> brow(c, new float[][] {{1, 4, 0.45F}, {2, 3, 0.55F}, {3, 3, 0.6F}, {4, 3, 0.55F}, {5, 4, 0.45F}});
            case 16 -> brow(c, new float[][] {{1, 4, 0.9F}, {2, 4, 0.95F}, {3, 4, 0.95F}, {4, 4, 0.95F}, {5, 4, 0.95F},
                    {6, 4, 0.8F}, {1, 3, 0.6F}, {2, 3, 0.7F}, {3, 3, 0.75F}, {4, 3, 0.75F}, {5, 3, 0.7F}});
            case 17 -> brow(c, new float[][] {{1, 5, 0.7F}, {2, 5, 0.75F}, {3, 4, 0.8F}, {4, 4, 0.8F}, {5, 4, 0.75F}});
            case 18 -> brow(c, new float[][] {{2, 3, 0.7F}, {3, 3, 0.8F}, {4, 3, 0.8F}, {5, 3, 0.7F}});
            case 19 -> { // asymétriques : le droit est relevé
                for (int x = 2; x <= 5; x++) blend(H, FR, x, 4, c, 0.75F);
                for (int x = 10; x <= 13; x++) blend(H, FR, x, x == 13 ? 3 : 3, c, 0.75F);
                blend(H, FR, 13, 4, c, 0.4F);
            }
            case 20 -> { // rasés : deux encoches
                brow(c, new float[][] {{2, 4, 0.75F}, {3, 4, 0.85F}, {4, 4, 0.85F}, {5, 4, 0.8F}});
                set(H, FR, 3, 4, mix(sBase, sHi, 0.5F));
                set(H, FR, 12, 4, mix(sBase, sHi, 0.5F));
            }
            case 21 -> brow(c, new float[][] {{1, 5, 0.4F}, {2, 4, 0.6F}, {3, 4, 0.7F}, {4, 3, 0.6F}, {5, 3, 0.5F},
                    {6, 3, 0.3F}, {3, 3, 0.3F}});
            case 22 -> brow(c, new float[][] {{2, 4, 0.8F}, {3, 4, 0.85F}, {4, 4, 0.9F}, {5, 4, 0.95F}, {5, 3, 0.9F},
                    {4, 3, 0.6F}});
            case 23 -> brow(mix(c, sBase, 0.5F), new float[][] {{2, 4, 0.6F}, {3, 4, 0.7F}, {4, 4, 0.7F}, {5, 4, 0.6F}});
            default -> brow(c, new float[][] {{2, 4, 0.6F}, {3, 4, 0.75F}, {4, 4, 0.8F}, {5, 4, 0.75F},
                    {3, 3, 0.25F}, {4, 3, 0.3F}});
        }
    }

    private void paintNose() {
        switch (value[NOSE]) {
            case 1 -> { // petit
                for (int y = 7; y < 10; y++) {
                    tone(H, FR, 7, y, 0.07F);
                    tone(H, FR, 8, y, 0.07F);
                }
                tone(H, FR, 7, 10, -0.22F);
                tone(H, FR, 8, 10, -0.22F);
            }
            case 2 -> { // large
                for (int y = 5; y < 10; y++) {
                    tone(H, FR, 7, y, 0.1F);
                    tone(H, FR, 8, y, 0.1F);
                }
                for (int x = 6; x < 10; x++) tone(H, FR, x, 9, 0.12F);
                tone(H, FR, 5, 9, -0.15F);
                tone(H, FR, 10, 9, -0.15F);
                for (int x = 5; x < 11; x++) tone(H, FR, x, 10, x == 5 || x == 10 ? -0.32F : -0.2F);
                tone(H, FR, 7, 11, -0.08F);
                tone(H, FR, 8, 11, -0.08F);
            }
            case 3 -> { // retroussé
                for (int y = 6; y < 9; y++) {
                    tone(H, FR, 7, y, 0.08F);
                    tone(H, FR, 8, y, 0.08F);
                }
                tone(H, FR, 7, 9, 0.2F);
                tone(H, FR, 8, 9, 0.2F);
                tone(H, FR, 6, 10, -0.35F);
                tone(H, FR, 9, 10, -0.35F);
                tone(H, FR, 7, 10, -0.12F);
                tone(H, FR, 8, 10, -0.12F);
            }
            case 4 -> { // aquilin
                for (int y = 5; y < 10; y++) {
                    tone(H, FR, 7, y, 0.14F);
                    tone(H, FR, 8, y, -0.14F);
                }
                tone(H, FR, 7, 6, 0.22F);
                tone(H, FR, 9, 8, -0.1F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, -0.24F);
                tone(H, FR, 8, 10, -0.34F);
            }
            case 5 -> { // rond
                soft(H, FR, 8, 9.4F, 2.2F, 1.4F, 0.2F);
                tone(H, FR, 5, 10, -0.28F);
                tone(H, FR, 10, 10, -0.28F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, -0.16F);
            }
            case 6 -> { // fin
                for (int y = 5; y < 10; y++) {
                    tone(H, FR, 7, y, 0.1F);
                    tone(H, FR, 8, y, -0.12F);
                }
                tone(H, FR, 7, 10, -0.18F);
                tone(H, FR, 8, 10, -0.24F);
            }
            case 7 -> { // court
                for (int y = 7; y < 10; y++) {
                    tone(H, FR, 7, y, 0.1F);
                    tone(H, FR, 8, y, 0.1F);
                }
                tone(H, FR, 6, 9, -0.25F);
                tone(H, FR, 9, 9, -0.25F);
                tone(H, FR, 7, 10, -0.1F);
                tone(H, FR, 8, 10, -0.1F);
            }
            case 8 -> { // long
                for (int y = 4; y < 11; y++) {
                    tone(H, FR, 7, y, 0.1F);
                    tone(H, FR, 8, y, 0.1F);
                    if (y > 5) tone(H, FR, 6, y, -0.07F);
                }
                tone(H, FR, 7, 10, 0.16F);
                tone(H, FR, 8, 10, 0.16F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 11, -0.22F);
            }
            case 9 -> { // pointu
                for (int y = 5; y < 10; y++) tone(H, FR, 7, y, 0.14F);
                tone(H, FR, 7, 10, 0.2F);
                tone(H, FR, 8, 10, 0.12F);
                tone(H, FR, 7, 11, -0.25F);
                tone(H, FR, 8, 11, -0.2F);
                tone(H, FR, 6, 10, -0.12F);
            }
            case 10 -> { // épaté
                for (int y = 6; y < 10; y++) {
                    tone(H, FR, 7, y, 0.1F);
                    tone(H, FR, 8, y, 0.1F);
                }
                for (int x = 5; x < 11; x++) tone(H, FR, x, 9, 0.08F);
                for (int x = 4; x < 12; x++) tone(H, FR, x, 10, x == 4 || x == 11 ? -0.35F : -0.2F);
            }
            case 11 -> { // cassé : arête qui dévie
                tone(H, FR, 7, 5, 0.14F);
                tone(H, FR, 7, 6, 0.14F);
                tone(H, FR, 8, 7, 0.16F);
                tone(H, FR, 8, 8, 0.14F);
                tone(H, FR, 7, 9, 0.14F);
                tone(H, FR, 6, 7, -0.12F);
                tone(H, FR, 9, 6, -0.08F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, x == 6 || x == 9 ? -0.3F : -0.2F);
            }
            case 12 -> { // grec : arête droite depuis le front
                for (int y = 3; y < 10; y++) {
                    tone(H, FR, 7, y, 0.1F);
                    tone(H, FR, 8, y, 0.1F);
                    tone(H, FR, 6, y, -0.06F);
                }
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, -0.22F);
            }
            case 13 -> { // bossu
                for (int y = 5; y < 10; y++) {
                    tone(H, FR, 7, y, 0.08F);
                    tone(H, FR, 8, y, 0.08F);
                }
                soft(H, FR, 8, 7.5F, 1.2F, 1, 0.25F);
                tone(H, FR, 6, 8, -0.12F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, -0.25F);
            }
            case 14 -> { // mutin : petit bout relevé
                tone(H, FR, 7, 7, 0.08F);
                tone(H, FR, 8, 7, 0.08F);
                tone(H, FR, 7, 8, 0.08F);
                tone(H, FR, 8, 8, 0.08F);
                tone(H, FR, 7, 9, 0.18F);
                tone(H, FR, 8, 9, 0.18F);
                tone(H, FR, 7, 10, -0.3F);
                tone(H, FR, 8, 10, -0.3F);
            }
            case 15 -> { // large et plat
                for (int x = 6; x < 10; x++) for (int y = 7; y < 10; y++) tone(H, FR, x, y, 0.06F);
                for (int x = 5; x < 11; x++) tone(H, FR, x, 10, x == 5 || x == 10 ? -0.3F : -0.2F);
            }
            case 16 -> { // fin et long
                for (int y = 4; y < 11; y++) {
                    tone(H, FR, 7, y, 0.12F);
                    tone(H, FR, 8, y, -0.1F);
                }
                tone(H, FR, 7, 11, -0.22F);
                tone(H, FR, 8, 11, -0.22F);
            }
            case 17 -> { // arrondi
                soft(H, FR, 8, 9, 1.6F, 1.2F, 0.16F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, -0.18F);
            }
            case 18 -> { // crochu : le bout descend
                for (int y = 5; y < 10; y++) {
                    tone(H, FR, 7, y, 0.14F);
                    tone(H, FR, 8, y, -0.12F);
                }
                tone(H, FR, 7, 10, 0.12F);
                tone(H, FR, 8, 10, 0.12F);
                tone(H, FR, 7, 11, -0.3F);
                tone(H, FR, 8, 11, -0.3F);
            }
            case 19 -> { // petit retroussé
                tone(H, FR, 7, 8, 0.1F);
                tone(H, FR, 8, 8, 0.1F);
                tone(H, FR, 7, 9, 0.18F);
                tone(H, FR, 8, 9, 0.18F);
                tone(H, FR, 6, 10, -0.3F);
                tone(H, FR, 9, 10, -0.3F);
            }
            case 20 -> { // boxeur : écrasé et dévié
                soft(H, FR, 8, 8.5F, 2.5F, 1.6F, 0.1F);
                tone(H, FR, 6, 7, -0.15F);
                tone(H, FR, 9, 7, -0.1F);
                for (int x = 5; x < 11; x++) tone(H, FR, x, 10, -0.22F);
            }
            case 21 -> { // romain
                for (int y = 4; y < 10; y++) {
                    tone(H, FR, 7, y, 0.13F);
                    tone(H, FR, 8, y, 0.13F);
                }
                soft(H, FR, 7.5F, 6, 1, 1, 0.15F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, -0.25F);
                tone(H, FR, 5, 10, -0.12F);
                tone(H, FR, 10, 10, -0.12F);
            }
            default -> { // droit (comme le personnage de référence)
                for (int y = 5; y < 10; y++) {
                    tone(H, FR, 7, y, 0.12F);
                    tone(H, FR, 8, y, 0.12F);
                    if (y > 5) tone(H, FR, 6, y, -0.08F);
                }
                tone(H, FR, 7, 9, 0.16F);
                tone(H, FR, 8, 9, 0.16F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 10, x == 6 || x == 9 ? -0.3F : -0.2F);
                tone(H, FR, 7, 11, -0.08F);
                tone(H, FR, 8, 11, -0.08F);
            }
        }
    }

    private int lipColor() {
        int l = value[LIP];
        return mix(SKIN_TONES[value[SKIN]], LIP_TINTS[l], LIP_AMOUNTS[l]);
    }

    private void lips(int y, int x0, int x1, int color, float a) {
        for (int x = x0; x <= x1; x++) blend(H, FR, x, y, color, a);
    }

    private void paintMouth() {
        int lip = lipColor();
        int line = mix(mix(sDeep, lip, 0.35F), 0xFF2A1C18, 0.25F);
        int lipLight = mix(lip, sHi, 0.3F);
        int teeth = 0xFFEDE8E0;
        switch (value[MOUTH]) {
            case 1 -> { // sourire
                lips(12, 6, 9, line, 0.8F);
                blend(H, FR, 5, 11, line, 0.7F);
                blend(H, FR, 10, 11, line, 0.7F);
                blend(H, FR, 4, 10, line, 0.35F);
                blend(H, FR, 11, 10, line, 0.35F);
                lips(13, 6, 9, lip, 0.4F);
                soft(H, FR, 4, 11.5F, 1.6F, 1.4F, 0.08F);
                soft(H, FR, 12, 11.5F, 1.6F, 1.4F, 0.08F);
            }
            case 2 -> { // grand sourire
                lips(11, 5, 10, line, 0.8F);
                lips(12, 6, 9, teeth, 1F);
                blend(H, FR, 5, 12, line, 0.8F);
                blend(H, FR, 10, 12, line, 0.8F);
                lips(13, 6, 9, lip, 0.6F);
                blend(H, FR, 4, 11, line, 0.5F);
                blend(H, FR, 11, 11, line, 0.5F);
            }
            case 3 -> { // pulpeuse
                lips(11, 5, 10, lip, 0.55F);
                blend(H, FR, 7, 11, lip, 0.35F);
                blend(H, FR, 8, 11, lip, 0.35F);
                lips(12, 5, 10, line, 0.75F);
                lips(13, 5, 10, lip, 0.7F);
                lips(13, 7, 8, lipLight, 0.5F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 14, -0.1F);
            }
            case 4 -> { // moue
                lips(12, 6, 9, line, 0.8F);
                blend(H, FR, 5, 13, line, 0.6F);
                blend(H, FR, 10, 13, line, 0.6F);
                lips(13, 6, 9, lip, 0.3F);
            }
            case 5 -> { // sérieuse
                lips(12, 4, 11, line, 0.7F);
                blend(H, FR, 4, 12, line, 0.35F);
                blend(H, FR, 11, 12, line, 0.35F);
            }
            case 6 -> { // en coin
                lips(12, 5, 9, line, 0.8F);
                blend(H, FR, 10, 11, line, 0.7F);
                blend(H, FR, 11, 10, line, 0.4F);
                lips(13, 6, 8, lip, 0.4F);
            }
            case 7 -> { // étonnée
                lips(11, 7, 8, lip, 0.7F);
                for (int y = 12; y < 14; y++) {
                    blend(H, FR, 6, y, lip, 0.7F);
                    blend(H, FR, 9, y, lip, 0.7F);
                    set(H, FR, 7, y, 0xFF3A2020);
                    set(H, FR, 8, y, 0xFF3A2020);
                }
                lips(14, 7, 8, lip, 0.6F);
            }
            case 8 -> lips(12, 6, 9, line, 0.5F); // fine
            case 9 -> { // boudeuse
                lips(11, 7, 8, lip, 0.4F);
                lips(12, 6, 9, line, 0.8F);
                lips(13, 6, 9, lip, 0.6F);
                blend(H, FR, 5, 12, line, 0.4F);
                blend(H, FR, 10, 12, line, 0.4F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 14, -0.1F);
            }
            case 10 -> { // triste
                lips(12, 6, 9, line, 0.75F);
                blend(H, FR, 5, 13, line, 0.7F);
                blend(H, FR, 10, 13, line, 0.7F);
                blend(H, FR, 4, 14, line, 0.35F);
                blend(H, FR, 11, 14, line, 0.35F);
                lips(13, 7, 8, lip, 0.35F);
            }
            case 11 -> { // dents serrées
                lips(11, 5, 10, line, 0.7F);
                lips(12, 5, 10, teeth, 1F);
                blend(H, FR, 7, 12, line, 0.25F);
                blend(H, FR, 9, 12, line, 0.2F);
                lips(13, 5, 10, line, 0.7F);
            }
            case 12 -> { // rictus
                lips(12, 5, 8, line, 0.8F);
                blend(H, FR, 9, 11, line, 0.7F);
                blend(H, FR, 10, 11, line, 0.5F);
                blend(H, FR, 4, 13, line, 0.5F);
                lips(13, 6, 7, lip, 0.35F);
            }
            case 13 -> { // pincée
                lips(12, 6, 9, line, 0.9F);
                for (int x = 6; x < 10; x++) {
                    tone(H, FR, x, 11, -0.05F);
                    tone(H, FR, x, 13, 0.05F);
                }
            }
            case 15 -> { // sourire timide
                lips(12, 6, 9, line, 0.7F);
                blend(H, FR, 5, 11, line, 0.45F);
                blend(H, FR, 10, 11, line, 0.45F);
                lips(13, 7, 8, lip, 0.4F);
            }
            case 16 -> { // ouverte
                lips(11, 6, 9, lip, 0.6F);
                lips(12, 6, 9, 0xFF3A2020, 1F);
                lips(13, 6, 9, lip, 0.6F);
            }
            case 17 -> { // langue tirée
                lips(12, 5, 10, line, 0.8F);
                set(H, FR, 7, 13, 0xFFD06070);
                set(H, FR, 8, 13, 0xFFD06070);
                set(H, FR, 7, 14, 0xFFC05060);
                set(H, FR, 8, 14, 0xFFB04858);
            }
            case 18 -> { // grimace en zigzag
                for (int x = 5; x <= 10; x++) blend(H, FR, x, x % 2 == 1 ? 12 : 13, line, 0.75F);
            }
            case 19 -> { // lèvre mordue
                lips(12, 6, 9, line, 0.8F);
                set(H, FR, 7, 13, teeth);
                set(H, FR, 8, 13, teeth);
                lips(14, 6, 9, lip, 0.3F);
            }
            case 20 -> { // sourire à gauche
                lips(12, 6, 10, line, 0.8F);
                blend(H, FR, 5, 11, line, 0.7F);
                blend(H, FR, 4, 10, line, 0.4F);
                lips(13, 7, 9, lip, 0.4F);
            }
            case 21 -> { // sifflote : petite bouche ronde
                set(H, FR, 7, 12, 0xFF3A2020);
                set(H, FR, 8, 12, 0xFF3A2020);
                for (int[] p : new int[][] {{6, 12}, {9, 12}, {7, 11}, {8, 11}, {7, 13}, {8, 13}}) blend(H, FR, p[0], p[1], lip, 0.7F);
            }
            case 22 -> { // mince sourire
                lips(12, 5, 10, line, 0.45F);
                blend(H, FR, 4, 11, line, 0.3F);
                blend(H, FR, 11, 11, line, 0.3F);
            }
            case 23 -> { // large
                lips(11, 6, 9, lip, 0.25F);
                lips(12, 4, 11, line, 0.75F);
                lips(13, 5, 10, lip, 0.4F);
            }
            case 14 -> { // charnue
                lips(11, 5, 10, lip, 0.6F);
                lips(12, 4, 11, line, 0.7F);
                lips(13, 4, 11, lip, 0.75F);
                lips(14, 6, 9, lip, 0.45F);
                lips(13, 7, 8, lipLight, 0.5F);
            }
            default -> { // neutre (comme le personnage de référence)
                lips(11, 6, 9, lip, 0.3F);
                lips(12, 5, 10, line, 0.6F);
                lips(12, 6, 9, line, 0.8F);
                lips(13, 6, 9, lip, 0.45F);
                for (int x = 6; x < 10; x++) tone(H, FR, x, 14, -0.07F);
            }
        }
    }

    // --- Corps (torse : 16 × 24 pixels) ------------------------------------------------------

    private void paintTorso() {
        int seed = 31;
        for (Face f : Face.values()) skin(BODY, f, seed++);
        soft(BODY, Face.TOP, 8, 4, 9, 5, 0.12F);
        Face fr = Face.FRONT;
        Face bk = Face.BACK;
        int body = value[BODY_SHAPE];
        int shape = BODY_BASE[body];
        float m = BODY_RELIEF[body]; // relief des muscles
        // Cou : ombre de la tête, creux, clavicules.
        soft(BODY, fr, 8, 0, 4.5F, 2.2F, -0.2F);
        soft(BODY, fr, 8, 2.5F, 1.2F, 1F, -0.15F);
        stroke(BODY, fr, 2, 2, 6, 3, 0.14F);
        stroke(BODY, fr, 9, 3, 13, 2, 0.14F);
        stroke(BODY, fr, 2, 3, 6, 4, -0.07F);
        stroke(BODY, fr, 9, 4, 13, 3, -0.07F);
        // Épaules et côtés.
        for (int y = 0; y < 24; y++) {
            tone(BODY, fr, 0, y, -0.12F);
            tone(BODY, fr, 15, y, -0.12F);
            tone(BODY, bk, 0, y, -0.12F);
            tone(BODY, bk, 15, y, -0.12F);
        }
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT}) {
            int back = f == Face.RIGHT ? 0 : 7;
            for (int y = 0; y < 24; y++) {
                tone(BODY, f, back, y, -0.12F);
                tone(BODY, f, f == Face.RIGHT ? 1 : 6, y, -0.05F);
            }
            soft(BODY, f, 4, 6, 3, 5, 0.06F);
        }
        // Pectoraux.
        soft(BODY, fr, 4.5F, 6F, 3.5F, 2.6F, 0.1F * m);
        soft(BODY, fr, 11.5F, 6F, 3.5F, 2.6F, 0.1F * m);
        stroke(BODY, fr, 2, 8, 4, 9.4F, -0.13F * m);
        stroke(BODY, fr, 4, 9.4F, 7, 9.6F, -0.16F * m);
        stroke(BODY, fr, 9, 9.6F, 12, 9.4F, -0.16F * m);
        stroke(BODY, fr, 12, 9.4F, 14, 8, -0.13F * m);
        for (int y = 4; y < 10; y++) {
            tone(BODY, fr, 7, y, -0.07F * m);
            tone(BODY, fr, 8, y, -0.05F * m);
        }
        if (!hasTop(value[UNDERWEAR_STYLE])) {
            int nipple = mix(sBase, mix(sDeep, 0xFF9A5A50, 0.4F), 0.5F);
            blend(BODY, fr, 4, 8, nipple, 0.75F);
            blend(BODY, fr, 11, 8, nipple, 0.75F);
        }
        switch (shape) {
            case 1 -> { // athlétique : abdominaux, obliques, ligne en V
                for (int y = 10; y < 19; y++) {
                    tone(BODY, fr, 7, y, -0.12F);
                    tone(BODY, fr, 8, y, -0.06F);
                }
                for (int row : new int[] {11, 14, 17}) {
                    stroke(BODY, fr, 4, row, 6, row + 0.3F, -0.14F);
                    stroke(BODY, fr, 9, row + 0.3F, 11, row, -0.14F);
                    for (int x : new int[] {5, 6, 9, 10}) tone(BODY, fr, x, row - 1, 0.08F);
                }
                stroke(BODY, fr, 3, 10, 3, 17, -0.1F);
                stroke(BODY, fr, 12, 10, 12, 17, -0.1F);
                stroke(BODY, fr, 3, 18, 6, 22, -0.12F);
                stroke(BODY, fr, 12, 18, 9, 22, -0.12F);
                soft(BODY, fr, 1.5F, 13, 1.5F, 4, -0.08F);
                soft(BODY, fr, 14.5F, 13, 1.5F, 4, -0.08F);
            }
            case 2 -> { // fine : côtes légères, taille étroite
                for (int y = 8; y < 24; y++) {
                    tone(BODY, fr, 1, y, -0.08F);
                    tone(BODY, fr, 14, y, -0.08F);
                }
                stroke(BODY, fr, 2, 11, 4, 12, -0.07F);
                stroke(BODY, fr, 13, 11, 11, 12, -0.07F);
                for (int y = 11; y < 18; y++) tone(BODY, fr, 7, y, -0.05F);
            }
            case 3 -> { // ronde : ventre
                soft(BODY, fr, 8, 15, 6.5F, 5.5F, 0.1F);
                stroke(BODY, fr, 2, 19, 5, 20.5F, -0.16F);
                stroke(BODY, fr, 5, 20.5F, 10, 20.5F, -0.16F);
                stroke(BODY, fr, 10, 20.5F, 13, 19, -0.16F);
                soft(BODY, fr, 1, 15, 2, 6, -0.12F);
                soft(BODY, fr, 15, 15, 2, 6, -0.12F);
            }
            default -> { // normale
                for (int y = 11; y < 18; y++) tone(BODY, fr, 7, y, -0.05F);
                stroke(BODY, fr, 4, 13, 6, 13.3F, -0.05F);
                stroke(BODY, fr, 9, 13.3F, 11, 13, -0.05F);
                soft(BODY, fr, 1.5F, 14, 1.5F, 4, -0.06F);
                soft(BODY, fr, 14.5F, 14, 1.5F, 4, -0.06F);
            }
        }
        switch (BODY_EXTRA[body]) {
            case 1 -> { // côtes visibles
                for (int r : new int[] {10, 12, 14}) {
                    stroke(BODY, fr, 1, r, 4, r + 0.5F, -0.12F);
                    stroke(BODY, fr, 14, r, 11, r + 0.5F, -0.12F);
                }
            }
            case 2 -> { // gros ventre
                soft(BODY, fr, 8, 16, 7, 6, 0.1F);
                stroke(BODY, fr, 3, 21, 12, 21, -0.14F);
            }
            case 3 -> { // épaules larges
                soft(BODY, fr, 1.5F, 2, 2.5F, 2.5F, 0.14F);
                soft(BODY, fr, 14.5F, 2, 2.5F, 2.5F, 0.14F);
                soft(BODY, bk, 1.5F, 2, 2.5F, 2.5F, 0.12F);
                soft(BODY, bk, 14.5F, 2, 2.5F, 2.5F, 0.12F);
            }
            case 4 -> { // taille fine
                soft(BODY, fr, 0.5F, 16, 1.6F, 4, -0.16F);
                soft(BODY, fr, 15.5F, 16, 1.6F, 4, -0.16F);
            }
            default -> { }
        }
        if (BODY_HAIR[body]) { // poils du torse et ligne sous le nombril
            for (int x = 3; x < 13; x++) for (int y = 5; y < 11; y++) {
                float edge = Math.abs(x - 7.5F) / 5F;
                if (noise(x, y, 97) > 0.1F + edge * 0.6F) beardAt(BODY, fr, x, y, 0.35F);
            }
            for (int y = 11; y < 19; y++) for (int x = 7; x <= 8; x++) if (noise(x, y, 98) > 0.2F) beardAt(BODY, fr, x, y, 0.3F);
        }
        // Nombril.
        int navelY = shape == 3 ? 16 : 18;
        tone(BODY, fr, 7, navelY, -0.38F);
        tone(BODY, fr, 8, navelY, -0.22F);
        tone(BODY, fr, 7, navelY - 1, -0.1F);
        // Dos : omoplates, colonne, creux des reins.
        soft(BODY, bk, 4, 5, 3.2F, 3, 0.1F * m);
        soft(BODY, bk, 12, 5, 3.2F, 3, 0.1F * m);
        stroke(BODY, bk, 3, 8, 6, 9, -0.1F * m);
        stroke(BODY, bk, 13, 8, 10, 9, -0.1F * m);
        for (int y = 2; y < 21; y++) {
            tone(BODY, bk, 7, y, -0.09F);
            tone(BODY, bk, 8, y, -0.05F);
        }
        soft(BODY, bk, 8, 0, 4, 2, -0.12F);
        tone(BODY, bk, 5, 20, -0.15F);
        tone(BODY, bk, 10, 20, -0.15F);
    }

    /** Bras : épaule, biceps, coude, main et doigts. */
    private void paintArm(Box arm, boolean right) {
        int seed = right ? 61 : 71;
        for (Face f : Face.values()) skin(arm, f, seed++);
        int w = arm.w * K;
        float m = Math.min(1.6F, BODY_RELIEF[value[BODY_SHAPE]]);
        for (int x = 0; x < w; x++) for (int y = 0; y < 8; y++) tone(arm, Face.BOTTOM, x, y, -0.12F);
        soft(arm, Face.TOP, w / 2F, 4, w, 5, 0.12F);
        for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
            int inner = (f == Face.FRONT) == right ? w - 1 : 0;
            int outer = inner == 0 ? w - 1 : 0;
            soft(arm, f, w / 2F, 2.5F, w * 0.75F, 3.5F, 0.12F * m);   // épaule
            soft(arm, f, w / 2F, 8.5F, w * 0.45F, 3F, 0.07F * m);     // biceps
            for (int x = 0; x < w; x++) {
                float toInner = Math.abs(x - inner) / (float) (w - 1);
                float amount = -0.11F * (1 - toInner) * (1 - toInner) - 0.03F * toInner * toInner;
                for (int y = 0; y < 24; y++) tone(arm, f, x, y, amount);
            }
            stroke(arm, f, 1, 12, w - 2, 12, -0.07F);                 // pli du coude
            soft(arm, f, w / 2F, 15.5F, w * 0.4F, 2.5F, 0.05F);       // avant-bras
            stroke(arm, f, 0, 19, w - 1, 19, -0.06F);                 // poignet
            // Main : jointures, doigts.
            for (int x = 0; x < w; x++) {
                if (x % 2 == 1) {
                    tone(arm, f, x, 22, -0.04F);
                    tone(arm, f, x, 23, -0.06F);
                } else {
                    tone(arm, f, x, 20, 0.04F);
                }
                tone(arm, f, x, 23, -0.04F);
            }
        }
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT}) {
            boolean innerSide = (f == Face.LEFT) == right;
            for (int x = 0; x < 8; x++) {
                for (int y = 0; y < 24; y++) if (innerSide) tone(arm, f, x, y, -0.12F);
                if (x % 2 == 1) tone(arm, f, x, 23, -0.05F);
            }
            soft(arm, f, 4, 2.5F, 5, 3.5F, 0.1F * m);
            stroke(arm, f, 0, 12, 7, 12, -0.06F);
        }
    }

    /** Jambe : cuisse, genou, tibia, cheville, orteils, plante du pied. */
    private void paintLeg(Box leg, boolean right) {
        int seed = right ? 81 : 91;
        for (Face f : Face.values()) skin(leg, f, seed++);
        for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) blend(leg, Face.BOTTOM, x, y, sHi, 0.25F);
        Face fr = Face.FRONT;
        Face bk = Face.BACK;
        int inner = right ? 7 : 0;
        int outer = right ? 0 : 7;
        for (int x = 0; x < 8; x++) {
            float toInner = Math.abs(x - inner) / 7F;
            float amount = -0.12F * (1 - toInner) * (1 - toInner) - 0.04F * toInner * toInner;
            for (int y = 0; y < 24; y++) tone(leg, fr, x, y, amount);
        }
        soft(leg, fr, 4, 7, 3.5F, 5, 0.08F);                          // cuisse
        soft(leg, fr, 4, 13, 2, 1.6F, 0.14F);                         // rotule
        stroke(leg, fr, 2, 15, 5, 15, -0.12F);                        // sous le genou
        stroke(leg, fr, right ? 3 : 4, 16, right ? 3 : 4, 20, 0.08F); // tibia
        tone(leg, fr, outer, 20, -0.12F);                             // cheville
        stroke(leg, fr, 0, 21, 7, 21, -0.05F);
        for (int x = 0; x < 8; x++) {                                 // orteils
            boolean gap = x % 2 == (right ? 1 : 0);
            tone(leg, fr, x, 22, gap ? -0.04F : 0.03F);
            tone(leg, fr, x, 23, gap ? -0.08F : -0.02F);
        }
        soft(leg, bk, 4, 13, 3, 1.2F, -0.14F);                        // creux du genou
        soft(leg, bk, 4, 17, 2.8F, 3, 0.1F);                          // mollet
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT, Face.BACK}) {
            for (int x = 0; x < 8; x++) tone(leg, f, x, 23, -0.12F);
        }
        Face innerSide = right ? Face.LEFT : Face.RIGHT;
        for (int x = 0; x < 8; x++) for (int y = 0; y < 24; y++) tone(leg, innerSide, x, y, -0.12F);
        soft(leg, right ? Face.RIGHT : Face.LEFT, 4, 7, 3, 6, 0.06F);
    }

    // --- Caleçon ---------------------------------------------------------------------------

    /** Couleur du tissu en (x, y) d'une face, selon le motif choisi. */
    private int cloth(int x, int y, int c) {
        return switch (UNDERWEAR_PATTERN[value[UNDERWEAR_STYLE]]) {
            case 4 -> (y / 3) % 2 == 0 ? mix(c, 0xFFFFFFFF, 0.42F) : c; // rayures larges
            case 5 -> {                                                   // camouflage
                float n = smoothNoise(x, y, 3F, 41);
                float n2 = smoothNoise(x + 9, y + 4, 2.2F, 43);
                yield n > 0.25F ? shade(c, 0.62F) : n2 > 0.3F ? mix(c, 0xFFB0A070, 0.35F) : c;
            }
            case 6 -> (Math.floorMod(x + y, 6) < 3) == (Math.floorMod(x - y, 6) < 3) ? mix(c, 0xFFFFFFFF, 0.3F) : c;
            case 7 -> x % 2 == 0 ? mix(c, 0xFFFFFFFF, 0.3F) : c; // rayures fines
            case 8 -> mix(c, mix(0xFFE8D040, 0xFF40A0D8, 0.5F + 0.5F * smoothNoise(x, y, 4F, 45)),
                    0.35F + 0.25F * smoothNoise(x + 3, y, 3F, 47)); // tie-dye
            case 1 -> (x / 2) % 2 == 0 ? mix(c, 0xFFFFFFFF, 0.42F) : c; // rayé
            case 2 -> {                                                   // à carreaux
                boolean a = (x / 4) % 2 == 0;
                boolean b = (y / 4) % 2 == 0;
                yield a == b ? mix(c, 0xFFFFFFFF, 0.28F) : a ? shade(c, 0.85F) : c;
            }
            case 3 -> (x % 4 == 1 && y % 4 == 1) || (x % 4 == 3 && y % 4 == 3) ? mix(c, 0xFFFFFFFF, 0.6F) : c; // pois
            default -> c;
        };
    }

    /** Tissu (motif + grain + ombres des côtés) sur les lignes y0 à y1-1 des quatre côtés. */
    private void clothBand(Box b, int y0, int y1, int c) {
        for (Face f : AROUND) {
            int[] r = rect(b, f);
            float side = f == Face.RIGHT || f == Face.LEFT ? 0.9F : 1F;
            for (int x = 0; x < r[2]; x++) {
                for (int y = y0; y < Math.min(y1, r[3]); y++) {
                    float grain = 1F + noise(x, y, b.u * 7 + f.ordinal()) * 0.025F;
                    set(b, f, x, y, shade(cloth(x, y, c), side * grain));
                }
            }
        }
    }

    private void clothTone(Box b, Face f, int x, int y, float amount) {
        int c = get(b, f, x, y);
        if (c == 0) return;
        set(b, f, x, y, amount > 0 ? mix(c, 0xFFFFFFFF, amount) : shade(c, 1F + amount));
    }

    /** Couleur de peau « neuve » (pour dégager le décolleté de la brassière). */
    private int skinAt(Face f, int x, int y) {
        return shade(sBase, 1F + noise(x, y, 33 + f.ordinal()) * 0.018F);
    }

    private void paintUnderwear() {
        int c = COLORS[value[UNDERWEAR_COLOR]];
        int style = value[UNDERWEAR_STYLE];
        int length = UNDERWEAR_LENGTH[style];
        boolean boxer = length <= 3;
        boolean top = hasTop(style);
        boolean tank = style == 12 || style == 21;
        boolean lightCloth = luminance(c) > 0.6F;
        int band = lightCloth ? shade(c, 0.62F) : 0xFFDCDCDA;
        int bandStripe = lightCloth ? shade(c, 0.5F) : 0xFFB4B4B2;
        // Ceinture élastique (blanche à liseré gris, comme le boxer de référence) + bas du ventre.
        clothBand(BODY, 19, 24, c);
        for (Face f : AROUND) {
            int[] r = rect(BODY, f);
            for (int x = 0; x < r[2]; x++) {
                set(BODY, f, x, 19, shade(band, 1F + noise(x, 19, 5) * 0.02F));
                set(BODY, f, x, 20, bandStripe);
            }
        }
        for (int x = 0; x < 16; x++) for (int y = 0; y < 8; y++) set(BODY, Face.BOTTOM, x, y, shade(c, 0.75F));
        for (int x = 0; x < 16; x++) tone(BODY, Face.FRONT, x, 18, -0.08F); // ombre de la ceinture
        // Jambes.
        for (Box leg : new Box[] {RIGHT_LEG, LEFT_LEG}) {
            boolean right = leg == RIGHT_LEG;
            clothBand(leg, 0, length, c);
            for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) set(leg, Face.TOP, x, y, shade(c, 0.7F));
            int inner = right ? 7 : 0;
            for (int y = 0; y < length; y++) {
                clothTone(leg, Face.FRONT, inner, y, -0.16F);
                clothTone(leg, Face.BACK, right ? 0 : 7, y, -0.12F);
            }
            // Ourlet (un peu irrégulier) et ombre sur la cuisse.
            for (Face f : AROUND) {
                for (int x = 0; x < 8; x++) {
                    clothTone(leg, f, x, length - 1, -0.18F);
                    if (noise(x, length, leg.u + f.ordinal()) > 0.6F) clothTone(leg, f, x, length - 2, -0.08F);
                    tone(leg, f, x, length, -0.1F);
                }
            }
            if (boxer) {
                // Forme de l'entrejambe (en V vers l'intérieur) et léger reflet.
                for (int y = 0; y < length; y++) {
                    int vx = right ? 4 + y : 3 - y;
                    clothTone(leg, Face.FRONT, right ? vx - 2 : vx + 2, y, 0.06F);
                    clothTone(leg, Face.FRONT, vx, y, -0.2F);
                }
                for (int x = 0; x < 16; x++) {
                    if (x == 7 || x == 8) clothTone(BODY, Face.FRONT, x, 23, -0.14F);
                }
            } else {
                // Plis du tissu.
                clothTone(leg, Face.FRONT, right ? 2 : 5, 2, 0.1F);
                clothTone(leg, Face.FRONT, right ? 3 : 4, 3, 0.08F);
                clothTone(leg, Face.FRONT, right ? 4 : 3, 6, -0.12F);
                clothTone(leg, Face.FRONT, right ? 5 : 2, 7, -0.12F);
                clothTone(leg, Face.BACK, 3, 1, 0.08F);
                clothTone(leg, Face.BACK, 4, 1, 0.08F);
            }
        }
        if (!boxer) { // braguette
            for (int y = 0; y < 4; y++) clothTone(RIGHT_LEG, Face.FRONT, 6, y, -0.18F);
            clothTone(LEFT_LEG, Face.FRONT, 0, 1, 0.4F);
        }
        for (int x = 0; x < 16; x++) clothTone(BODY, Face.FRONT, x, 23, -0.08F);
        if (style == 17) { // short de bain : cordon à la ceinture
            clothTone(BODY, Face.FRONT, 7, 20, 0.5F);
            clothTone(BODY, Face.FRONT, 8, 20, 0.5F);
            clothTone(BODY, Face.FRONT, 7, 21, 0.4F);
            clothTone(BODY, Face.FRONT, 8, 22, 0.4F);
        }
        if (tank) {
            // Débardeur : tout le torse, encolure ronde et larges bretelles.
            clothBand(BODY, 3, 19, c);
            for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
                for (int y = 0; y < 3; y++) for (int x = 2; x < 14; x++) {
                    if (x <= 4 || x >= 11) set(BODY, f, x, y, shade(cloth(x, y, c), 1F + noise(x, y, 9) * 0.02F));
                }
            }
            for (int y = 3; y < 6; y++) {
                for (int x = 0; x < 16; x++) {
                    if (Math.abs(x - 7.5F) <= 3.5F - (y - 3)) set(BODY, Face.FRONT, x, y, skinAt(Face.FRONT, x, y));
                }
            }
            for (int x = 0; x < 16; x++) clothTone(BODY, Face.FRONT, x, 18, -0.1F);
        } else if (top) {
            // Brassière : bonnets, bande élastique, bretelles.
            int bottom = style == 13 ? 14 : 12; // la brassière de sport descend plus bas
            clothBand(BODY, 6, bottom, c);
            for (Face f : AROUND) {
                int[] r = rect(BODY, f);
                for (int x = 0; x < r[2]; x++) set(BODY, f, x, bottom - 1, band);
            }
            for (int y = 6; y < 8; y++) {
                for (int x = 7 - (7 - y); x <= 8 + (7 - y); x++) set(BODY, Face.FRONT, x, y, skinAt(Face.FRONT, x, y));
            }
            for (int x : new int[] {4, 11}) {
                clothTone(BODY, Face.FRONT, x, 10, -0.15F);
                clothTone(BODY, Face.FRONT, x - 1, 10, -0.1F);
                clothTone(BODY, Face.FRONT, x, 7, 0.1F);
            }
            for (int x = 0; x < 16; x++) tone(BODY, Face.FRONT, x, bottom, -0.08F);
            for (Face f : new Face[] {Face.FRONT, Face.BACK}) {
                for (int y = 0; y < 6; y++) {
                    set(BODY, f, 3, y, band);
                    set(BODY, f, 12, y, band);
                }
            }
        }
    }

    // --- Cheveux et barbe ------------------------------------------------------------------

    /** Couleur continue de la palette de cheveux, t de 0 (sombre) à 1 (clair). */
    private int hairTone(float t) {
        t = Math.clamp(t, 0F, 1F) * 4F;
        int i = Math.min(3, (int) t);
        return mix(h[i], h[i + 1], t - i);
    }

    /** Teinte d'une mèche : grain fin, mèches verticales, reflet en haut, pointes sombres. */
    private int hairColor(int x, int y, int len, int seed) {
        float t = 0.5F;
        t += 0.16F * smoothNoise(x * 2.2F, y * 0.6F, 2.2F, seed);   // mèches verticales
        t += 0.12F * noise(x, y, seed + 3);                          // grain
        if (y < 3) t += 0.1F * (3 - y) / 3F;                         // reflet
        if (len > 2 && y >= len - 2) t -= 0.14F * (y - (len - 3));   // pointes
        return hairTone(t);
    }

    /** Teinte d'une boucle (bouclés, afro) : petites boucles rondes. */
    private int curlColor(int x, int y, int seed) {
        float cx = (x + (((y / 3) % 2) * 1.5F)) % 3F - 1.5F;
        float cy = y % 3F - 1.2F;
        float d = (float) Math.sqrt(cx * cx + cy * cy);
        float t = 0.72F - d * 0.32F + 0.1F * noise(x, y, seed);
        return hairTone(t);
    }

    private void hairSet(Box b, Face f, int x, int y, int color) {
        int i = index(b, f, x, y);
        if (i < 0) return;
        px[i] = color;
        if (b == HEAD) hairMask[i] = true;
    }

    /** Longueur (pixels HD) d'une mèche à partir d'un profil 8 colonnes, avec un bord légèrement irrégulier. */
    private static int lengthAt(int[] profile, int x, int seed) {
        int base = profile[Math.min(7, x / 2)] * K;
        if (base <= 0) return 0;
        if (base >= 16) return 16;
        float n = noise(x, 0, seed);
        return Math.clamp(base + (n > 0.45F ? 1 : n < -0.45F ? -1 : 0), 1, 16);
    }

    /**
     * Cheveux autour de la tête : {@code front}, {@code side} (de l'avant vers l'arrière) et {@code back}
     * donnent le nombre de rangées couvertes par colonne (profil de 8, en pixels classiques).
     * {@code fade} : rangées de dégradé sous la mèche sur les côtés et l'arrière (cheveux courts).
     */
    private void hairSides(int[] front, int[] side, int[] back, boolean curly, int fade) {
        for (Face f : AROUND) {
            int seed = 100 + f.ordinal() * 17;
            int[] profile = f == Face.FRONT ? front : f == Face.BACK ? back : side;
            for (int x = 0; x < 16; x++) {
                int len = lengthAt(profile, f == Face.RIGHT ? 15 - x : x, seed);
                for (int y = 0; y < len; y++) {
                    hairSet(HEAD, f, x, y, curly ? curlColor(x, y, seed) : hairColor(x, y, len, seed));
                }
                int fadeRows = f == Face.FRONT ? Math.min(1, fade) : fade;
                if (len > 0 && len < 16) {
                    for (int i = 0; i < fadeRows; i++) {
                        float a = 0.45F * (1F - i / (float) fadeRows) * (0.7F + 0.3F * noise(x, len + i, seed));
                        blend(HEAD, f, x, len + i, hairTone(0.25F), a);
                    }
                }
            }
        }
    }

    /** Dessus du crâne ; {@code part} = colonne (sur 8) de la raie, -1 = aucune ; {@code fromRow} : depuis l'arrière. */
    private void hairTop(int part, int fromRow, boolean curly) {
        for (int x = 0; x < 16; x++) {
            for (int y = fromRow * K; y < 16; y++) {
                int color;
                if (curly) {
                    color = curlColor(x, y, 7);
                } else if (part >= 0 && x == part * K && y >= 4) {
                    color = mix(h[0], sBase, 0.4F);
                } else {
                    float t = 0.5F + 0.16F * smoothNoise(x * 2.2F, y * 0.7F, 2.2F, 9) + 0.1F * noise(x, y, 10)
                            + (y >= 10 ? 0.1F : 0) - (y < 3 ? 0.08F : 0);
                    color = hairTone(t);
                }
                hairSet(HEAD, Face.TOP, x, y, color);
            }
        }
    }

    /**
     * Cheveux longs des filles, seulement sur la tête : longueurs sur les côtés et l'arrière, volume sur le calque
     * extérieur et deux mèches qui encadrent le visage.
     */
    private void longHair(int style) {
        boolean curly = style == 35 || style == 44;
        int[] front = switch (style) {
            case 36 -> all(3);                                   // longs frangés
            case 45 -> new int[] {8, 4, 3, 2, 2, 3, 4, 8};       // frange rideau
            case 43 -> new int[] {8, 4, 3, 2, 1, 1, 1, 8};       // raie de côté
            default -> new int[] {8, 3, 1, 1, 1, 1, 3, 8};
        };
        hairSides(front, all(8), all(8), curly, 0);
        hairTop(style == 43 ? 2 : style == 36 ? -1 : 4, 0, curly);
        for (Face f : new Face[] {Face.RIGHT, Face.LEFT, Face.BACK}) {
            for (int x = 0; x < 16; x++) for (int y = 4; y < 16; y++) {
                if (curly && (x + y) % 3 == 2) continue;
                hat(f, x, y, curly ? curlColor(x, y, 46 + f.ordinal()) : hairColor(x, y, 16, 46 + f.ordinal()));
            }
        }
        for (int y = 3; y < 16; y++) {
            for (int x : new int[] {0, 15}) hat(Face.FRONT, x, y, curly ? curlColor(x, y, 50) : hairColor(x, y, 16, 50));
        }
        if (style == 40) { // demi-queue : petit nœud à l'arrière du crâne
            for (int x = 6; x <= 9; x++) for (int y = 1; y < 5; y++) hat(Face.BACK, x, y, curlColor(x, y, 51));
            for (int x = 6; x <= 9; x++) for (int y = 0; y < 3; y++) hat(Face.TOP, x, y, curlColor(x, y, 52));
        }
        if (style == 42) { // mèches claires
            for (Face f : AROUND) for (int x = 1; x < 16; x += 4) for (int y = 0; y < 16; y++) {
                int i = index(HEAD, f, x, y);
                if (i >= 0 && hairMask[i]) px[i] = mix(h[4], 0xFFF0E0B0, 0.4F);
                if (y >= 4 && get(HAT, f, x, y) != 0) hat(f, x, y, mix(h[4], 0xFFF0E0B0, 0.4F));
            }
        }
    }

    /** Cheveux ras : peau piquetée de cheveux. */
    private void buzz(int[] front, int[] side, int[] back, boolean top) {
        for (Face f : AROUND) {
            int[] profile = f == Face.FRONT ? front : f == Face.BACK ? back : side;
            for (int x = 0; x < 16; x++) {
                int len = lengthAt(profile, f == Face.RIGHT ? 15 - x : x, 7 + f.ordinal());
                for (int y = 0; y < len; y++) {
                    float a = 0.5F + 0.18F * noise(x, y, 40 + f.ordinal()) - (y == len - 1 ? 0.2F : 0);
                    blend(HEAD, f, x, y, h[1], a);
                    hairMask[index(HEAD, f, x, y)] = true;
                }
            }
        }
        if (top) {
            for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) {
                blend(HEAD, Face.TOP, x, y, h[1], 0.55F + 0.18F * noise(x, y, 47));
            }
        }
    }

    /** Pixel de cheveux sur le calque extérieur (volume). */
    private void hat(Face f, int x, int y, int color) {
        set(HAT, f, x, y, color);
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
            case 2 -> { // court (comme le personnage de référence)
                hairSides(all(1), new int[] {2, 2, 2, 2, 2, 3, 3, 4}, all(4), false, 4);
                hairTop(-1, 0, false);
            }
            case 3 -> { // raie de côté
                hairSides(new int[] {3, 3, 2, 2, 1, 1, 1, 2}, shortSide, shortBack, false, 3);
                hairTop(5, 0, false);
                for (int x = 0; x < 8; x++) hat(Face.FRONT, x, 0, hairColor(x, 0, 2, 3));
                for (int x = 0; x < 6; x++) hat(Face.FRONT, x, 1, hairColor(x, 1, 2, 3));
            }
            case 4 -> { // mèche sur l'œil
                hairSides(new int[] {5, 5, 4, 3, 2, 1, 1, 2}, new int[] {4, 3, 2, 2, 3, 3, 4, 4}, all(5), false, 3);
                hairTop(6, 0, false);
                for (int x = 0; x < 4; x++) hat(Face.FRONT, x, 0, hairColor(x, 0, 1, 4));
            }
            case 5 -> { // frange droite
                hairSides(all(3), new int[] {5, 4, 3, 3, 4, 5, 6, 6}, all(6), false, 2);
                hairTop(-1, 0, false);
            }
            case 6 -> { // frange effilée
                hairSides(new int[] {2, 3, 2, 3, 3, 2, 3, 2}, new int[] {5, 4, 3, 3, 4, 5, 5, 6}, all(6), false, 2);
                hairTop(-1, 0, false);
                for (int x = 0; x < 16; x += 3) hat(Face.FRONT, x, 0, h[3]);
            }
            case 7 -> { // mi-long
                hairSides(new int[] {6, 2, 1, 1, 1, 1, 2, 6}, new int[] {7, 6, 6, 6, 6, 7, 7, 7}, all(7), false, 1);
                hairTop(4, 0, false);
            }
            case 8 -> { // long
                hairSides(new int[] {8, 3, 1, 1, 1, 1, 3, 8}, all(8), all(8), false, 0);
                hairTop(4, 0, false);
                for (int x = 0; x < 16; x++) {
                    int len = 12 + (x > 3 && x < 12 ? 4 : 2) + (noise(x, 1, 5) > 0.3F ? 1 : 0);
                    for (int y = 0; y < len; y++) set(JACKET, Face.BACK, x, y, hairColor(x, y + 4, len + 4, 61));
                }
                for (int y = 0; y < 6; y++) {
                    for (int x : new int[] {0, 1, 14, 15}) set(JACKET, Face.FRONT, x, y, hairColor(x, y + 8, 14, 62));
                }
            }
            case 9 -> { // carré
                hairSides(new int[] {6, 2, 2, 2, 2, 2, 2, 6}, all(7), all(7), false, 0);
                hairTop(-1, 0, false);
                for (Face f : new Face[] {Face.RIGHT, Face.LEFT, Face.BACK}) {
                    for (int x = 0; x < 16; x++) for (int y = 10; y < 14; y++) hat(f, x, y, hairColor(x, y, 14, 8));
                }
                for (int y = 8; y < 13; y++) {
                    hat(Face.FRONT, 0, y, hairColor(0, y, 13, 8));
                    hat(Face.FRONT, 15, y, hairColor(15, y, 13, 8));
                }
            }
            case 10 -> { // bouclés
                hairSides(new int[] {3, 2, 2, 1, 2, 1, 2, 3}, new int[] {5, 4, 4, 4, 4, 5, 5, 5}, all(6), true, 1);
                hairTop(-1, 0, true);
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) if ((x + y / 3) % 3 != 2) hat(Face.TOP, x, y, curlColor(x, y, 3));
                    if (x % 3 != 2) hat(Face.FRONT, x, 0, curlColor(x, 0, 4));
                    for (int y = 0; y < 8; y++) {
                        if ((x + y) % 3 == 0) {
                            hat(Face.RIGHT, x, y, curlColor(x, y, 5));
                            hat(Face.LEFT, x, y, curlColor(x, y, 6));
                            hat(Face.BACK, x, y, curlColor(x, y, 7));
                        }
                    }
                }
            }
            case 11 -> { // afro
                hairSides(slick, new int[] {5, 4, 4, 4, 4, 5, 6, 6}, all(7), true, 1);
                hairTop(-1, 0, true);
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) hat(Face.TOP, x, y, curlColor(x + 1, y, 12));
                    for (int y = 0; y < 3; y++) if (y < 2 || x % 4 != 1) hat(Face.FRONT, x, y, curlColor(x, y, 13));
                    for (int y = 0; y < 14; y++) {
                        if (!(x >= 8 && y > 9)) hat(Face.RIGHT, x, y, curlColor(x, y, 14));
                        if (!(x < 8 && y > 9)) hat(Face.LEFT, x, y, curlColor(x, y, 15));
                    }
                    for (int y = 0; y < 16; y++) hat(Face.BACK, x, y, curlColor(x, y, 16));
                }
                for (int y = 3; y < 10; y++) {
                    hat(Face.FRONT, 0, y, curlColor(0, y, 13));
                    hat(Face.FRONT, 15, y, curlColor(15, y, 13));
                }
            }
            case 12 -> { // hérissé
                hairSides(all(2), shortSide, shortBack, false, 3);
                hairTop(-1, 0, false);
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) {
                        if ((x + y * 2) % 4 == 0) hat(Face.TOP, x, y, hairTone(0.65F + 0.15F * noise(x, y, 2)));
                    }
                    if (x % 3 == 1) {
                        hat(Face.FRONT, x, 0, h[3]);
                        hat(Face.RIGHT, x, 0, h[2]);
                        hat(Face.LEFT, x, 0, h[2]);
                        hat(Face.BACK, x, 0, h[2]);
                    }
                }
            }
            case 13 -> { // crête
                buzz(all(0), new int[] {2, 2, 2, 2, 2, 3, 4, 4}, all(5), true);
                for (int y = 0; y < 16; y++) {
                    for (int x = 6; x <= 9; x++) {
                        hairSet(HEAD, Face.TOP, x, y, hairColor(x, 15 - y, 16, 1));
                        if (x >= 7 && x <= 8 || y % 2 == 0) hat(Face.TOP, x, y, hairTone(0.6F + 0.15F * noise(x, y, 3)));
                    }
                }
                for (int x = 6; x <= 9; x++) {
                    for (int y = 0; y < 2; y++) {
                        hairSet(HEAD, Face.FRONT, x, y, hairColor(x, y, 2, 2));
                        hat(Face.FRONT, x, y, hairColor(x, y, 2, 2));
                    }
                    for (int y = 0; y < 8; y++) hairSet(HEAD, Face.BACK, x, y, hairColor(x, y, 8, 2));
                    hat(Face.BACK, x, 0, h[2]);
                }
            }
            case 14 -> { // dégradé : dessus long, côtés rasés
                buzz(all(0), new int[] {3, 3, 3, 3, 3, 4, 5, 5}, all(6), false);
                hairSides(new int[] {2, 2, 2, 1, 1, 1, 1, 2}, all(1), all(1), false, 0);
                hairTop(-1, 0, false);
                for (int x = 1; x < 15; x++) {
                    for (int y = 6; y < 16; y++) if ((x + y) % 3 == 0) hat(Face.TOP, x, y, hairTone(0.6F + 0.12F * noise(x, y, 4)));
                    hat(Face.FRONT, x, 0, hairColor(x, 0, 2, 5));
                }
            }
            case 15 -> { // queue haute
                hairSides(slick, tiedSide, all(6), false, 2);
                hairTop(-1, 0, false);
                for (int x = 6; x <= 9; x++) {
                    hairSet(HEAD, Face.BACK, x, 4, h[0]);
                    hairSet(HEAD, Face.BACK, x, 5, h[0]);
                    for (int y = 4; y < 16; y++) hat(Face.BACK, x, y, y < 6 ? h[0] : hairColor(x, y - 6, 10, 6));
                }
            }
            case 16 -> { // chignon
                hairSides(slick, tiedSide, all(6), false, 2);
                hairTop(-1, 0, false);
                for (int x = 4; x <= 11; x++) {
                    for (int y = 0; y < 6; y++) hat(Face.TOP, x, y, curlColor(x, y, 21));
                    for (int y = 0; y < 6; y++) hat(Face.BACK, x, y, curlColor(x, y + 1, 22));
                }
            }
            case 17 -> { // tresses sur les épaules
                hairSides(new int[] {7, 2, 1, 1, 1, 1, 2, 7}, all(8), all(8), false, 0);
                hairTop(4, 0, false);
                for (int x : new int[] {2, 3, 12, 13}) {
                    for (int y = 0; y < 14; y++) {
                        boolean left = x == 2 || x == 12;
                        int braid = y >= 12 ? h[0] : ((y / 2) % 2 == 0) == left ? h[3] : h[1];
                        set(JACKET, Face.FRONT, x, y, braid);
                    }
                }
                for (int x = 0; x < 16; x++) for (int y = 0; y < 6; y++) set(JACKET, Face.BACK, x, y, hairColor(x, y + 10, 16, 2));
            }
            case 18 -> { // dégarni : seulement l'arrière et les côtés
                hairSides(all(0), new int[] {0, 1, 2, 3, 3, 4, 4, 4}, all(5), false, 3);
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 8; y++) {
                        if (y >= 6 && noise(x, y, 9) > 0) continue;
                        hairSet(HEAD, Face.TOP, x, y, hairColor(x, 7 - y, 8, 3));
                    }
                }
            }
            case 19 -> { // brosse : dessus plat
                hairSides(all(1), new int[] {2, 2, 2, 2, 2, 2, 3, 3}, all(3), false, 3);
                hairTop(-1, 0, false);
                for (int x = 1; x < 15; x++) for (int y = 1; y < 15; y++) hat(Face.TOP, x, y, hairTone(0.6F + 0.12F * noise(x, y, 23)));
                for (int x = 1; x < 15; x++) hat(Face.FRONT, x, 0, hairColor(x, 0, 2, 24));
            }
            case 20 -> { // banane
                hairSides(new int[] {2, 2, 1, 1, 1, 1, 2, 2}, shortSide, shortBack, false, 3);
                hairTop(-1, 0, false);
                for (int x = 2; x < 14; x++) {
                    for (int y = 0; y < 3; y++) if (y < 2 || x % 3 != 0) hat(Face.FRONT, x, y, hairColor(x, y, 4, 25));
                    for (int y = 9; y < 16; y++) hat(Face.TOP, x, y, hairTone(0.62F + 0.14F * smoothNoise(x * 2F, y, 2F, 26)));
                }
            }
            case 21 -> { // plaqués en arrière
                hairSides(slick, new int[] {3, 2, 2, 2, 2, 3, 4, 4}, all(5), false, 2);
                hairTop(-1, 0, false);
                for (int x = 0; x < 16; x += 3) for (int y = 0; y < 16; y++) hairSet(HEAD, Face.TOP, x, y, hairTone(0.72F));
                for (int x = 2; x < 14; x++) for (int y = 0; y < 3; y++) hat(Face.BACK, x, y, hairColor(x, y, 3, 27));
            }
            case 22 -> { // raie au milieu
                hairSides(new int[] {3, 2, 1, 1, 1, 1, 2, 3}, new int[] {4, 4, 3, 3, 3, 4, 5, 5}, all(5), false, 2);
                hairTop(4, 0, false);
            }
            case 23 -> { // mulet : court devant, long derrière la tête
                hairSides(all(2), shortSide, all(8), false, 0);
                hairTop(-1, 0, false);
                for (int x = 0; x < 16; x++) for (int y = 6; y < 16; y++) hat(Face.BACK, x, y, hairColor(x, y - 6, 10, 28));
            }
            case 24 -> { // mi-long ondulé
                hairSides(new int[] {6, 2, 1, 1, 1, 1, 2, 6}, all(7), all(7), true, 1);
                hairTop(4, 0, true);
            }
            case 25 -> { // coupe au bol
                hairSides(all(3), all(4), all(4), false, 0);
                hairTop(-1, 0, false);
                for (Face f : AROUND) for (int x = 0; x < 16; x++) for (int y = 0; y < 6; y++) hat(f, x, y, hairColor(x, y, 6, 29));
            }
            case 26 -> { // couettes de chaque côté
                hairSides(new int[] {3, 2, 1, 1, 1, 1, 2, 3}, all(5), all(6), false, 1);
                hairTop(4, 0, false);
                for (int y = 8; y < 16; y++) {
                    for (int x = 9; x < 13; x++) hat(Face.RIGHT, x, y, hairColor(x, y - 8, 8, 30));
                    for (int x = 3; x < 7; x++) hat(Face.LEFT, x, y, hairColor(x, y - 8, 8, 31));
                }
            }
            case 27 -> { // nattes fines (tresses collées)
                hairSides(new int[] {7, 2, 1, 1, 1, 1, 2, 7}, all(8), all(8), false, 0);
                hairTop(-1, 0, false);
                for (Face f : new Face[] {Face.TOP, Face.RIGHT, Face.LEFT, Face.BACK}) {
                    for (int x = 1; x < 16; x += 2) for (int y = 0; y < 16; y++) {
                        int i = index(HEAD, f, x, y);
                        if (i >= 0 && hairMask[i]) px[i] = h[0];
                    }
                }
            }
            case 28 -> { // dreadlocks
                hairSides(new int[] {3, 2, 2, 2, 2, 2, 2, 3}, all(8), all(8), false, 0);
                hairTop(-1, 0, false);
                for (int x = 0; x < 16; x++) {
                    boolean lock = x % 3 != 2;
                    for (int y = 0; y < 16; y++) {
                        if (!lock) continue;
                        int c = hairTone(0.45F + 0.15F * noise(x / 3, y / 2, 32));
                        hat(Face.TOP, x, y, c);
                        hat(Face.BACK, x, y, c);
                        if (y < 14) {
                            hat(Face.RIGHT, x, y, c);
                            hat(Face.LEFT, x, y, c);
                        }
                    }
                }
            }
            case 29 -> { // asymétrique : un côté rasé, l'autre long
                buzz(all(0), new int[] {3, 3, 3, 3, 3, 3, 4, 4}, all(4), false);
                hairSides(new int[] {2, 2, 2, 3, 3, 4, 5, 6}, all(1), all(4), false, 1);
                hairTop(-1, 0, false);
                for (int x = 0; x < 16; x++) for (int y = 0; y < 12; y++) hat(Face.LEFT, x, y, hairColor(x, y, 12, 34));
                for (int y = 0; y < 12; y++) hat(Face.FRONT, 15, y, hairColor(15, y, 12, 34));
            }
            case 30 -> { // pixie
                hairSides(new int[] {3, 3, 2, 2, 2, 3, 3, 3}, new int[] {3, 3, 3, 2, 2, 3, 3, 3}, all(4), false, 2);
                hairTop(-1, 0, false);
                for (int x = 0; x < 16; x += 2) hat(Face.FRONT, x, 0, hairColor(x, 0, 2, 35));
            }
            case 31 -> { // dégradé bouclé : côtés rasés, boucles dessus
                buzz(all(0), new int[] {2, 2, 2, 2, 2, 2, 3, 3}, all(3), false);
                hairSides(all(2), all(1), all(1), true, 0);
                hairTop(-1, 0, true);
                for (int x = 1; x < 15; x++) for (int y = 0; y < 16; y++) if ((x + y) % 3 != 2) hat(Face.TOP, x, y, curlColor(x, y, 36));
                for (int x = 1; x < 15; x++) if (x % 3 != 2) hat(Face.FRONT, x, 0, curlColor(x, 0, 37));
            }
            case 32 -> { // chignon bas sur la nuque
                hairSides(slick, tiedSide, all(7), false, 2);
                hairTop(-1, 0, false);
                for (int x = 4; x <= 11; x++) for (int y = 9; y < 16; y++) hat(Face.BACK, x, y, curlColor(x, y, 38));
            }
            case 33 -> { // carré bouclé
                hairSides(new int[] {6, 2, 2, 2, 2, 2, 2, 6}, all(7), all(7), true, 0);
                hairTop(-1, 0, true);
                for (Face f : new Face[] {Face.RIGHT, Face.LEFT, Face.BACK}) {
                    for (int x = 0; x < 16; x++) for (int y = 9; y < 14; y++) if ((x + y) % 3 != 2) hat(f, x, y, curlColor(x, y, 39));
                }
                for (int x = 0; x < 16; x++) if (x % 3 != 2) hat(Face.FRONT, x, 0, curlColor(x, 0, 40));
            }
            case 34, 35, 36, 40, 42, 43, 44, 45 -> longHair(value[HAIR_STYLE]);
            case 37, 38 -> { // carré plongeant / carré frangé : plus long devant que derrière
                boolean fringe = value[HAIR_STYLE] == 38;
                hairSides(fringe ? all(3) : new int[] {6, 2, 1, 1, 1, 1, 2, 6}, new int[] {7, 7, 7, 6, 6, 5, 5, 4}, all(4),
                        false, 0);
                hairTop(fringe ? -1 : 4, 0, false);
                for (int x = 0; x < 16; x++) for (int y = 10; y < 15; y++) {
                    hat(Face.RIGHT, x, y, hairColor(x, y, 15, 41));
                    hat(Face.LEFT, x, y, hairColor(x, y, 15, 42));
                }
                for (int y = 6; y < 15; y++) {
                    hat(Face.FRONT, 0, y, hairColor(0, y, 15, 41));
                    hat(Face.FRONT, 15, y, hairColor(15, y, 15, 42));
                }
            }
            case 39 -> { // queue basse : attachée sur la nuque, tombe derrière la tête
                hairSides(slick, tiedSide, all(8), false, 0);
                hairTop(4, 0, false);
                for (int x = 6; x <= 9; x++) {
                    hairSet(HEAD, Face.BACK, x, 10, h[0]);
                    for (int y = 10; y < 16; y++) hat(Face.BACK, x, y, y == 10 ? h[0] : hairColor(x, y - 11, 5, 43));
                }
            }
            case 41 -> { // deux chignons sur le dessus
                hairSides(new int[] {3, 2, 1, 1, 1, 1, 2, 3}, tiedSide, all(6), false, 1);
                hairTop(4, 0, false);
                for (int[] c : new int[][] {{1, 2}, {10, 2}}) {
                    for (int x = c[0]; x < c[0] + 5; x++) for (int y = c[1]; y < c[1] + 5; y++) hat(Face.TOP, x, y, curlColor(x, y, 44));
                }
            }
            case 46 -> { // tresse posée sur l'épaule droite (sur le côté de la tête)
                hairSides(new int[] {4, 3, 2, 1, 1, 1, 2, 3}, all(6), all(7), false, 0);
                hairTop(2, 0, false);
                for (int y = 4; y < 16; y++) for (int x = 0; x < 3; x++) {
                    hat(Face.FRONT, x, y, ((y / 2) % 2 == 0) == (x == 1) ? h[3] : h[1]);
                }
                for (int y = 4; y < 16; y++) for (int x = 12; x < 16; x++) hat(Face.RIGHT, x, y, ((y / 2) % 2 == 0) ? h[3] : h[1]);
            }
            case 47 -> { // garçonne : courte, mèche longue sur le côté
                hairSides(new int[] {5, 4, 3, 2, 1, 1, 1, 2}, new int[] {3, 3, 3, 2, 2, 3, 3, 3}, all(4), false, 2);
                hairTop(6, 0, false);
                for (int x = 0; x < 9; x++) hat(Face.FRONT, x, 0, hairColor(x, 0, 2, 45));
                for (int x = 0; x < 5; x++) hat(Face.FRONT, x, 1, hairColor(x, 1, 2, 45));
            }
            default -> { } // chauve
        }
    }

    /** Ombre portée des cheveux : la peau juste sous chaque mèche est assombrie. */
    private void castHairShadow() {
        for (Face f : AROUND) {
            for (int x = 0; x < 16; x++) {
                int y = 0;
                while (y < 16 && hairMask[index(HEAD, f, x, y)]) y++;
                if (y > 0 && y < 16) {
                    tone(HEAD, f, x, y, -0.22F);
                    if (y + 1 < 16) tone(HEAD, f, x, y + 1, -0.08F);
                }
            }
        }
    }

    /** Poils de barbe sur un pixel, avec une force a. */
    private void beardAt(Box b, Face f, int x, int y, float a) {
        if (a <= 0) return;
        float t = 0.42F + 0.14F * smoothNoise(x * 2F, y, 2F, 77) + 0.1F * noise(x, y, 78);
        blend(b, f, x, y, hairTone(t), Math.min(1F, a * (0.88F + 0.12F * noise(x, y, 79))));
    }

    private static boolean mouthArea(int x, int y) {
        return x >= 5 && x <= 10 && y >= 12 && y <= 13;
    }

    private void paintBeard() {
        int beard = value[BEARD];
        if (beard == 0) return;
        if (beard == 1) { // barbe de 3 jours
            for (int x = 0; x < 16; x++) {
                for (int y = 10; y < 16; y++) {
                    if (mouthArea(x, y) || (y == 10 && x > 3 && x < 12)) continue;
                    blend(H, FR, x, y, h[1], 0.18F + 0.12F * noise(x, y, 88));
                }
            }
            for (int i = 0; i < 8; i++) {
                for (int y = 9; y < 16; y++) {
                    blend(H, Face.RIGHT, 15 - i, y, h[1], 0.16F + 0.1F * noise(i, y, 89));
                    blend(H, Face.LEFT, i, y, h[1], 0.16F + 0.1F * noise(i, y, 90));
                }
            }
            for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) blend(H, Face.BOTTOM, x, y, h[1], 0.25F);
            return;
        }
        boolean mustache = beard == 2 || beard == 4 || beard >= 6 && beard <= 8;
        if (mustache) {
            for (int x = 4; x <= 11; x++) beardAt(H, FR, x, 11, x == 4 || x == 11 ? 0.7F : 0.95F);
            beardAt(H, FR, 4, 12, 0.6F);
            beardAt(H, FR, 11, 12, 0.6F);
            for (int x = 6; x <= 9; x++) beardAt(H, FR, x, 10, 0.25F);
        }
        if (beard == 3) { // moustache fine
            for (int x = 5; x <= 10; x++) beardAt(H, FR, x, 11, x == 5 || x == 10 ? 0.4F : 0.65F);
        }
        if (beard == 4) { // bouc
            for (int x = 6; x <= 9; x++) for (int y = 13; y < 16; y++) beardAt(H, FR, x, y, y == 13 ? 0.6F : 0.95F);
            beardAt(H, FR, 5, 14, 0.6F);
            beardAt(H, FR, 10, 14, 0.6F);
        }
        if (beard == 5 || beard >= 6 && beard <= 8) { // collier et barbes pleines : le long de la mâchoire
            for (int y = 8; y < 16; y++) {
                float a = y < 10 ? 0.5F : 0.95F;
                beardAt(H, FR, 0, y, a);
                beardAt(H, FR, 15, y, a);
                beardAt(H, FR, 1, y, y < 11 ? 0.3F : 0.8F);
                beardAt(H, FR, 14, y, y < 11 ? 0.3F : 0.8F);
            }
            for (int x = 2; x < 14; x++) {
                beardAt(H, FR, x, 15, 0.95F);
                beardAt(H, FR, x, 14, beard == 5 ? 0.35F : 0.9F);
            }
            for (int i = 0; i < 8; i++) {
                for (int y = 6 + (7 - i) / 2; y < 16; y++) {
                    float a = y < 9 ? 0.55F : 0.95F;
                    beardAt(H, Face.RIGHT, 15 - i, y, a);
                    beardAt(H, Face.LEFT, i, y, a);
                }
            }
            for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) beardAt(H, Face.BOTTOM, x, y, 1F);
        }
        if (beard >= 6 && beard <= 8) { // courte, pleine, longue
            for (int x = 1; x < 15; x++) {
                for (int y = 10; y < 16; y++) {
                    if (mouthArea(x, y)) continue;
                    if (y <= 11 && x > 3 && x < 12) continue;
                    beardAt(H, FR, x, y, y == 10 ? 0.45F : 0.92F);
                }
            }
            for (int x = 6; x <= 9; x++) beardAt(H, FR, x, 13, 0.4F);
            if (beard >= 7) {
                for (int y = 8; y < 11; y++) {
                    beardAt(H, FR, 1, y, 0.7F);
                    beardAt(H, FR, 14, y, 0.7F);
                    beardAt(H, FR, 2, y, y == 8 ? 0.3F : 0.6F);
                    beardAt(H, FR, 13, y, y == 8 ? 0.3F : 0.6F);
                }
            }
        }
        if (beard == 8) { // longue : du volume sur le calque extérieur de la tête (rien sur le torse)
            for (int x = 1; x < 15; x++) for (int y = 12; y < 16; y++) {
                if (mouthArea(x, y) || y == 12 && x > 3 && x < 12) continue;
                beardAt(HAT, FR, x, y, 1F);
            }
            for (int x = 1; x < 15; x++) for (int y = 10; y < 16; y++) beardAt(HAT, Face.BOTTOM, x, y, 1F);
        }
        if (beard == 10) { // mouche : sous la lèvre
            for (int y = 14; y < 16; y++) {
                beardAt(H, FR, 7, y, 0.95F);
                beardAt(H, FR, 8, y, 0.95F);
            }
        }
        if (beard == 11) { // barbiche : menton seul
            for (int x = 6; x <= 9; x++) for (int y = 14; y < 16; y++) beardAt(H, FR, x, y, 0.95F);
            beardAt(H, FR, 5, 15, 0.6F);
            beardAt(H, FR, 10, 15, 0.6F);
            for (int x = 5; x < 11; x++) for (int y = 0; y < 4; y++) beardAt(H, Face.BOTTOM, x, 15 - y, 0.8F);
        }
        if (beard == 12) { // moustache épaisse
            for (int x = 4; x <= 11; x++) {
                beardAt(H, FR, x, 10, x == 4 || x == 11 ? 0.5F : 0.85F);
                beardAt(H, FR, x, 11, 0.98F);
            }
            beardAt(H, FR, 3, 11, 0.6F);
            beardAt(H, FR, 12, 11, 0.6F);
            beardAt(H, FR, 4, 12, 0.8F);
            beardAt(H, FR, 11, 12, 0.8F);
        }
        if (beard == 13) { // ancre : moustache, bande au menton et le long de la mâchoire
            for (int x = 5; x <= 10; x++) beardAt(H, FR, x, 11, 0.9F);
            for (int y = 14; y < 16; y++) {
                beardAt(H, FR, 7, y, 0.95F);
                beardAt(H, FR, 8, y, 0.95F);
            }
            for (int x = 4; x <= 11; x++) beardAt(H, FR, x, 15, 0.85F);
        }
        if (beard == 14) { // fer à cheval : la moustache descend jusqu'au menton
            for (int x = 4; x <= 11; x++) beardAt(H, FR, x, 11, 0.95F);
            for (int y = 12; y < 16; y++) {
                beardAt(H, FR, 4, y, 0.95F);
                beardAt(H, FR, 11, y, 0.95F);
                beardAt(H, FR, 3, y, y > 12 ? 0.6F : 0.3F);
                beardAt(H, FR, 12, y, y > 12 ? 0.6F : 0.3F);
            }
        }
        if (beard == 15 || beard == 16) { // barbe naissante / 3 jours et moustache
            float f = beard == 15 ? 0.1F : 0.18F;
            for (int x = 0; x < 16; x++) for (int y = 10; y < 16; y++) {
                if (mouthArea(x, y) || (y == 10 && x > 3 && x < 12)) continue;
                blend(H, FR, x, y, h[1], f + 0.1F * noise(x, y, 91));
            }
            if (beard == 16) for (int x = 4; x <= 11; x++) beardAt(H, FR, x, 11, x == 4 || x == 11 ? 0.7F : 0.95F);
        }
        if (beard == 17) { // collier fin
            for (int x = 2; x < 14; x++) beardAt(H, FR, x, 15, 0.9F);
            for (int y = 11; y < 16; y++) {
                beardAt(H, FR, 0, y, 0.7F);
                beardAt(H, FR, 15, y, 0.7F);
                beardAt(H, FR, 1, y, 0.5F);
                beardAt(H, FR, 14, y, 0.5F);
            }
        }
        if (beard == 18 || beard == 21 || beard == 22) { // moustaches de hollywood, morse, bouc carré
            int rows = beard == 21 ? 3 : 1;
            for (int y = 11; y < 11 + rows; y++) for (int x = 4; x <= 11; x++) beardAt(H, FR, x, y, y == 13 ? 0.6F : 0.95F);
        }
        if (beard == 18) { // hollywood : menton et mâchoire
            for (int x = 3; x <= 12; x++) for (int y = 13; y < 16; y++) {
                if (mouthArea(x, y)) continue;
                beardAt(H, FR, x, y, y == 13 ? 0.5F : 0.95F);
            }
        }
        if (beard == 22) { // bouc carré
            for (int x = 5; x <= 10; x++) for (int y = 13; y < 16; y++) {
                if (mouthArea(x, y)) continue;
                beardAt(H, FR, x, y, 0.95F);
            }
        }
        if (beard == 20) { // moustache en guidon
            for (int x = 5; x <= 10; x++) beardAt(H, FR, x, 11, 0.95F);
            beardAt(H, FR, 4, 11, 0.8F);
            beardAt(H, FR, 11, 11, 0.8F);
            beardAt(H, FR, 3, 10, 0.9F);
            beardAt(H, FR, 12, 10, 0.9F);
            beardAt(H, FR, 3, 9, 0.6F);
            beardAt(H, FR, 12, 9, 0.6F);
        }
        if (beard == 19 || beard == 23) { // barbes pleines : en pointe, hipster
            for (int x = 0; x < 16; x++) for (int y = 9; y < 16; y++) {
                if (mouthArea(x, y)) continue;
                if (y <= 10 && x > 3 && x < 12) continue;
                beardAt(H, FR, x, y, y == 9 ? 0.45F : 0.95F);
            }
            for (int x = 4; x <= 11; x++) beardAt(H, FR, x, 11, 0.95F);
            for (int i = 0; i < 8; i++) for (int y = 7; y < 16; y++) {
                beardAt(H, Face.RIGHT, 15 - i, y, y < 9 ? 0.5F : 0.95F);
                beardAt(H, Face.LEFT, i, y, y < 9 ? 0.5F : 0.95F);
            }
            for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) beardAt(H, Face.BOTTOM, x, y, 1F);
            // Volume sur le calque extérieur de la tête (rien sur le torse) : pointe au menton ou barbe épaisse.
            int from = beard == 19 ? 5 : 2;
            int to = beard == 19 ? 10 : 13;
            for (int x = from; x <= to; x++) for (int y = 14; y < 16; y++) beardAt(HAT, FR, x, y, 1F);
            for (int x = from; x <= to; x++) for (int y = 12; y < 16; y++) beardAt(HAT, Face.BOTTOM, x, y, 1F);
        }
        if (beard == 24) { // rouflaquettes jusqu'à la mâchoire
            for (int y = 5; y < 16; y++) {
                beardAt(H, FR, 0, y, 0.95F);
                beardAt(H, FR, 15, y, 0.95F);
                beardAt(H, FR, 1, y, y > 9 ? 0.9F : 0.5F);
                beardAt(H, FR, 14, y, y > 9 ? 0.9F : 0.5F);
            }
            for (int i = 0; i < 5; i++) for (int y = 4; y < 16; y++) {
                beardAt(H, Face.RIGHT, 15 - i, y, 0.9F);
                beardAt(H, Face.LEFT, i, y, 0.9F);
            }
        }
        if (beard == 9) { // favoris
            for (int y = 6; y < 14; y++) {
                beardAt(H, FR, 0, y, 0.95F);
                beardAt(H, FR, 15, y, 0.95F);
                beardAt(H, FR, 1, y, y > 8 ? 0.85F : 0.5F);
                beardAt(H, FR, 14, y, y > 8 ? 0.85F : 0.5F);
            }
            for (int y = 11; y < 14; y++) {
                beardAt(H, FR, 2, y, 0.7F);
                beardAt(H, FR, 13, y, 0.7F);
            }
            for (int i = 0; i < 4; i++) {
                for (int y = 4; y < 14; y++) {
                    beardAt(H, Face.RIGHT, 15 - i, y, 0.9F);
                    beardAt(H, Face.LEFT, i, y, 0.9F);
                }
            }
        }
    }
}
