package fr.pandoramc.blessures;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Trouve l'endroit exact du corps touché par un coup ou une balle : le rayon est comparé aux six pavés du modèle
 * de joueur (tête, corps, bras, jambes), placés comme à l'écran (direction du corps, de la tête, accroupi, assis,
 * allongé, objet ou arme à feu en main). Le balancement des bras et des jambes pendant la marche n'est connu que de
 * l'écran de chaque joueur : celui qui frappe calcule donc lui-même l'endroit (voir {@code client/ImpactClient}).
 */
public final class Impact {
    public static final int TETE = 0, CORPS = 1, BRAS_DROIT = 2, BRAS_GAUCHE = 3, JAMBE_DROITE = 4, JAMBE_GAUCHE = 5;
    /** Côtés dans l'ordre de la texture : les quatre premiers se suivent et font le tour du membre. */
    public static final int DROITE = 0, DEVANT = 1, GAUCHE = 2, DOS = 3, HAUT = 4, BAS = 5;

    /** Pavé de chaque partie autour de son articulation, en pixels de skin : x, y, z, largeur, hauteur, profondeur. */
    private static final float[][] BOITES = {
            {-4, -8, -4, 8, 8, 8}, {-4, 0, -2, 8, 12, 4}, {-3, -2, -2, 4, 12, 4},
            {-1, -2, -2, 4, 12, 4}, {-2, 0, -2, 4, 12, 4}, {-2, 0, -2, 4, 12, 4}};
    /** Bras fins (skin « slim »). */
    private static final float[] DROIT_FIN = {-2, -2, -2, 3, 12, 4}, GAUCHE_FIN = {-1, -2, -2, 3, 12, 4};

    /**
     * Position du joueur touché. Angles en degrés, comme dans Minecraft.
     *
     * @param tientDroit  un objet dans la main droite : ce bras se lève un peu ({@code tientGauche} : l'autre)
     * @param fin         bras de 3 pixels
     * @param marche      avancée de la marche, et {@code elan} sa force (0 à 1) : balancement des bras et des jambes
     */
    public record Pose(float corps, float tete, float regard, float echelle, boolean accroupi, boolean assis,
            boolean allonge, boolean arme, boolean tientDroit, boolean tientGauche, boolean fin, float marche, float elan) {
        public Pose(float corps, float tete, float regard, float echelle, boolean accroupi, boolean assis, boolean allonge, boolean arme) {
            this(corps, tete, regard, echelle, accroupi, assis, allonge, arme, false, false, false, 0, 0);
        }
    }

    private static float[] boite(int partie, boolean fin) {
        return !fin || partie != BRAS_DROIT && partie != BRAS_GAUCHE ? BOITES[partie] : partie == BRAS_DROIT ? DROIT_FIN : GAUCHE_FIN;
    }

    /** Endroit touché ; u et v de 0 à 1 sur le côté. */
    public record Point(int partie, int face, float u, float v) {}

    private Impact() {}

    /**
     * Premier endroit du corps sur le rayon ; si le rayon passe juste à côté (la zone de touche du jeu est plus large
     * que le corps), l'endroit le plus proche.
     *
     * @param depart    départ du rayon, par rapport aux pieds du joueur
     * @param direction direction du rayon
     */
    public static Point chercher(Pose pose, Vector3f depart, Vector3f direction) {
        Point p = toucher(pose, depart, direction);
        return p != null ? p : proche(pose, depart, direction);
    }

    /** Comme {@link #chercher}, mais null si le rayon passe à côté du corps. */
    public static Point toucher(Pose pose, Vector3f depart, Vector3f direction) {
        Matrix4f[] parties = parties(pose);
        Point meilleur = null;
        float distance = Float.MAX_VALUE;
        for (int i = 0; i < parties.length; i++) {
            Matrix4f inverse = parties[i].invert();
            Vector3f o = inverse.transformPosition(new Vector3f(depart));
            Vector3f d = inverse.transformDirection(new Vector3f(direction));
            float[] b = boite(i, pose.fin);
            float entree = 0, sortie = Float.MAX_VALUE;
            int axe = -1;
            for (int a = 0; a < 3 && entree <= sortie; a++) {
                if (Math.abs(d.get(a)) < 1e-6F) {
                    if (o.get(a) < b[a] || o.get(a) > b[a] + b[a + 3]) entree = Float.MAX_VALUE;
                    continue;
                }
                float t1 = (b[a] - o.get(a)) / d.get(a), t2 = (b[a] + b[a + 3] - o.get(a)) / d.get(a);
                if (Math.min(t1, t2) > entree) {
                    entree = Math.min(t1, t2);
                    axe = a;
                }
                sortie = Math.min(sortie, Math.max(t1, t2));
            }
            if (axe < 0 || entree > sortie || entree >= distance) continue;
            distance = entree;
            Vector3f p = new Vector3f(d).mul(entree).add(o);
            meilleur = point(i, b, axe, d.get(axe) < 0, p);
        }
        return meilleur;
    }

    /**
     * Un endroit au hasard sur le côté du corps que l'on voit en regardant dans la direction (dx, dz), à plat, entre
     * deux hauteurs au-dessus des pieds.
     */
    public static Point auHasard(Pose pose, float dx, float dz, float bas, float haut, java.util.function.Supplier<Float> hasard) {
        Vector3f direction = new Vector3f(dx, 0, dz);
        float y = 0;
        for (int essai = 0; essai < 12; essai++) {
            y = bas + (haut - bas) * hasard.get();
            float cote = (hasard.get() - 0.5F) * 0.9F * pose.echelle;
            Point p = toucher(pose, new Vector3f(-dx * 4 - dz * cote, y, -dz * 4 + dx * cote), direction);
            if (p != null) return p;
        }
        return chercher(pose, new Vector3f(-dx * 4, y, -dz * 4), direction);
    }

    private static Point proche(Pose pose, Vector3f depart, Vector3f direction) {
        Matrix4f[] inverses = parties(pose);
        Point meilleur = null;
        float distance = Float.MAX_VALUE;
        Vector3f pas = new Vector3f(direction).normalize(0.05F);
        for (int i = 0; i < inverses.length; i++) {
            float[] b = boite(i, pose.fin);
            Vector3f p = inverses[i].invert().transformPosition(new Vector3f(depart));
            Vector3f d = inverses[i].transformDirection(new Vector3f(pas));
            for (int n = 0; n < 160; n++, p.add(d)) {
                float total = 0, plus = -1;
                int axe = 0;
                for (int a = 0; a < 3; a++) {
                    float hors = Math.max(0, Math.max(b[a] - p.get(a), p.get(a) - b[a] - b[a + 3]));
                    total += hors * hors;
                    if (hors > plus) {
                        plus = hors;
                        axe = a;
                    }
                }
                if (total >= distance) continue;
                distance = total;
                meilleur = point(i, b, axe, p.get(axe) > b[axe] + b[axe + 3] / 2, p);
            }
        }
        return meilleur;
    }

    /** Du point touché (en pixels de la partie) à sa place sur la texture du côté. */
    private static Point point(int partie, float[] b, int axe, boolean cotePlus, Vector3f p) {
        float x = borne((p.x - b[0]) / b[3]), y = borne((p.y - b[1]) / b[4]), z = borne((p.z - b[2]) / b[5]);
        return switch (axe) {
            case 0 -> cotePlus ? new Point(partie, GAUCHE, z, y) : new Point(partie, DROITE, 1 - z, y);
            case 1 -> new Point(partie, cotePlus ? BAS : HAUT, x, 1 - z);
            default -> cotePlus ? new Point(partie, DOS, 1 - x, y) : new Point(partie, DEVANT, x, y);
        };
    }

    private static float borne(float f) {
        return Math.max(0F, Math.min(1F, f));
    }

    /** Placement de chaque partie dans le monde (mêmes étapes que le dessin du joueur par Minecraft). */
    static Matrix4f[] parties(Pose pose) {
        Matrix4f m = base(pose);

        float ty = rad(pose.tete - pose.corps), tx = pose.allonge ? rad(-45) : rad(pose.regard);
        // Marche : bras et jambes opposés, comme dans HumanoidModel.
        float pas = pose.assis ? 0 : (float) Math.cos(pose.marche * 0.6662F) * Math.min(1, pose.elan);
        float assis = pose.assis ? rad(-36) : 0, droitX = assis - pas, gaucheX = assis + pas, droitY = 0, gaucheY = 0;
        if (pose.tientDroit) droitX = droitX * 0.5F - rad(18);
        if (pose.tientGauche) gaucheX = gaucheX * 0.5F - rad(18);
        if (pose.accroupi) {
            droitX += 0.4F;
            gaucheX += 0.4F;
        }
        if (pose.arme) {
            // Même pose que TaCZ : les deux bras tiennent l'arme devant soi.
            droitX = gaucheX = -1.4F + tx;
            droitY = -0.3F + ty;
            gaucheY = 0.8F + ty;
        }
        boolean bas = pose.accroupi;
        float jambe = pose.assis ? -1.4137F : 0, ecart = pose.assis ? rad(18) : 0;
        float hanche = bas ? 12.2F : 12, recul = bas ? 4 : 0;
        return new Matrix4f[] {
                partie(m, 0, bas ? 4.2F : 0, 0, tx, ty),
                partie(m, 0, bas ? 3.2F : 0, 0, bas ? 0.5F : 0, 0),
                partie(m, -5, epaule(pose), 0, droitX, droitY),
                partie(m, 5, epaule(pose), 0, gaucheX, gaucheY),
                partie(m, -1.9F, hanche, recul, jambe + 1.4F * pas, ecart),
                partie(m, 1.9F, hanche, recul, jambe - 1.4F * pas, -ecart)};
    }

    private static float epaule(Pose pose) {
        return pose.accroupi ? 5.2F : pose.fin ? 2.5F : 2;
    }

    /** Des pixels du modèle (origine à la base du cou, y vers le bas, face vers -z) au monde, par rapport aux pieds. */
    public static Matrix4f base(Pose pose) {
        Matrix4f m = new Matrix4f();
        if (pose.accroupi) m.translate(0, -0.125F * pose.echelle, 0);
        m.scale(pose.echelle).rotateY(rad(180 - pose.corps));
        if (pose.allonge) m.rotateX(rad(-90)).translate(0, -1, 0.3F);
        return m.scale(-0.9375F, -0.9375F, 0.9375F).translate(0, -1.501F, 0).scale(1 / 16F);
    }

    /** Bras tendu par un blessé pendant qu'on le soigne : angles x et y (le y s'inverse pour le bras gauche). */
    public static final float TENDU_X = -1.05F, TENDU_Y = 0.3F;

    /** Placement d'une partie dans le monde ; un bras blessé est tendu vers le soignant. */
    public static Matrix4f placer(Pose pose, int partie) {
        if (partie != BRAS_DROIT && partie != BRAS_GAUCHE) return parties(pose)[partie];
        float cote = partie == BRAS_DROIT ? 1 : -1;
        return partie(base(pose), -5 * cote, epaule(pose), 0, TENDU_X, TENDU_Y * cote);
    }

    /** Un endroit du corps, en pixels autour de l'articulation de sa partie (l'inverse de {@link #point}). */
    public static Vector3f local(Point p) {
        float[] b = BOITES[p.partie];
        float x = switch (p.face) {
            case DROITE -> 0;
            case GAUCHE -> 1;
            case DOS -> 1 - p.u;
            default -> p.u;
        };
        float y = p.face == HAUT ? 0 : p.face == BAS ? 1 : p.v;
        float z = switch (p.face) {
            case DROITE -> 1 - p.u;
            case GAUCHE -> p.u;
            case DOS -> 1;
            case DEVANT -> 0;
            default -> 1 - p.v;
        };
        return new Vector3f(b[0] + x * b[3], b[1] + y * b[4], b[2] + z * b[5]);
    }

    private static Matrix4f partie(Matrix4f m, float x, float y, float z, float rx, float ry) {
        return new Matrix4f(m).translate(x, y, z).rotateY(ry).rotateX(rx);
    }

    private static float rad(float degres) {
        return (float) Math.toRadians(degres);
    }
}
