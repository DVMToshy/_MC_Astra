package fr.pandoramc.blessures;

/**
 * Une marque sur le corps d'un joueur.
 *
 * @param type    {@link #BLEU}, {@link #COUPURE}, {@link #BALLE} ou {@link #MORSURE}
 * @param taille  de 1 (petite) à 4 (grave)
 * @param partie  partie du corps ({@link Impact#TETE}…)
 * @param face    côté de cette partie ({@link Impact#DROITE}…)
 * @param u       position sur ce côté, de gauche à droite de la texture (0 à 1)
 * @param v       position sur ce côté, de haut en bas (0 à 1)
 * @param graine  hasard du dessin : la même marque a la même forme chez tout le monde
 * @param stade   0 = fraîche, 1 = sèche, 2 = cicatrise, 3 = presque partie
 * @param saigne  le sang coule encore
 * @param soins   soins déjà reçus : {@link #DESINFECTEE}, {@link #EXTRAITE}, {@link #RECOUSUE}, {@link #GARROT}, et ce qui
 *                est posé dessus ({@link #pansement()})
 */
public record Blessure(int type, int taille, int partie, int face, float u, float v, int graine, int stade, boolean saigne, int soins) {
    public static final int BLEU = 0, COUPURE = 1, BALLE = 2, MORSURE = 3, FRACTURE = 4;
    public static final int TYPES = 5;
    /** À partir de cette gravité, une fracture est ouverte : l'os a percé la peau. */
    public static final int OUVERTE = 3;
    public static final int STADES = 4;

    public static final int DESINFECTEE = 1, EXTRAITE = 2, RECOUSUE = 4, GARROT = 64;
    /** Ce qui est posé sur la blessure, visible sur le skin ; 0 = rien. */
    public static final int PANSEMENT = 1, BANDAGE = 2, COMPRESSE = 3, COMPRESSIF = 4, POMMADE = 5, ATTELLE = 6, GLACE = 7;

    public boolean a(int soin) {
        return (soins & soin) != 0;
    }

    public int pansement() {
        return soins >> 3 & 7;
    }

    /** Fracture dont l'os a percé la peau. */
    public boolean ouverte() {
        return type == FRACTURE && taille >= OUVERTE;
    }

    /** Pansement, bandage ou attelle, qui se coupe aux ciseaux (une crème ou de la glace part toute seule). */
    public boolean aCouper() {
        int p = pansement();
        return p != 0 && p != POMMADE && p != GLACE;
    }

    /** Les mêmes soins, avec ce pansement à la place de l'ancien. */
    static int poser(int soins, int pansement) {
        return soins & ~(7 << 3) | pansement << 3;
    }
}
