package fr.pandoramc.station;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.InflaterInputStream;

/**
 * Tatouages du créateur de personnage. Les images (pixels du skin 256 × 256, en couleurs avec transparence) sont dans
 * {@code assets/pandoramc/personnage/tatouages.bin}, dans le même ordre que {@link #ALL} ; elles viennent en partie de
 * game-icons.net (voir tatouages-credits.txt à côté).
 *
 * <p>Chaque motif a un endroit proposé (bras, torse, dos, cou…) mais le joueur peut le poser sur n'importe
 * quelle partie du corps ({@link #PLACES}) et le faire glisser où il veut.
 */
public final class Tattoos {
    private Tattoos() {
    }

    /** Où le dessin est posé ; un {@code BAND} fait tout le tour du membre. */
    public static final int ARM = 0, BAND = 1, CHEST = 2, BACK = 3, NECK = 4, NAPE = 5, HAND = 6, EAR = 7, FACE = 8;

    /** Un motif : nom, emplacement proposé et centre (demi-pixels classiques, x = -1 : au milieu). */
    public record Design(String name, int zone, int x, int y) {}

    /** Image d'un motif : pixels ARGB. */
    public record Picture(int w, int h, int[] argb) {}

    /** Tous les motifs (le choix 0 = « Aucun »). Toujours ajouter à la fin : les personnages gardent le numéro. */
    public static final Design[] ALL = {
            new Design("Ancre", ARM, -1, 9),
            new Design("Rose", ARM, -1, 9),
            new Design("Poignard", ARM, -1, 9),
            new Design("Serpent", ARM, -1, 9),
            new Design("Plume", ARM, -1, 9),
            new Design("Croix et chapelet", ARM, -1, 9),
            new Design("Fil barbelé", BAND, -1, 7),
            new Design("Bracelet tribal", BAND, -1, 8),
            new Design("Éclair", ARM, -1, 9),
            new Design("Flèche", ARM, -1, 9),
            new Design("Cœur et flèche", CHEST, -1, 8),
            new Design("Hirondelles", CHEST, -1, 8),
            new Design("Aigle", CHEST, -1, 8),
            new Design("Rose des vents", CHEST, -1, 8),
            new Design("Tête de mort", CHEST, -1, 8),
            new Design("Soleil", CHEST, -1, 8),
            new Design("Papillon", CHEST, -1, 8),
            new Design("Lotus", CHEST, -1, 8),
            new Design("Ailes d'ange", BACK, -1, 9),
            new Design("Carpe koï", BACK, -1, 11),
            new Design("Montagnes et lune", BACK, -1, 9),
            new Design("Arbre de vie", BACK, -1, 9),
            new Design("Toile d'araignée", BACK, -1, 9),
            new Design("Loup et lune", BACK, -1, 9),
            new Design("Étoile au cou", NECK, 6, 13),
            new Design("Hirondelle sur la main", HAND, -1, 20),
            new Design("Code-barres sur la nuque", NAPE, 8, 13),
            new Design("Cœur au poignet", HAND, -1, 18),
            new Design("Points sur les doigts", HAND, -1, 22),
            new Design("Note derrière l'oreille", EAR, 12, 9),
            new Design("Clé ancienne", ARM, -1, 9),
            new Design("Trèfle à quatre feuilles", ARM, -1, 9),
            new Design("Cactus", ARM, -1, 9),
            new Design("Fusée", ARM, -1, 9),
            new Design("Sablier", ARM, -1, 9),
            new Design("Champignon", ARM, -1, 9),
            new Design("Cerises", ARM, -1, 9),
            new Design("Dé", ARM, -1, 9),
            new Design("Cadenas", ARM, -1, 9),
            new Design("Sapin", ARM, -1, 9),
            new Design("Patte de chat", ARM, -1, 9),
            new Design("Pique", ARM, -1, 9),
            new Design("Couronne", CHEST, -1, 8),
            new Design("Scorpion", CHEST, -1, 8),
            new Design("Requin", BACK, -1, 9),
            new Design("Croix celtique", CHEST, -1, 8),
            new Design("Vague", BACK, -1, 9),
            new Design("Branche de cerisier", BACK, -1, 9),
            new Design("Mandala", CHEST, -1, 8),
            new Design("Œil dans un triangle", CHEST, -1, 8),
            new Design("Hibou", CHEST, -1, 8),
            new Design("Chauve-souris", CHEST, -1, 8),
            new Design("Pieuvre", BACK, -1, 9),
            new Design("Saturne", BACK, -1, 9),
            new Design("Bateau", BACK, -1, 9),
            new Design("Montgolfière", BACK, -1, 9),
            new Design("Larme sous l'œil", FACE, 4, 10),
            new Design("Yin-yang", ARM, -1, 9),
            new Design("Infini", HAND, -1, 18),
            new Design("Croissant de lune", ARM, -1, 9),
            new Design("Étoile filante", ARM, -1, 9),
            new Design("Trois points", HAND, -1, 20),
            new Design("Dragon", BACK, -1, 9),
            new Design("Dragon enroulé", BACK, -1, 9),
            new Design("Tigre", CHEST, -1, 8),
            new Design("Lion", CHEST, -1, 8),
            new Design("Ours", CHEST, -1, 8),
            new Design("Loup", ARM, -1, 9),
            new Design("Corbeau", ARM, -1, 9),
            new Design("Renard", ARM, -1, 9),
            new Design("Cerf", CHEST, -1, 8),
            new Design("Masque oni", BACK, -1, 9),
            new Design("Samouraï", BACK, -1, 9),
            new Design("Katana", BACK, -1, 12),
            new Design("Épées croisées", CHEST, -1, 8),
            new Design("Poignard et rose", ARM, -1, 9),
            new Design("Revolver et rose", ARM, -1, 9),
            new Design("Fleurs", CHEST, -1, 8),
            new Design("Fleur et volutes", CHEST, -1, 8),
            new Design("Tournesol", ARM, -1, 9),
            new Design("Colibri", ARM, -1, 9),
            new Design("Libellule", ARM, -1, 9),
            new Design("Scarabée", ARM, -1, 9),
            new Design("Araignée", ARM, -1, 9),
            new Design("Tortue", ARM, -1, 9),
            new Design("Méduse", ARM, -1, 9),
            new Design("Hippocampe", ARM, -1, 9),
            new Design("Sirène", ARM, -1, 9),
            new Design("Kraken", BACK, -1, 9),
            new Design("Barre de bateau", ARM, -1, 9),
            new Design("Drakkar", BACK, -1, 9),
            new Design("Serpent infini", ARM, -1, 9),
            new Design("Œil d'Horus", NAPE, -1, 10),
            new Design("Attrape-rêves", ARM, -1, 9),
            new Design("Cœur ailé", CHEST, -1, 8),
            new Design("Crâne couronné", CHEST, -1, 8),
            new Design("Crâne de buffle", CHEST, -1, 8),
            new Design("La Faucheuse", BACK, -1, 9),
            new Design("Flammes", ARM, -1, 9),
            new Design("Masque à gaz", ARM, -1, 9),
            new Design("Radioactif", ARM, -1, 9),
            new Design("Danger biologique", ARM, -1, 9),
            new Design("Médecin de la peste", ARM, -1, 9),
            new Design("Phare", ARM, -1, 9)};

    private static Picture[] pictures;

    /** Image du motif {@code i} de {@link #ALL}. */
    public static synchronized Picture picture(int i) {
        if (pictures == null) pictures = load();
        return pictures[i];
    }

    private static Picture[] load() {
        try (InputStream raw = Tattoos.class.getResourceAsStream("/assets/pandoramc/personnage/tatouages.bin")) {
            if (raw == null) throw new IOException("tatouages.bin introuvable");
            DataInputStream in = new DataInputStream(new InflaterInputStream(raw));
            Picture[] all = new Picture[in.readUnsignedByte()];
            for (int i = 0; i < all.length; i++) {
                int w = in.readUnsignedByte();
                int h = in.readUnsignedByte();
                int[] argb = new int[w * h];
                for (int p = 0; p < argb.length; p++) argb[p] = Integer.rotateRight(in.readInt(), 8); // RGBA → ARGB
                all[i] = new Picture(w, h, argb);
            }
            return all;
        } catch (IOException e) {
            throw new IllegalStateException("Images des tatouages illisibles", e);
        }
    }

    /** Endroits du corps où poser un tatouage. */
    public static final String[] PLACES = {"Torse", "Dos", "Bras droit", "Bras droit (côté)", "Bras droit (dos)",
            "Bras gauche", "Bras gauche (côté)", "Bras gauche (dos)", "Jambe droite", "Jambe droite (côté)",
            "Mollet droit", "Jambe gauche", "Jambe gauche (côté)", "Mollet gauche", "Tête (côté droit)",
            "Tête (côté gauche)", "Nuque", "Visage", "Flanc droit", "Flanc gauche", "Bras droit (intérieur)",
            "Bras gauche (intérieur)", "Jambe droite (intérieur)", "Jambe gauche (intérieur)"};
    public static final int P_TORSE = 0, P_DOS = 1, P_BRAS = 2, P_TETE_DROITE = 14, P_TETE_GAUCHE = 15, P_NUQUE = 16,
            P_VISAGE = 17;

    /** Endroit proposé quand on choisit un motif. */
    public static int defaultPlace(Design d) {
        return switch (d.zone()) {
            case CHEST -> P_TORSE;
            case BACK -> P_DOS;
            case NECK -> P_TETE_DROITE;
            case NAPE -> P_NUQUE;
            case EAR -> P_TETE_GAUCHE;
            case FACE -> P_VISAGE;
            default -> P_BRAS;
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
