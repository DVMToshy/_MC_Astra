package fr.pandoramc.blason;

import java.util.List;

/**
 * Le blason d'une faction : un fond (la couleur de la faction), un motif dans une 2e couleur, un symbole dans une 3e,
 * et par-dessus un dessin fait à la main. Les valeurs reçues d'un client sont remises dans les clous à la création.
 *
 * @param taille du symbole : 1 petit, 2 moyen, 3 grand
 * @param dessin vide, ou {@link #COTE} x {@link #COTE} caractères : '0' = rien, sinon rang + 1 dans {@link #PALETTE} en base 36
 */
public record Blason(int couleur2, int couleur3, String motif, String symbole, int taille, String dessin) {
    public static final int COTE = 32;
    public static final List<String> MOTIFS = List.of("uni", "moitie_v", "moitie_h", "coupe", "bande_v", "bande_h", "bande_d", "croix",
            "sautoir", "quartiers", "triangle", "chevron", "bordure", "losange", "damier", "rayures");
    /** Images blanches de textures/blason/ (game-icons.net). */
    public static final List<String> SYMBOLES = List.of("crane", "masque", "loup", "corbeau", "rat", "serpent", "ours", "cerf", "sanglier", "aigle",
            "scorpion", "araignee", "radiation", "biohazard", "engrenage", "cle", "haches", "epees", "pistolets", "balles", "cible", "poing", "main",
            "flamme", "eclair", "soleil", "lune", "etoile", "montagne", "arbre", "champignon", "ble", "ancre", "metro", "radio", "couronne", "oeil",
            "coeur", "croix");
    public static final int[] PALETTE = {
            0x15171A, 0x3A3D42, 0x6E737A, 0xA9AEB5, 0xECE7DA, 0xFFFFFF, 0x4A1512, 0x8E1F1A,
            0xD33A2F, 0xF0776B, 0x5C3214, 0xA3591E, 0xE8872B, 0xF5B64A, 0x6B5A12, 0xC9A227,
            0xF2DC5D, 0x1F3A1C, 0x3F6B2A, 0x79A63A, 0xB9D77A, 0x0F3D3A, 0x1F7F78, 0x5CC7BB,
            0x14264D, 0x2A55A3, 0x5A97E0, 0xA9D2F5, 0x35194F, 0x7440A8, 0xB98AE0, 0xE07FB4};
    public static final Blason DEFAUT = new Blason(0x15171A, 0xECE7DA, "uni", "", 2, "");

    public Blason {
        couleur2 &= 0xFFFFFF;
        couleur3 &= 0xFFFFFF;
        if (motif == null || !MOTIFS.contains(motif)) motif = "uni";
        if (symbole == null || !SYMBOLES.contains(symbole)) symbole = "";
        taille = Math.clamp(taille, 1, 3);
        if (dessin == null || !valide(dessin)) dessin = "";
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
        return new Blason(c, couleur3, motif, symbole, taille, dessin);
    }

    public Blason avecCouleur3(int c) {
        return new Blason(couleur2, c, motif, symbole, taille, dessin);
    }

    public Blason avecMotif(String m) {
        return new Blason(couleur2, couleur3, m, symbole, taille, dessin);
    }

    public Blason avecSymbole(String s, int taille) {
        return new Blason(couleur2, couleur3, motif, s, taille, dessin);
    }

    public Blason avecDessin(String d) {
        return new Blason(couleur2, couleur3, motif, symbole, taille, d);
    }
}
