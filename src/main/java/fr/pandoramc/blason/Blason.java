package fr.pandoramc.blason;

import java.util.List;

import org.jetbrains.annotations.Nullable;

/**
 * Le blason d'une faction : un fond (la couleur de la faction), un motif dans une 2e couleur, un symbole derrière, un symbole
 * devant, et par-dessus un dessin fait à la main. Les valeurs reçues d'un client sont remises dans les clous à la création.
 *
 * @param dessin vide, ou {@link #COTE} x {@link #COTE} caractères : '0' = rien, sinon rang + 1 dans {@link #PALETTE} en base 36
 * @param couleur3 {@code couleur3}, {@code symbole} et {@code taille} : le seul symbole des blasons de la v0.1.444, repris dans {@code devant}
 */
public record Blason(int couleur2, String motif, Couche devant, Couche derriere, String dessin,
        @Nullable Integer couleur3, @Nullable String symbole, @Nullable Integer taille) {
    public static final int COTE = 32;
    public static final List<String> MOTIFS = List.of("uni", "moitie_v", "moitie_h", "coupe", "coupe_g", "quartiers", "canton", "bordure",
            "bande_v", "bande_h", "bande_d", "bande_g", "pal_double", "fasce_double", "croix", "croix_nord",
            "sautoir", "triangle", "chevron", "chevrons", "pointe", "losange", "losanges", "dents",
            "damier", "damier_petit", "rayures", "vagues", "rayons", "cercle", "anneau", "camouflage");

    public record Categorie(String nom, List<String> symboles) {}

    /** Images blanches de textures/blason/ (game-icons.net) ; 39 par catégorie au plus, la grille de l'onglet est pleine. */
    public static final List<Categorie> CATEGORIES = List.of(
            new Categorie("Animaux", List.of(
                    "loup", "corbeau", "rat", "serpent", "ours", "cerf", "sanglier", "aigle", "scorpion", "araignee", "lion", "renard", "requin",
                    "chauve_souris", "hibou", "taureau", "cheval", "crocodile", "tortue", "poisson", "abeille", "fourmi", "libellule", "poulpe",
                    "chat", "chien", "lapin", "belier", "gorille", "rhino", "elephant", "cobra", "coq", "grenouille", "dragon", "patte", "mouche",
                    "crabe")),
            new Categorie("Survie", List.of(
                    "crane", "masque", "radiation", "biohazard", "nucleaire", "crane_demon", "crane_feu", "crane_corne", "faucheuse", "fantome",
                    "zombie", "main_zombie", "tombe", "os", "goutte", "poison", "barbele", "piege", "feu_camp", "tente", "boussole", "lanterne",
                    "jerrican", "conserve", "seringue", "pilule", "croix", "sac", "jumelles", "talkie")),
            new Categorie("Armes", List.of(
                    "haches", "epees", "pistolets", "balles", "cible", "poing", "fusil", "pompe", "sniper", "revolver", "grenade", "molotov",
                    "dynamite", "bombe", "missile", "arc", "arbalete", "couteau", "machette", "masse", "batte", "lance", "trident", "faux",
                    "bouclier", "casque", "samourai", "tank", "tronconneuse", "griffes")),
            new Categorie("Métiers", List.of(
                    "engrenage", "cle", "marteau", "pioche", "pelle", "enclume", "scie", "ble", "carotte", "vache", "pain", "marmite", "biere",
                    "balance", "livre", "plume", "medecin", "fiole", "argent", "cigarette", "diamant", "maison", "chateau", "usine", "train", "metro",
                    "rail", "voiture", "moto", "camion", "ancre", "bateau", "avion", "radio", "ampoule", "pile", "prise")),
            new Categorie("Signes", List.of(
                    "main", "flamme", "eclair", "soleil", "lune", "etoile", "montagne", "arbre", "champignon", "couronne", "oeil", "coeur", "rose",
                    "trefle", "feuille", "lotus", "lys", "laurier", "ailes", "plume_seule", "yinyang", "infini", "spirale", "triquetra", "pique",
                    "carreau", "trefle_carte", "des", "masques", "sablier", "clef", "cadenas", "cloche", "cor", "poignee", "flocon", "vague",
                    "tornade", "pointe")));
    public static final List<String> SYMBOLES = CATEGORIES.stream().flatMap(c -> c.symboles().stream()).toList();
    public static final int TAILLES = 5;
    public static final List<String> DISPOSITIONS = List.of("Seul", "Deux", "Trois", "Coins", "Cercle");
    public static final List<String> CONTOURS = List.of("Aucun", "Noir", "Blanc", "2e couleur");

    /**
     * Un symbole.
     *
     * @param tour quarts de tour (0 à 3), + 4 s'il est retourné comme dans un miroir
     */
    public record Couche(String symbole, int couleur, int taille, int disposition, int contour, int tour) {
        public Couche {
            if (symbole == null || !SYMBOLES.contains(symbole)) symbole = "";
            couleur &= 0xFFFFFF;
            taille = Math.clamp(taille, 1, TAILLES);
            disposition = Math.clamp(disposition, 0, DISPOSITIONS.size() - 1);
            contour = Math.clamp(contour, 0, CONTOURS.size() - 1);
            tour &= 7;
        }

        public Couche avecSymbole(String s) {
            return new Couche(s, couleur, taille, disposition, contour, tour);
        }

        public Couche avecCouleur(int c) {
            return new Couche(symbole, c, taille, disposition, contour, tour);
        }

        public Couche avecTaille(int t) {
            return new Couche(symbole, couleur, t, disposition, contour, tour);
        }

        public Couche avecDisposition(int d) {
            return new Couche(symbole, couleur, taille, d, contour, tour);
        }

        public Couche avecContour(int c) {
            return new Couche(symbole, couleur, taille, disposition, c, tour);
        }

        public Couche avecTour(int t) {
            return new Couche(symbole, couleur, taille, disposition, contour, t);
        }
    }

    public static final int[] PALETTE = {
            0x15171A, 0x3A3D42, 0x6E737A, 0xA9AEB5, 0xECE7DA, 0xFFFFFF, 0x4A1512, 0x8E1F1A,
            0xD33A2F, 0xF0776B, 0x5C3214, 0xA3591E, 0xE8872B, 0xF5B64A, 0x6B5A12, 0xC9A227,
            0xF2DC5D, 0x1F3A1C, 0x3F6B2A, 0x79A63A, 0xB9D77A, 0x0F3D3A, 0x1F7F78, 0x5CC7BB,
            0x14264D, 0x2A55A3, 0x5A97E0, 0xA9D2F5, 0x35194F, 0x7440A8, 0xB98AE0, 0xE07FB4};
    private static final Couche DEVANT = new Couche("", 0xECE7DA, 3, 0, 0, 0), DERRIERE = new Couche("", 0xA9AEB5, 4, 0, 0, 0);
    public static final Blason DEFAUT = new Blason(0x15171A, "uni", DEVANT, DERRIERE, "");

    public Blason(int couleur2, String motif, Couche devant, Couche derriere, String dessin) {
        this(couleur2, motif, devant, derriere, dessin, null, null, null);
    }

    public Blason {
        couleur2 &= 0xFFFFFF;
        if (motif == null || !MOTIFS.contains(motif)) motif = "uni";
        if (devant == null) devant = couleur3 == null ? DEVANT : new Couche(symbole, couleur3, taille == null ? 3 : taille + 1, 0, 0, 0);
        if (derriere == null) derriere = DERRIERE;
        if (dessin == null || !valide(dessin)) dessin = "";
        couleur3 = null;
        symbole = null;
        taille = null;
    }

    private static boolean valide(String d) {
        if (d.length() != COTE * COTE) return false;
        boolean plein = false;
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            boolean chiffre = c >= '0' && c <= '9';
            if (!chiffre && (c < 'a' || c > 'z') || Character.digit(c, 36) > PALETTE.length) return false;
            plein |= c != '0';
        }
        return plein;
    }

    public Blason avecCouleur2(int c) {
        return new Blason(c, motif, devant, derriere, dessin);
    }

    public Blason avecMotif(String m) {
        return new Blason(couleur2, m, devant, derriere, dessin);
    }

    /** {@code fond} : le symbole de derrière. */
    public Couche couche(boolean fond) {
        return fond ? derriere : devant;
    }

    public Blason avecCouche(boolean fond, Couche c) {
        return new Blason(couleur2, motif, fond ? devant : c, fond ? c : derriere, dessin);
    }

    public Blason avecDessin(String d) {
        return new Blason(couleur2, motif, devant, derriere, d);
    }
}
