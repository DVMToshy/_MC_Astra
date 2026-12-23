package fr.pandoramc.blessures.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.Soins;

/**
 * Calcul des gestes de soin, sans rien de Minecraft : où vont les bras et la tête du soignant pour travailler sur la
 * blessure, et ce que fait le blessé. Angles en radians, positions en pixels du modèle de joueur.
 */
public final class GesteSoin {
    private static final float DEG = (float) (Math.PI / 180);
    /** Bras blessé ramené devant soi pour le soigner de l'autre main (le y s'inverse à gauche). */
    private static final float DEVANT_X = -1.15F, DEVANT_Y = -0.45F;

    /**
     * Pose d'un joueur : tête, bras droit et bras gauche (x puis y).
     *
     * @param penche    le corps se penche (comme accroupi) pour atteindre une jambe
     * @param changeMain l'objet passe dans l'autre main, car le bras qui le tient est blessé
     */
    public record Pose(float teteX, float teteY, float droitX, float droitY, float gaucheX, float gaucheY, boolean penche, boolean changeMain) {}

    private GesteSoin() {}

    /**
     * Pose du soignant.
     *
     * @param t             ticks depuis le début du geste
     * @param droitier      l'objet est tenu dans la main droite
     * @param versSoignant  du monde (par rapport aux pieds du blessé) au modèle du soignant ; null s'il se soigne lui-même
     * @param blesse        placement de la partie blessée dans ce même monde ; null s'il se soigne lui-même
     * @param jeu           main guidée par le mini-jeu ; null pour le mouvement automatique
     */
    public static Pose soignant(int acte, float t, float total, Impact.Point point, boolean droitier, Matrix4f versSoignant, Matrix4f blesse, Main jeu) {
        boolean moi = versSoignant == null;
        Vector3f cible = Impact.local(point);
        boolean brasDroit = moi && point.partie() == Impact.BRAS_DROIT, brasGauche = moi && point.partie() == Impact.BRAS_GAUCHE;
        boolean penche;
        if (moi) {
            penche = point.partie() >= Impact.JAMBE_DROITE;
            float bas = penche ? 3.2F : 0;
            switch (point.partie()) {
                case Impact.TETE -> cible.add(0, penche ? 4.2F : 0, 0);
                case Impact.CORPS -> {
                    cible.add(0, bas, 0);
                    // Le dos s'atteint par le côté, le ventre par devant.
                    cible.z = point.face() == Impact.DOS ? -1 : Math.min(cible.z, 0) - 2;
                }
                case Impact.BRAS_DROIT, Impact.BRAS_GAUCHE -> {
                    float cote = brasDroit ? 1 : -1;
                    new Matrix4f().translate(-5 * cote, 2, 0).rotateY(DEVANT_Y * cote).rotateX(DEVANT_X).transformPosition(cible);
                }
                default -> {
                    float cote = point.partie() == Impact.JAMBE_DROITE ? 1 : -1;
                    cible.add(-1.9F * cote, 12.2F, 4);
                }
            }
        } else {
            versSoignant.transformPosition(blesse.transformPosition(cible));
            penche = cible.y > 13;
        }
        float epaule = penche ? 5.2F : 2;
        boolean travailleDroit = brasDroit ? false : brasGauche || droitier;
        float cote = travailleDroit ? 1 : -1;
        float[] m = jeu == null ? mouvement(acte, t, total) : suivre(jeu, cote);
        float[] main = vise(new Vector3f(-5 * cote, epaule, 0), cible, m[0], m[1] * cote);
        float[] aide;
        if (brasDroit || brasGauche) {
            aide = new float[] {DEVANT_X, DEVANT_Y * (brasDroit ? 1 : -1)};
        } else if (moi && (Soins.avale(acte) || point.partie() == Impact.TETE)) {
            aide = new float[] {-0.15F, 0};
        } else {
            // L'autre main tient la peau à côté de la blessure.
            aide = vise(new Vector3f(5 * cote, epaule, 0), new Vector3f(cible).add(1.6F * cote, 0.8F, 0), m[2], m[3] * cote);
        }
        float[] tete = regard(new Vector3f(cible).sub(0, penche ? 4.2F : 0, 0));
        if (moi && Soins.avale(acte)) tete = new float[] {-12 * DEG * Math.min(1, t / 12), 0};
        else if (moi && point.partie() == Impact.TETE) tete = new float[] {4 * DEG, 0};
        return travailleDroit ? new Pose(tete[0], tete[1], main[0], main[1], aide[0], aide[1], penche, travailleDroit != droitier)
                : new Pose(tete[0], tete[1], aide[0], aide[1], main[0], main[1], penche, travailleDroit != droitier);
    }

    /** Tête du blessé tournée vers sa blessure (x, y) ; null s'il ne peut pas la voir. */
    public static float[] regardBlesse(Impact.Point point) {
        if (point.partie() == Impact.TETE || point.face() == Impact.DOS) return null;
        float cote = point.partie() == Impact.BRAS_DROIT || point.partie() == Impact.JAMBE_DROITE ? 1 : point.partie() == Impact.CORPS ? 0 : -1;
        boolean bras = point.partie() == Impact.BRAS_DROIT || point.partie() == Impact.BRAS_GAUCHE;
        // Penchée sur le torse, la tête cacherait la blessure au soignant.
        return new float[] {(bras ? 28 : point.partie() == Impact.CORPS ? 18 : 38) * DEG, (bras ? 30 : 10) * cote * DEG};
    }

    /**
     * Main du soignant pendant un mini-jeu.
     *
     * @param x      place autour de la blessure (1 = bord du jeu, y vers le bas)
     * @param appuie le soignant appuie
     * @param bande  l'autre main passe la bande : elle va à l'opposé
     * @param sursaut 1 juste après une erreur, puis 0 : la main recule
     */
    public record Main(float x, float y, boolean appuie, boolean bande, float sursaut) {}

    /** La main suit la souris du soignant ; même format que {@link #mouvement}. {@code cote} : 1 si la main droite travaille. */
    static float[] suivre(Main j, float cote) {
        float recul = -16 * j.sursaut;
        float x = 12 * j.y + (j.appuie ? 3 : 0) + recul, y = 15 * j.x * cote;
        return j.bande ? new float[] {x, y, -10 * j.y + recul, 12 * j.x * cote} : new float[] {x, y, 1 + recul * 0.5F, 0};
    }

    /** Mouvement de la main qui soigne (x, y) puis de l'autre (x, y), en degrés autour de la blessure. */
    static float[] mouvement(int acte, float t, float total) {
        switch (acte) {
            case Soins.DESINFECTER -> {
                // Tamponner autour de la plaie.
                float tape = Math.max(0, sin(t * 0.62F));
                return new float[] {-9 * tape + 3 * sin(t * 0.12F), 7 * cos(t * 0.21F), 0, 0};
            }
            case Soins.EXTRAIRE -> {
                // Chercher doucement, puis tirer d'un coup.
                float c = t % 44 / 44F;
                if (c < 0.62F) return new float[] {1.6F * sin(t * 1.7F), 2.4F * sin(t * 0.4F), 1, 0};
                float tire = sin((c - 0.62F) / 0.38F * (float) Math.PI);
                return new float[] {-24 * tire, 6 * tire, 2, 0};
            }
            case Soins.RECOUDRE -> {
                // Piquer, traverser, lever la main pour tendre le fil.
                float c = t % 26 / 26F, leve = sin(c * (float) Math.PI);
                return new float[] {-22 * leve * leve, 13 * sin(c * 2 * (float) Math.PI), 1.5F * sin(t * 0.24F), 0};
            }
            case Soins.PANSER, Soins.IMMOBILISER -> {
                // Les mains se relaient pour enrouler la bande.
                return new float[] {11 * sin(t * 0.4F), 15 * cos(t * 0.4F), -8 * sin(t * 0.4F), -9 * cos(t * 0.4F)};
            }
            case Soins.GARROT -> {
                // Tourner la barre pour serrer.
                return new float[] {8 * sin(t * 0.75F), 9 * cos(t * 0.75F), -3 - 2 * sin(t * 0.75F), -4};
            }
            case Soins.AVALER, Soins.ANTIBIOTIQUE -> {
                return new float[] {-5 * Math.max(0, sin(t * 0.5F)), 0, 0, 0};
            }
            case Soins.INJECTER, Soins.SERUM -> {
                return new float[] {-8 * (1 - Math.min(1, t / 14)) + 1.2F * sin(t * 0.3F), 0, 0, 0};
            }
            case Soins.RETIRER -> {
                // Petits coups de ciseaux, puis on tire la bande.
                float c = t % 34 / 34F;
                return c < 0.6F ? new float[] {3.5F * sin(t * 1.3F), 8 * (c / 0.6F - 0.5F), 0, 0}
                        : new float[] {-18 * sin((c - 0.6F) / 0.4F * (float) Math.PI), 4, 0, 0};
            }
            case Soins.COMPLET -> {
                float p = t / Math.max(1, total);
                return mouvement(p < 0.3F ? Soins.DESINFECTER : p < 0.65F ? Soins.RECOUDRE : Soins.PANSER, t, total);
            }
            default -> {
                // Étaler en petits cercles.
                return new float[] {6 * sin(t * 0.32F), 9 * cos(t * 0.32F), 0, 0};
            }
        }
    }

    /** Angles d'un bras (x, y) pour que la main pointe vers la cible, plus un mouvement en degrés. */
    private static float[] vise(Vector3f epaule, Vector3f cible, float dx, float dy) {
        Vector3f d = new Vector3f(cible).sub(epaule);
        if (d.lengthSquared() < 0.01F) d.set(0, 0, -1);
        d.normalize();
        return new float[] {-(float) Math.acos(Math.max(-1, Math.min(1, d.y))) + dx * DEG, (float) Math.atan2(-d.x, -d.z) + dy * DEG};
    }

    private static float[] regard(Vector3f cible) {
        Vector3f d = new Vector3f(cible).add(0, 4, 0);
        if (d.lengthSquared() < 0.01F) return new float[2];
        d.normalize();
        float limite = 65 * DEG;
        return new float[] {borne((float) Math.asin(Math.max(-1, Math.min(1, d.y))), 50 * DEG), borne((float) Math.atan2(-d.x, -d.z), limite)};
    }

    private static float borne(float v, float max) {
        return Math.max(-max, Math.min(max, v));
    }

    private static float sin(float v) {
        return (float) Math.sin(v);
    }

    private static float cos(float v) {
        return (float) Math.cos(v);
    }
}
