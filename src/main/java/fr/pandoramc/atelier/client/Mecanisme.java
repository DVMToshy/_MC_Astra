package fr.pandoramc.atelier.client;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** L'établi de mécanicien : monter des engrenages qui s'entraînent vraiment, les graisser, et lancer la machine finie. */
final class Mecanisme {
    /** Les axes de la platine et le nombre de dents de chaque roue ; deux voisines se touchent. */
    private static final float[][] AXES = {{-8.2F, -1.6F}, {-2.98F, -0.22F}, {1.44F, 2.88F}, {6.66F, 1.5F}};
    private static final int[] DENTS = {11, 16, 11, 16};
    private static final float PLAN = 0.6F;

    private Mecanisme() {
    }

    private static Vector3f axe(int i) {
        return new Vector3f(AXES[i][0], PLAN + 1.6F, AXES[i][1]);
    }

    /** La platine avec ses {@code n} premières roues ; {@code angle} est celui de la manivelle, les autres suivent dent par dent. */
    private static void platine(Scene3D s, int n, float angle) {
        s.pose("platine_meca", new Matrix4f());
        float a = angle;
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                float f = (float) Math.atan2(AXES[i][1] - AXES[i - 1][1], AXES[i][0] - AXES[i - 1][0]);
                a = f + Mth.PI + Mth.PI / DENTS[i] - DENTS[i - 1] / (float) DENTS[i] * (a - f);
            }
            s.pose("pignon_" + DENTS[i], new Matrix4f().translate(AXES[i][0], PLAN, AXES[i][1]).rotateY(-a));
        }
        s.pose("manivelle", new Matrix4f().translate(AXES[0][0], PLAN + 1.5F, AXES[0][1]).rotateY(-angle).scale(0.8F));
    }

    /** La main gauche sur la poignée de la manivelle. */
    private static void tourne(Chantier e, float angle) {
        float x = AXES[0][0] + 3.4F * Mth.cos(angle), z = AXES[0][1] + 3.4F * Mth.sin(angle);
        e.main(false, new Vector3f(x, PLAN + 5.4F, z), new Vector3f(x - 11, PLAN + 11, z + 19), 10);
    }

    /** Poser chaque roue sur son axe : elle s'engrène avec la précédente et tout tourne. */
    static final class Engrener extends Gestes.Poser {
        private float angle = 0.4F, elan;

        Engrener(Chantier e) {
            super(e, 15.5F, 2.5F, 3.6F, 1.2F);
        }

        @Override
        Vector3f cible(int i) {
            return axe(i + 1);
        }

        @Override
        String consigne() {
            return porte ? "Pose l'engrenage sur son axe" : "Prends l'engrenage posé à droite";
        }

        @Override
        String aCote() {
            return "Les dents ne s'accrochent pas";
        }

        @Override
        void pose(Vector3f c) {
            elan = 1;
            e.son(SoundEvents.CHAIN_PLACE, 0.8F, 0.9F);
            e.eclats(c.x, c.y, c.z, 5, 0xFFFFD890, 0.6F);
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            float v = 5 * elan;
            if (elan > 0.05F && Mth.floor((angle + v * dt) * 2) != Mth.floor(angle * 2)) e.son(SoundEvents.CHAIN_STEP, 1.6F, 0.25F);
            angle += v * dt;
            elan = Math.max(0, elan - dt * 0.8F);
        }

        @Override
        void scene(Scene3D s, float t) {
            platine(s, 1 + e.faits(), angle);
            tourne(e, angle);
            if (e.faits() >= e.coups()) return;
            String nom = "pignon_" + DENTS[e.faits() + 1];
            float y = porte ? leve() - 1.6F : 0;
            s.pose(nom, new Matrix4f().translate(vx, y, vz).rotateY(porte ? 0 : 0.3F));
            if (porte) e.main(true, vx + 2.2F, y + 2.4F, vz + 1.4F);
            else e.main(true, e.x + 1, 4, e.z + 1.5F);
        }
    }

    /** Une goutte d'huile sur chaque axe, ni trop ni trop peu. */
    static final class Graisser extends Gestes.Viser {
        /** Sur les engrenages montés juste avant, ou sur l'objet. */
        private final boolean roues;
        private final int nombre;
        private float angle = 0.4F;

        Graisser(Chantier e, int roues) {
            super(e, 0.62F, 1.1F);
            this.roues = roues > 0;
            nombre = roues;
        }

        @Override
        Vector3f cible(int i) {
            if (roues) return axe(Math.min(nombre, 1 + i * (nombre > 2 ? 2 : 1)));
            float[] p = e.piece.point(i, e.coups());
            return new Vector3f(p[0], e.dessus(p[0], p[1]), p[1]);
        }

        @Override
        float[] vue() {
            return new float[] {0, 0.8F, 0, 0.88F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand la goutte est dans le vert" : "Vise l'axe, garde le clic pour presser la burette";
        }

        @Override
        String aCote() {
            return "L'huile tombe à côté";
        }

        @Override
        String tropPlein() {
            return "Trop d'huile, ça déborde";
        }

        @Override
        void tombe(float force) {
            if (e.hasard.nextInt(9) == 0) e.son(SoundEvents.HONEY_BLOCK_STEP, 1.8F, 0.25F);
        }

        @Override
        void animer(float dt) {
            angle += dt * 0.7F;
        }

        @Override
        void finir() {
            if (!roues) for (int i = 0; i < e.coups(); i++) e.restes.add(new Chantier.Reste(Maille.de("goutte"), new Matrix4f().translate(cible(i)).scale(0.7F, 0.12F, 0.7F), 0.8F));
        }

        @Override
        void scene(Scene3D s, float t) {
            if (roues) {
                platine(s, 1 + nombre, angle);
                tourne(e, angle);
            } else {
                e.dessinerPiece();
                e.tenir(e.piece.plaque[0] + 2, 1.6F, 3);
            }
            for (int i = 0; i < Math.min(e.faits(), e.coups()); i++) s.pose("goutte", new Matrix4f().translate(cible(i)).scale(1.7F, 0.16F, 1.7F));
            if (e.faits() >= e.coups()) return;
            Vector3f c = cible();
            float y = c.y + (tient ? 1.5F : 2.4F);
            if (dose > 0) {
                // l'huile s'étale sur l'axe, une goutte pend au bec
                s.pose("goutte", new Matrix4f().translate(c).scale(0.3F + 1.6F * dose, 0.16F, 0.3F + 1.6F * dose));
                float k = dose * 4 % 1;
                s.pose("goutte", new Matrix4f().translate(e.x, Mth.lerp(k, y - 0.4F, c.y), e.z).scale(0.35F + 0.25F * k));
            }
            Matrix4f m = Chantier.outil(e.x, y, e.z, 62, 58, 0, 0.75F);
            s.pose("burette_huile", m);
            Vector3f h = Chantier.lieu(m, 0, 11.4F, 3.4F);
            e.main(true, h.x, h.y, h.z);
        }
    }

    /** Une manivelle sur l'objet fini : on tourne, il démarre. */
    static final class Demarrer extends Gestes.Tourner {
        private float ronfle;

        Demarrer(Chantier e) {
            super(e, 6, 2.6F);
            e.former();
        }

        @Override
        Vector3f centre(int i) {
            float[] p = e.piece.point(1, 3);
            return new Vector3f(p[0], e.piece.hauteur(p[0], p[1]) + 0.1F, p[1]);
        }

        @Override
        String consigne() {
            return tient ? "Encore, il va démarrer" : "Garde le clic et tourne la manivelle en rond";
        }

        @Override
        String tropVite() {
            return "Trop vite, la manivelle saute";
        }

        @Override
        void mord(float force) {
            Vector3f c = centre();
            e.son(SoundEvents.CHAIN_STEP, 0.7F + 0.7F * fait, 0.35F);
            e.son(SoundEvents.PISTON_EXTEND, 1.5F + 0.4F * fait, 0.12F);
            if (e.hasard.nextInt(3) == 0) e.bouffee(c.x + 3, c.y, c.z - 1, 0x60706860, 10);
        }

        @Override
        void animer(float dt) {
            ronfle = Mth.lerp(Math.min(1, dt * 3), ronfle, e.faits() >= e.coups() ? 1 : allure * fait);
            if (e.faits() >= e.coups() && e.hasard.nextInt(3) == 0) {
                e.bouffee(e.hasard.nextInt(7) - 3, centre().y, 0, 0x70686058, 12);
                e.son(SoundEvents.PISTON_CONTRACT, 1.8F, 0.18F);
            }
        }

        @Override
        void scene(Scene3D s, float t) {
            float v = 0.16F * ronfle;
            e.dessinerPiece(new Matrix4f().translate(v * Mth.sin(t * 71), v * (0.5F + 0.5F * Mth.sin(t * 93)), v * Mth.cos(t * 83)));
            if (e.faits() >= e.coups()) return;
            Vector3f c = centre();
            Matrix4f m = new Matrix4f().translate(c).rotateY(-angle);
            s.pose("manivelle", m);
            Vector3f h = Chantier.lieu(m, 4.2F, 3.6F, 0);
            e.main(true, new Vector3f(h), new Vector3f(h.x + 10, h.y + 6, h.z + 19), 0);
            e.main(false, Math.max(-12, e.piece.plaque[0] + 1.5F), 2.4F, 3);
        }
    }
}
