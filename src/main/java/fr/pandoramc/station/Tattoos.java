package fr.pandoramc.station;

/**
 * Tatouages du créateur de personnage, dessinés en pixel art (pixels du skin 128 × 128).
 *
 * <p>Chaque motif a un endroit proposé (bras, torse, dos, cou…) mais le joueur peut le poser sur n'importe
 * quelle partie du corps ({@link #PLACES}) et le faire glisser où il veut.
 *
 * <p>Lettres des dessins : {@code k} encre noire, {@code d} ombre grise, {@code r} rouge, {@code o} orange,
 * {@code y} jaune, {@code g} vert, {@code b} bleu, {@code p} violet, {@code n} brun, {@code w} blanc ;
 * {@code .} ne touche pas la peau.
 */
public final class Tattoos {
    private Tattoos() {
    }

    /** Où le dessin est posé. */
    public static final int ARM = 0, BAND = 1, CHEST = 2, BACK = 3, NECK = 4, NAPE = 5, HAND = 6, EAR = 7;

    /** Un motif : nom, emplacement, coin haut gauche (x = -1 : centré) et dessin ligne par ligne. */
    public record Design(String name, int zone, int x, int y, String... art) {
        public int width() {
            int w = 0;
            for (String row : art) w = Math.max(w, row.length());
            return w;
        }
    }

    // --- Bras droit (avant du bras, 8 pixels de large) --------------------------------------------

    public static final Design[] ARMS = {
            new Design("Ancre", ARM, -1, 3,
                    "...kk...",
                    "..k..k..",
                    "...kk...",
                    ".kkkkkk.",
                    "...kk...",
                    "...kk...",
                    "...kk...",
                    "...kk...",
                    "...kk...",
                    "k..kk..k",
                    "kk.kk.kk",
                    ".kkkkkk.",
                    "..kkkk.."),
            new Design("Rose", ARM, -1, 2,
                    "..kkkk..",
                    ".krrrrk.",
                    "krrkrrrk",
                    "krkrrkrk",
                    "krrkkrrk",
                    ".krrrrk.",
                    "..kkkk..",
                    "...gg...",
                    ".gggg...",
                    "gg.gg...",
                    "...gg.g.",
                    "...ggggg",
                    "...gg...",
                    "...gg...",
                    "...gg..."),
            new Design("Poignard", ARM, -1, 1,
                    "....k...",
                    "...kwk..",
                    "...kwk..",
                    "...kwk..",
                    "...kwk..",
                    "...kwk..",
                    "...kwk..",
                    "...kwk..",
                    "...kwk..",
                    "...kwk..",
                    ".kkkkkkk",
                    "...knk..",
                    "...knk..",
                    "...knk..",
                    "...knk..",
                    "..kyyyk.",
                    "...kkk.."),
            new Design("Serpent", ARM, -1, 2,
                    "..kkk...",
                    ".kgggk..",
                    ".kgkgk..",
                    "..kggrr.",
                    "...kgk..",
                    "..kgk...",
                    ".kgk....",
                    ".kgk....",
                    "..kgk...",
                    "...kgk..",
                    "....kgk.",
                    "....kgk.",
                    "...kgk..",
                    "..kgk...",
                    ".kgk....",
                    ".kgk....",
                    "..kk...."),
            new Design("Plume", ARM, -1, 2,
                    "......k.",
                    ".....kk.",
                    "....kdk.",
                    "...kddk.",
                    "..kddkk.",
                    "..kdkdk.",
                    ".kddkk..",
                    ".kdkdk..",
                    ".kdkk...",
                    "kddk....",
                    "kdkk....",
                    "kdk.....",
                    ".k......",
                    "k......."),
            new Design("Croix et chapelet", ARM, -1, 1,
                    "..k..k..",
                    ".k....k.",
                    ".k....k.",
                    "..k..k..",
                    "...kk...",
                    "..kwwk..",
                    "..kwwk..",
                    "kkkwwkkk",
                    "kwwwwwwk",
                    "kkkwwkkk",
                    "..kwwk..",
                    "..kwwk..",
                    "..kwwk..",
                    "..kwwk..",
                    "...kk..."),
            new Design("Fil barbelé", BAND, 0, 5,
                    "..k.",
                    "kk.k",
                    ".kk.",
                    "k.kk",
                    ".k.."),
            new Design("Bracelet tribal", BAND, 0, 4,
                    "k...k...",
                    "kk..kk..",
                    "kkkkkkkk",
                    "kkkkkkkk",
                    "..kk..kk",
                    "...k...k"),
            new Design("Éclair", ARM, -1, 3,
                    "....kkk.",
                    "...kyyk.",
                    "..kyyk..",
                    ".kyyk...",
                    ".kyyykk.",
                    "..kkyyk.",
                    "...kyyk.",
                    "...kyk..",
                    "..kyk...",
                    "..kk...."),
            new Design("Flèche", ARM, -1, 2,
                    "...kk...",
                    "..kkkk..",
                    ".kkkkkk.",
                    "...kk...",
                    "...kk...",
                    "...kk...",
                    "...kk...",
                    "...kk...",
                    "...kk...",
                    "..kkkk..",
                    ".kk..kk.",
                    "..kkkk..",
                    ".kk..kk."),
    };

    // --- Torse (16 × 24, au-dessus de la ceinture) -------------------------------------------------

    public static final Design[] CHESTS = {
            new Design("Cœur et flèche", CHEST, -1, 4,
                    "k...............",
                    ".kk.kkkk..kkkk..",
                    "..kkrrrrkkrrrrk.",
                    "..krwkrrrrrrrrk.",
                    "..krrrkrrrrrrrk.",
                    "..krrrrkrrrrrrk.",
                    "...krrrrkrrrrk..",
                    "....krrrrkrrk...",
                    ".....krrrrkk....",
                    "......krrk.kk...",
                    ".......kk...kk..",
                    ".............kkk",
                    "..............kk"),
            new Design("Hirondelles", CHEST, -1, 3,
                    "kk............kk",
                    "kbkk........kkbk",
                    ".kbbk......kbbk.",
                    "..kbbkk..kkbbk..",
                    ".kwbbbbkkbbbbwk.",
                    "kkkkbbk..kbbkkkk",
                    "...kbk....kbk...",
                    "....kk....kk...."),
            new Design("Aigle", CHEST, -1, 3,
                    "kk............kk",
                    "knk....kk....knk",
                    ".knk..kwwk..knk.",
                    ".knnk.kwkk.knnk.",
                    "..knnkkwyykknnk.",
                    "..knnnkwwknnnk..",
                    "...knnknnknnk...",
                    "....kknnnnkk....",
                    "......knnk......",
                    ".....kyk.kyk....",
                    ".....k.....k...."),
            new Design("Rose des vents", CHEST, -1, 4,
                    "......k......",
                    ".....kwk.....",
                    ".....kwk.....",
                    "...k.kwk.k...",
                    "....kkwkk....",
                    ".kkkkwwwkkkk.",
                    "kwwwwwkwwwwwk",
                    ".kkkkdddkkkk.",
                    "....kkdkk....",
                    "...k.kdk.k...",
                    ".....kdk.....",
                    ".....kdk.....",
                    "......k......"),
            new Design("Tête de mort", CHEST, -1, 4,
                    "k..kkkkkkkk..k",
                    ".kkwwwwwwwwkk.",
                    "..kwwwwwwwwk..",
                    "..kwwwwwwwwk..",
                    "..kwkkwwkkwk..",
                    "..kwkkwwkkwk..",
                    "..kwwwkkwwwk..",
                    "...kwwwwwwk...",
                    "..k.kwkwkk.k..",
                    ".k..kkkkkk..k.",
                    "k............k"),
            new Design("Soleil", CHEST, -1, 4,
                    "......k......",
                    "..k...k...k..",
                    "...k.kkk.k...",
                    "....kyyyk....",
                    "...kyoooyk...",
                    ".kkyoyyyoykk.",
                    "...kyoooyk...",
                    "....kyyyk....",
                    "...k.kkk.k...",
                    "..k...k...k..",
                    "......k......"),
            new Design("Papillon", CHEST, -1, 5,
                    "..k........k..",
                    "...k......k...",
                    ".kkkk.kk.kkkk.",
                    "kppbbk..kbbppk",
                    "kpbbbbkkbbbbpk",
                    "kpbwbbkkbbwbpk",
                    ".kkbbbkkbbbkk.",
                    "..kpbkkkkbpk..",
                    "..kppk..kppk..",
                    "...kk....kk..."),
            new Design("Lotus", CHEST, -1, 7,
                    "......kk......",
                    ".....kppk.....",
                    "..kk.kppk.kk..",
                    ".kppkkppkkppk.",
                    ".kpppkppkpppk.",
                    "..kppppppppk..",
                    "...kkkkkkkk...",
                    ".gggggggggggg."),
    };

    // --- Dos (16 × 24) -----------------------------------------------------------------------------

    public static final Design[] BACKS = {
            new Design("Ailes d'ange", BACK, 0, 2,
                    "......k..k......",
                    ".....kw..wk.....",
                    "....kww..wwk....",
                    "...kwwk..kwwk...",
                    "..kwwkw..wkwwk..",
                    ".kwwkww..wwkwwk.",
                    "kwwkwwk..kwwkwwk",
                    "kwkwwkw..wkwwkwk",
                    "kwkwkwk..kwkwkwk",
                    ".kkwkwk..kwkwkk.",
                    "..kkkwk..kwkkk..",
                    "....kkk..kkk...."),
            new Design("Carpe koï", BACK, -1, 4,
                    ".......kkk....",
                    ".....kkoook...",
                    "...kkoowoook..",
                    "..kooooooooook",
                    ".kowkoooooook.",
                    "koooooooookk..",
                    ".kkooookkk.k..",
                    "...kkkk..kok..",
                    ".........kook.",
                    "..........kk.."),
            new Design("Montagnes et lune", BACK, 0, 3,
                    "..........kk....",
                    ".........kyyk...",
                    ".........kyyk...",
                    "..........kk....",
                    ".....k..........",
                    "....kwk.....k...",
                    "...kdddk...kwk..",
                    "..kddkddk.kddk..",
                    ".kddk.kddkddddk.",
                    "kkkkkkkkkkkkkkkk"),
            new Design("Arbre de vie", BACK, -1, 3,
                    "....kkkkkk....",
                    "..kkggggggkk..",
                    ".kggggggggggk.",
                    "kggggggggggggk",
                    ".kggggggggggk.",
                    "..kkgggggggk..",
                    "....kknnkk....",
                    "......nn......",
                    "......nn......",
                    ".....nnnn.....",
                    "...nn.nn.nn...",
                    "..n..n..n..n.."),
            new Design("Toile d'araignée", BACK, -1, 3,
                    "k.....k.....k",
                    ".k...kkk...k.",
                    "..kkk.k.kkk..",
                    "..k.k.k.k.k..",
                    ".k..kkkkk..k.",
                    "kk.k..k..k.kk",
                    "kkkkkkkkkkkkk",
                    "kk.k..k..k.kk",
                    ".k..kkkkk..k.",
                    "..k.k.k.k.k..",
                    "..kkk.k.kkk..",
                    ".k...kkk...k.",
                    "k.....k.....k"),
            new Design("Loup et lune", BACK, 0, 2,
                    "k..........kkk..",
                    "kk........kwwwk.",
                    ".kkk.k...kwwwwwk",
                    "..kkkkk..kwwwwwk",
                    "...kkwk..kwwwwwk",
                    "....kkk...kwwwk.",
                    "....kkkk...kkk..",
                    "...kkkkkk.......",
                    "...kkkkkkk......",
                    "...kdkkkkkk.....",
                    "...kdkkkkkkk....",
                    "...kd.kkkkkk....",
                    "...kd.kkkkkkk.k.",
                    "..kkk.kkkkkk.kk."),
    };

    // --- Petits tatouages --------------------------------------------------------------------------

    public static final Design[] SMALLS = {
            new Design("Étoile au cou", NECK, 4, 11,
                    "..k..",
                    ".kkk.",
                    "kkkkk",
                    ".kkk.",
                    ".k.k."),
            new Design("Hirondelle sur la main", HAND, 1, 18,
                    "kk....",
                    "kbk.kk",
                    ".kbkbk",
                    ".kbbbk",
                    "..kkk."),
            new Design("Code-barres sur la nuque", NAPE, 4, 12,
                    "k.kk.k.kk",
                    "k.kk.k.kk",
                    "k.kk.k.kk"),
            new Design("Cœur au poignet", HAND, 2, 16,
                    "kk.kk",
                    "krkrk",
                    ".krk.",
                    "..k.."),
            new Design("Points sur les doigts", HAND, 0, 22,
                    "k.k.k.k."),
            new Design("Note derrière l'oreille", EAR, 10, 8,
                    "..kk",
                    "..k.",
                    "..k.",
                    "kkk.",
                    "kk.."),
    };

    /** Les 30 motifs, dans l'ordre des listes ci-dessus (le choix 0 = « Aucun »). */
    public static final Design[] ALL = concat(ARMS, CHESTS, BACKS, SMALLS);

    /** Endroits du corps où poser un tatouage. */
    public static final String[] PLACES = {"Torse", "Dos", "Bras droit", "Bras droit (côté)", "Bras droit (dos)",
            "Bras gauche", "Bras gauche (côté)", "Bras gauche (dos)", "Jambe droite", "Jambe droite (côté)",
            "Mollet droit", "Jambe gauche", "Jambe gauche (côté)", "Mollet gauche", "Tête (côté droit)",
            "Tête (côté gauche)", "Nuque"};
    public static final int P_TORSE = 0, P_DOS = 1, P_BRAS = 2, P_TETE_DROITE = 14, P_TETE_GAUCHE = 15, P_NUQUE = 16;

    /** Endroit proposé quand on choisit un motif. */
    public static int defaultPlace(Design d) {
        return switch (d.zone()) {
            case CHEST -> P_TORSE;
            case BACK -> P_DOS;
            case NECK -> P_TETE_DROITE;
            case NAPE -> P_NUQUE;
            case EAR -> P_TETE_GAUCHE;
            default -> P_BRAS;
        };
    }

    private static Design[] concat(Design[]... lists) {
        int n = 0;
        for (Design[] l : lists) n += l.length;
        Design[] all = new Design[n];
        int i = 0;
        for (Design[] l : lists) for (Design d : l) all[i++] = d;
        return all;
    }

    /** Couleur et force d'encre d'une lettre du dessin (alpha 0 = rien). */
    public static int color(char c) {
        return switch (c) {
            case 'k', 'd' -> 0xFF1E2228;
            case 'r' -> 0xFFB0303A;
            case 'o' -> 0xFFD0702A;
            case 'y' -> 0xFFD8B840;
            case 'g' -> 0xFF3A7A44;
            case 'b' -> 0xFF3A5A9A;
            case 'p' -> 0xFF6A4A8A;
            case 'n' -> 0xFF6A4A30;
            case 'w' -> 0xFFF0ECE4;
            default -> 0;
        };
    }

    public static float alpha(char c) {
        return switch (c) {
            case 'k' -> 0.85F;
            case 'd' -> 0.4F;
            case 'w' -> 0.5F;
            case '.' , ' ' -> 0F;
            default -> 0.72F;
        };
    }

    /** Noms des motifs, « Aucun » en premier. */
    public static String[] names(Design[] designs) {
        String[] names = new String[designs.length + 1];
        names[0] = "Aucun";
        for (int i = 0; i < designs.length; i++) names[i + 1] = designs[i].name();
        return names;
    }
}
