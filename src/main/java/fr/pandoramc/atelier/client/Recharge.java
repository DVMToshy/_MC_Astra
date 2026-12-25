package fr.pandoramc.atelier.client;

import fr.pandoramc.atelier.Etapes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** La table à munitions : trois douilles à la fois, du nettoyage au sertissage, puis elles vont dans l'objet. Le calibre suit l'objet. */
final class Recharge {
    private static final float[] PUITS = {-7, 0, 7};
    private static final float BLOC = 1.4F, HAUT_AMORCE = 0.05F;

    private Recharge() {
    }

    /** Le calibre : nom des modèles, hauteur de la douille et de l'ogive enfoncée. */
    record Calibre(String nom, float haut, float enfonce, float taille) {
        static Calibre de(Chantier e) {
            return switch (Etapes.calibre(e.recette)) {
                case 2 -> new Calibre("chasse", 5.45F, 3.4F, 1);
                case 1 -> new Calibre("fusil", 6.2F, 0.9F, 1.1F);
                default -> new Calibre("pistolet", 3.4F, 0.7F, 1.25F);
            };
        }
    }

    /** Ce que toutes ces étapes partagent : le bloc de bois et ses trois douilles. */
    private static void bloc(Scene3D s) {
        s.pose("bloc_douilles", new Matrix4f());
    }

    private static Matrix4f puits(int i, Calibre c) {
        return new Matrix4f().translate(PUITS[i % 3], BLOC, 0).scale(c.taille);
    }

    private static float bouche(Calibre c) {
        return BLOC + c.haut * c.taille;
    }

    private static Scene3D.Pose douille(Scene3D s, Matrix4f ou, Calibre c) {
        return s.pose("douille_" + c.nom, ou);
    }

    private static void ogive(Scene3D s, Matrix4f douille, Calibre c, float leve) {
        s.pose("ogive_" + c.nom, new Matrix4f(douille).translate(0, c.haut - c.enfonce + leve, 0));
    }

    /** Une munition finie. */
    static void munition(Scene3D s, Matrix4f ou, Calibre c) {
        douille(s, ou, c);
        ogive(s, ou, c, 0);
        if (c.nom.equals("chasse")) s.pose("liquide", new Matrix4f(ou).translate(0, c.haut - 0.25F, 0).scale(1.12F, 0.2F, 1.12F)).teinte(0.5F, 0.08F, 0.06F);
    }

    /** L'écouvillon monte et descend dans la douille. */
    static final class Ecouvillonner extends Gestes.VaEtVient {
        private final Calibre c;

        Ecouvillonner(Chantier e) {
            super(e, 3.4F, 5);
            c = Calibre.de(e);
        }

        private int rang() {
            return Math.min(e.faits(), e.coups() - 1);
        }

        @Override
        float souris() {
            return e.z;
        }

        @Override
        Vector3f milieu() {
            return new Vector3f(PUITS[rang() % 3], bouche(c), 0);
        }

        @Override
        float[] vue() {
            return new float[] {PUITS[rang() % 3] * 0.5F, 3, 0, 0.78F};
        }

        @Override
        String consigne() {
            return "Garde le clic, monte et descends la souris pour brosser";
        }

        @Override
        String tropChaud() {
            return "Trop vite, la brosse accroche";
        }

        @Override
        void mord(float force) {
            Vector3f m = milieu();
            e.son(SoundEvents.BRUSH_GENERIC, 1.6F, 0.3F * force);
            e.eclats(m.x, m.y, m.z, 2, 0xB0302A24, 0.4F);
        }

        @Override
        void scene(Scene3D s, float t) {
            bloc(s);
            for (int i = 0; i < 3; i++) {
                float sale = i < e.faits() ? 0 : i == e.faits() ? 1 - fait : 1;
                douille(s, puits(i, c), c).teinte(1 - 0.55F * sale, 1 - 0.6F * sale, 1 - 0.55F * sale);
            }
            if (e.faits() >= e.coups()) return;
            Vector3f m = milieu();
            float y = m.y - (tient ? 1.4F : -0.8F) * c.taille + 1.3F * -place;
            Matrix4f o = new Matrix4f().translate(m.x, y, 0).rotateY(place * 1.5F).scale(c.nom.equals("fusil") ? 0.85F : 1.05F);
            s.pose("ecouvillon3", o);
            Vector3f h = Chantier.lieu(o, 0, 11, 0);
            e.main(true, new Vector3f(h.x + 0.3F, h.y, h.z + 0.4F), new Vector3f(h.x + 11, h.y + 2, h.z + 18), 0);
            e.main(false, m.x - 2.4F, BLOC + c.haut * 0.5F, 1.6F);
        }
    }

    /** Les douilles sont retournées : une amorce au milieu de chaque culot. */
    static final class Amorcer extends Gestes.Poser {
        private final Calibre c;

        Amorcer(Chantier e) {
            super(e, 15.5F, 3, 3.6F, 0.85F);
            c = Calibre.de(e);
        }

        private Matrix4f retournee(int i) {
            return new Matrix4f().translate(PUITS[i % 3], bouche(c) - 0.6F, 0).rotateX(Mth.PI).scale(c.taille);
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(PUITS[i % 3], bouche(c) - 0.6F, 0);
        }

        @Override
        String consigne() {
            return porte ? "Pose l'amorce au milieu du culot" : "Prends une amorce dans la coupelle";
        }

        @Override
        String aCote() {
            return "L'amorce roule à côté";
        }

        @Override
        void pose(Vector3f p) {
            e.son(SoundEvents.LEVER_CLICK, 1.9F, 0.5F);
        }

        private Matrix4f amorce(int i, float y) {
            return new Matrix4f().translate(PUITS[i % 3], bouche(c) - 0.6F + y, 0).scale(1.35F);
        }

        @Override
        void scene(Scene3D s, float t) {
            bloc(s);
            for (int i = 0; i < 3; i++) {
                douille(s, retournee(i), c);
                if (i < e.faits()) s.pose("amorce3", amorce(i, HAUT_AMORCE - 0.4F));
                else s.pose("liquide", new Matrix4f().translate(PUITS[i], bouche(c) - 0.6F, 0).scale(0.55F, 0.03F, 0.55F)).teinte(0.03F, 0.02F, 0.02F).relief(0);
            }
            s.pose("coupelle_amorces", new Matrix4f().translate(reserveX, 0, reserveZ));
            e.main(false, PUITS[Math.min(e.faits(), 2)] - 3, BLOC + c.haut * 0.5F, 1.8F);
            if (e.faits() >= e.coups()) return;
            float x = porte ? vx : e.x, z = porte ? vz : e.z, y = porte ? leve() : 1.6F;
            Matrix4f m = Chantier.outil(x, y + 0.3F, z, 62, 60, 0, 0.8F);
            if (porte) s.pose("amorce3", new Matrix4f().translate(x, y, z).scale(1.35F));
            s.pose("pince_fine", m);
            Vector3f h = Chantier.lieu(m, 0, 7.6F, 0);
            e.main(true, h.x, h.y, h.z);
        }
    }

    /** La mesure au-dessus de chaque bouche. */
    static final class Doser extends Gestes.Viser {
        private final Calibre c;

        Doser(Chantier e) {
            super(e, 0.42F, 1.2F);
            c = Calibre.de(e);
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(PUITS[i % 3], bouche(c), 0);
        }

        @Override
        float[] zone(int i) {
            return i == 1 ? new float[] {0.62F, 0.78F} : new float[] {0.54F, 0.72F};
        }

        @Override
        float[] vue() {
            return new float[] {cible().x * 0.5F, 3.2F, 0, 0.8F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand la dose est dans le vert" : "Mets le bec au-dessus de la douille et garde le clic";
        }

        @Override
        String aCote() {
            return "La poudre tombe sur la table";
        }

        @Override
        String tropPlein() {
            return "Trop de poudre, c'est dangereux";
        }

        @Override
        void tombe(float force) {
            if (e.hasard.nextInt(5) == 0) e.son(SoundEvents.SAND_STEP, 1.9F, 0.3F * force);
        }

        private void poudre(Scene3D s, int i, float k) {
            float r = (c.nom.equals("fusil") ? 0.56F : c.nom.equals("chasse") ? 1 : 0.76F) * c.taille;
            if (k > 0.01F) s.pose("tas", new Matrix4f().translate(PUITS[i % 3], BLOC + c.haut * c.taille * (0.5F + 0.42F * k), 0).scale(r / 1.1F, 0.25F, r / 1.1F)).teinte(0.16F, 0.15F, 0.14F);
        }

        @Override
        void scene(Scene3D s, float t) {
            bloc(s);
            for (int i = 0; i < 3; i++) {
                douille(s, puits(i, c), c);
                poudre(s, i, i < e.faits() ? 0.65F : i == e.faits() ? dose : 0);
            }
            if (e.faits() >= e.coups()) return;
            float y = bouche(c) + (tient ? 0.5F : 1.3F);
            if (coule > 0.05F) for (int i = 0; i < 12; i++) {
                float k = (t * 3 + i / 12F) % 1;
                s.pose("tas", new Matrix4f().translate(e.x + 0.16F * Mth.sin(i * 5 + t * 9), y - k * 1.7F, e.z + 0.16F * Mth.cos(i * 3)).scale(0.09F, 0.14F, 0.09F)).teinte(0.2F, 0.19F, 0.18F).sansOmbre();
            }
            Matrix4f m = new Matrix4f().translate(e.x, y, e.z).rotateY(0.7F).rotateX(0.03F * Mth.sin(t * 50) * coule).scale(0.85F);
            s.pose("mesure_poudre", m);
            Vector3f h = Chantier.lieu(m, 0, 5.8F, 6.6F);
            e.main(true, h.x, h.y, h.z);
            e.main(false, cible().x - 2.6F, BLOC + c.haut * 0.5F, 1.8F);
        }
    }

    /** Une ogive sur chaque douille. */
    static final class Ogiver extends Gestes.Poser {
        private final Calibre c;

        Ogiver(Chantier e) {
            super(e, 15.5F, 3, 3.6F, 0.9F);
            c = Calibre.de(e);
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(PUITS[i % 3], bouche(c), 0);
        }

        @Override
        String consigne() {
            return porte ? c.nom.equals("chasse") ? "Pose les plombs dans la cartouche" : "Pose l'ogive bien droite sur la douille" : "Prends-en une à droite";
        }

        @Override
        String aCote() {
            return "De travers, elle retombe";
        }

        @Override
        void pose(Vector3f p) {
            e.son(SoundEvents.CHAIN_PLACE, 1.6F, 0.5F);
        }

        @Override
        void scene(Scene3D s, float t) {
            bloc(s);
            for (int i = 0; i < 3; i++) {
                douille(s, puits(i, c), c);
                if (i < e.faits()) ogive(s, puits(i, c), c, 0.35F);
            }
            for (int i = e.faits() + 1; i < e.coups(); i++) s.pose("ogive_" + c.nom, new Matrix4f().translate(reserveX - 1.5F + 2.6F * (i - e.faits() - 1), 0, reserveZ + 3).scale(c.taille));
            e.main(false, PUITS[Math.min(e.faits(), 2)] - 2.6F, BLOC + c.haut * 0.5F, 1.8F);
            if (e.faits() >= e.coups()) return;
            float y = leve() - (porte ? (c.enfonce - 0.35F) * c.taille * (descend > 0 ? 1 - descend : 0) : 0);
            s.pose("ogive_" + c.nom, new Matrix4f().translate(vx, y, vz).scale(c.taille));
            if (porte) e.main(true, vx + 1.1F, y + 3 * c.taille, vz + 1);
            else e.main(true, e.x + 1, 4, e.z + 1.5F);
        }
    }

    /** La presse referme la douille sur l'ogive. */
    static final class Sertir extends Gestes.Levier {
        private final Calibre c;
        private float passe;

        Sertir(Chantier e) {
            super(e);
            c = Calibre.de(e);
        }

        @Override
        float[] zone(int i) {
            return new float[] {0.72F, 0.96F};
        }

        @Override
        String tropFort() {
            return "Trop fort, la douille plie";
        }

        @Override
        Vector3f centre() {
            return new Vector3f(0, 1.5F + c.haut * c.taille, 0);
        }

        @Override
        float[] vue() {
            return new float[] {1, 4, 0.6F, 0.9F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand la presse est dans le vert" : "Garde le clic et tire le levier vers le bas";
        }

        @Override
        void suivant() {
            passe = 1;
            e.son(SoundEvents.PISTON_EXTEND, 1.5F, 0.4F);
        }

        @Override
        void finir() {
            suivant();
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            passe = Math.max(0, passe - dt * 1.9F);
        }

        @Override
        void scene(Scene3D s, float t) {
            float f = Mth.clamp(force, 0, 1), haut = 1.5F + c.haut * c.taille;
            s.pose("presse_munitions", new Matrix4f());
            s.pose("presse_matrice", new Matrix4f().translate(0, Mth.lerp(f, haut + 3.4F, haut - 0.9F), 0));
            Matrix4f b = new Matrix4f().translate(3.6F, 12.8F, -1.6F).rotateX(-0.35F + f);
            s.pose("presse_bras", b);
            int faites = e.faits();
            for (int i = 0; i < e.coups(); i++) {
                Matrix4f pose;
                if (i == faites - 1 && passe > 0) {
                    float k = 1 - passe;
                    pose = new Matrix4f().translate(Mth.lerp(k, 0, 9), Mth.lerp(k, 1.5F, 0) + 2 * Mth.sin(k * Mth.PI), Mth.lerp(k, 0, 4.5F - 2.6F * i)).scale(c.taille);
                } else if (i < faites) pose = new Matrix4f().translate(9, 0, 4.5F - 2.6F * i).scale(c.taille);
                else if (i == faites) pose = new Matrix4f().translate(Mth.lerp(passe, 0, -9), 1.5F * (1 - passe), Mth.lerp(passe, 0, 3)).scale(c.taille);
                else pose = new Matrix4f().translate(-9, 0, 4.5F - 2.6F * (i - faites - 1)).scale(c.taille);
                douille(s, pose, c);
                ogive(s, pose, c, i < faites ? 0 : i == faites ? 0.35F * (1 - f) : 0.35F);
                if (i < faites && c.nom.equals("chasse")) s.pose("liquide", new Matrix4f(pose).translate(0, c.haut - 0.25F, 0).scale(1.12F, 0.2F, 1.12F)).teinte(0.5F, 0.08F, 0.06F);
            }
            Vector3f h = Chantier.lieu(b, 0, 4.9F, 9.6F);
            e.main(true, new Vector3f(h.x, h.y + 0.4F, h.z), new Vector3f(h.x + 7, h.y + 5, h.z + 20), 0);
            e.main(false, -6.4F, 1.8F, 3.2F);
        }
    }

    /** Les munitions vont une par une dans l'objet : chargeur, boîte… */
    static final class Ranger extends Gestes.Poser {
        private final Calibre c;
        private float entre;

        Ranger(Chantier e) {
            super(e, 15.5F, 2.5F, 3.6F, 1.6F);
            c = Calibre.de(e);
            e.former();
        }

        @Override
        Vector3f cible(int i) {
            float[] p = e.piece.point(i, e.coups());
            return new Vector3f(p[0], e.piece.hauteur(p[0], p[1]), p[1]);
        }

        @Override
        String consigne() {
            return porte ? "Range-la à sa place" : "Prends une munition à droite";
        }

        @Override
        String aCote() {
            return "Elle tombe à côté";
        }

        @Override
        void pose(Vector3f p) {
            entre = 1;
            e.son(SoundEvents.CHAIN_PLACE, 1.5F, 0.7F);
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            entre = Math.max(0, entre - dt * 2.4F);
        }

        private Matrix4f couchee(float x, float y, float z) {
            return new Matrix4f().translate(x, y + c.taille, z).rotateY(0.5F).rotateZ(-Mth.HALF_PI).scale(c.taille * 0.9F).translate(0, -c.haut * 0.6F, 0);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            if (entre > 0 && e.faits() > 0) {
                Vector3f p = cible(e.faits() - 1);
                munition(s, couchee(p.x, p.y - 2.4F * (1 - entre), p.z).scale(0.4F + 0.6F * entre), c);
            }
            for (int i = e.faits() + 1; i < e.coups(); i++) munition(s, couchee(reserveX - 0.5F, 0, reserveZ + 2.8F * (i - e.faits())), c);
            e.tenir(e.piece.plaque[0] + 2, 1.8F, 3);
            if (e.faits() >= e.coups()) return;
            float y = leve();
            munition(s, couchee(vx, y, vz), c);
            if (porte) e.main(true, vx + 1.2F, y + 2.6F, vz + 1.2F);
            else e.main(true, e.x + 1, 4, e.z + 1.5F);
        }
    }
}
