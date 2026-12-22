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
 */
public record Blessure(int type, int taille, int partie, int face, float u, float v, int graine, int stade, boolean saigne) {
    public static final int BLEU = 0, COUPURE = 1, BALLE = 2, MORSURE = 3;
    public static final int STADES = 4;
}
