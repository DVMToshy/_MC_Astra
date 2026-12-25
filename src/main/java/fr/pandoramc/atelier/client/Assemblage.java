package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Assembler : redresser, percer, clouer, visser, boulonner, coller, attacher, coudre, et monter un vrai ingrédient sur la pièce. */
final class Assemblage {
    private Assemblage() {
    }

    /** Un point de fixation sur la pièce, à la hauteur de sa surface. */
    private static Vector3f place(Chantier e, int i, int n) {
        float[] p = e.piece.point(i, n);
        return new Vector3f(p[0], Math.max(0.2F, e.dessus(p[0], p[1])), p[1]);
    }

    /** La caméra se rapproche de ce point : {@code part} de son écart, un peu plus haut, à cette distance. */
    private static float[] vers(Vector3f c, float part, float plus, float loin) {
        return new float[] {c.x * part, c.y * 0.75F + plus, c.z * 0.7F, loin};
    }

    /** Un ingrédient tordu, aplati au marteau. */
    static final class Redresser extends Gestes.Frapper {
        private final Piece3D tole;
        private float tordu = 1;

        Redresser(Chantier e, String sujet) {
            super(e, 1);
            tole = e.objet(sujet, 17);
        }

        @Override
        float[] vue() {
            return new float[] {0, 0, 0, 1};
        }

        @Override
        Vector3f cible(int i) {
            float[] p = tole.point(i * 2 % 3, 3);
            return new Vector3f(p[0], tole.maille.max.y + 0.3F + 1.4F * tordu, p[1]);
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand l'élan est dans le vert" : "Vise la bosse, garde le clic pour lever le marteau";
        }

        @Override
        String aCote() {
            return "À côté de la bosse";
        }

        @Override
        String tropFort() {
            return "Trop fort, le métal se fend";
        }

        @Override
        float rayon() {
            return 1.7F;
        }

        @Override
        void touche(Vector3f c, float force) {
            e.son(SoundEvents.ANVIL_LAND, 1.6F, 0.25F);
            e.eclats(c.x, c.y, c.z, 9, 0xFFFFC870, 1);
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            tordu = Mth.lerp(Math.min(1, dt * 14), tordu, 1 - e.faits() / (float) e.coups());
        }

        @Override
        void scene(Scene3D s, float t) {
            Matrix4f ou = new Matrix4f().translate(0, 0.9F * tordu, 0).rotateZ(0.13F * tordu * Mth.sin(e.faits() * 2 + 1)).rotateX(0.10F * tordu);
            tole.objet(s, ou, null).matiere(0.35F, 0.4F);
            marteau(e, s, this);
            e.tenir(-9.5F, 1.8F, 2.8F);
        }
    }

    /** Le marteau qui se lève avec l'élan et retombe sur le point visé. */
    private static void marteau(Chantier e, Scene3D s, Gestes.Frapper f) {
        float y = f.chute > 0 || f.elan > 0 ? 0 : 0.8F, a = 78 * Math.min(1.05F, f.elan);
        // le poignet tourne autour du bout du manche, vers le joueur
        Matrix4f m = new Matrix4f().translate(f.tx, f.cible().y + y + 0.05F, f.tz).rotateY((float) Math.toRadians(22)).translate(0, 0, 9).rotateX((float) Math.toRadians(a)).translate(0, 3.2F * Math.min(1, f.elan), -9);
        s.pose("marteau", new Matrix4f(m).scale(0.78F));
        Vector3f main = Chantier.lieu(m, 0, 2.7F, 10.4F);
        e.main(true, new Vector3f(main), new Vector3f(main.x + 5, main.y + 3 + 7 * f.elan, main.z + 20), -10);
    }

    /** Planter les clous : deux bons coups pour chacun. */
    static final class Clouer extends Gestes.Frapper {
        Clouer(Chantier e) {
            super(e, 2);
        }

        private float sort(int i) {
            return 2.6F * (1 - enfonce(i)) + 0.12F;
        }

        @Override
        Vector3f cible(int i) {
            Vector3f p = place(e, i, e.coups());
            return p.add(0, sort(i) + 0.15F, 0);
        }

        @Override
        float[] vue() {
            return vers(place(e, Math.min(e.faits(), e.coups() - 1), e.coups()), 0.55F, 0.6F, 0.74F);
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand l'élan est dans le vert" : "Vise la tête du clou, garde le clic pour lever le marteau";
        }

        @Override
        String aCote() {
            return "Aïe, à côté du clou";
        }

        @Override
        String tropFort() {
            return "Trop fort, le clou se tord";
        }

        @Override
        void touche(Vector3f c, float force) {
            e.son(force < 0.45F ? SoundEvents.WOOD_STEP : SoundEvents.WOOD_HIT, 1.2F, 0.9F);
            e.eclats(c.x, c.y, c.z, 6, 0xFFFFD890, 0.8F);
        }

        @Override
        void finir() {
            for (int i = 0; i < e.coups(); i++) e.restes.add(new Chantier.Reste(Maille.de("clou"), new Matrix4f().translate(place(e, i, e.coups()).add(0, 0.1F, 0)).scale(0.7F), 0.4F));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            if (e.restes.isEmpty() || e.faits() < e.coups()) for (int i = 0; i < e.coups(); i++) {
                if (i > e.faits()) continue;
                s.pose("clou", new Matrix4f().translate(place(e, i, e.coups()).add(0, sort(i), 0)).rotateZ(i < e.faits() ? 0 : 0.05F * (1 - enfonce(i))).scale(0.7F));
            }
            Vector3f c = cible();
            marteau(e, s, this);
            // les doigts tiennent le clou tant qu'il branle
            boolean tenu = enfonce(Math.min(e.faits(), e.coups() - 1)) == 0 && e.faits() < e.coups();
            e.main(false, c.x - (tenu ? 2.6F : 7), c.y - 0.4F, c.z + (tenu ? 0.8F : 2.5F));
        }
    }

    /** Percer à la chignole : on tourne la manivelle. */
    static final class Percer extends Gestes.Tourner {
        Percer(Chantier e) {
            super(e, 4, 2.6F);
        }

        @Override
        Vector3f centre(int i) {
            return place(e, i, e.coups());
        }

        @Override
        float[] vue() {
            return vers(centre(), 0.5F, 2.2F, 0.86F);
        }

        @Override
        String consigne() {
            return tient ? "Tourne en rond, sans t'emballer" : "Garde le clic et tourne la manivelle en rond";
        }

        @Override
        String tropVite() {
            return "Trop vite, la mèche chauffe";
        }

        @Override
        void mord(float force) {
            Vector3f c = centre();
            e.son(SoundEvents.GRINDSTONE_USE, 1.5F, 0.08F);
            e.eclats(c.x, c.y, c.z, 3, e.matiere.equals("bois") ? 0xF0E2BE84 : 0xFFD8D8D0, 0.7F);
        }

        @Override
        void finir() {
            for (int i = 0; i < e.coups(); i++) e.restes.add(new Chantier.Reste(Maille.de("trou"), new Matrix4f().translate(centre(i).add(0, 0.03F, 0)), 0));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            for (int i = 0; i < Math.min(e.faits(), e.coups()); i++) s.pose("trou", new Matrix4f().translate(centre(i).add(0, 0.03F, 0)));
            Vector3f c = centre();
            chignole(e, s, c.x, c.y + (tient ? 0 : 0.7F) - 1.1F * Math.min(1, fait), c.z, cumul * 1.5F);
        }
    }

    static void chignole(Chantier e, Scene3D s, float x, float y, float z, float tour) {
        Matrix4f m = new Matrix4f().translate(x, y, z).rotateX(0.10F).scale(0.62F);
        s.pose("meche", new Matrix4f(m).rotateY(-tour * 3));
        s.pose("chignole", m);
        Matrix4f r = new Matrix4f(m).translate(1.6F, 12.3F, 0).rotateY((float) Math.toRadians(90)).rotateZ(-tour);
        s.pose("roue", r);
        Vector3f h = Chantier.lieu(m, 0, 20, 0), v = Chantier.lieu(r, 0, 4.4F, 3);
        e.main(false, new Vector3f(h), new Vector3f(h.x - 11, h.y + 4, h.z + 17), 0);
        e.main(true, new Vector3f(v), new Vector3f(v.x + 12, h.y - 1, h.z + 17), 0);
    }

    /** Visser : on tourne dans le sens des aiguilles d'une montre. */
    static final class Visser extends Gestes.Tourner {
        Visser(Chantier e) {
            super(e, 2.6F, 2.2F);
        }

        @Override
        int sens() {
            return 1;
        }

        @Override
        Vector3f centre(int i) {
            return place(e, i, e.coups());
        }

        @Override
        float[] vue() {
            return vers(centre(), 0.6F, 1, 0.74F);
        }

        @Override
        String consigne() {
            return tient ? "Tourne vers la droite, sans forcer" : "Garde le clic et tourne vers la droite";
        }

        @Override
        String tropVite() {
            return "Trop vite, le tournevis dérape";
        }

        @Override
        void mord(float force) {
            e.son(SoundEvents.CHAIN_STEP, 1.6F, 0.35F);
        }

        @Override
        void finir() {
            for (int i = 0; i < e.coups(); i++) e.restes.add(new Chantier.Reste(Maille.de("vis"), new Matrix4f().translate(centre(i).add(0, -0.25F, 0)).rotateY(i).scale(0.55F), 0.4F));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            for (int i = 0; i < Math.min(e.faits(), e.coups()); i++) s.pose("vis", new Matrix4f().translate(centre(i).add(0, -0.25F, 0)).rotateY(i).scale(0.55F));
            if (e.faits() >= e.coups()) return;
            Vector3f c = centre();
            float sort = 1.9F * (1 - fait) - 0.25F;
            Matrix4f v = new Matrix4f().translate(c.x, c.y + sort, c.z).rotateX(0.16F * (1 - fait)).rotateY(-cumul);
            s.pose("vis", new Matrix4f(v).scale(0.55F));
            Matrix4f m = new Matrix4f(v).translate(0, 0.55F + (tient ? 0 : 0.5F), 0).scale(0.62F);
            s.pose("tournevis", m);
            Vector3f h = Chantier.lieu(m, 0, 15, 0);
            e.main(true, new Vector3f(h), new Vector3f(h.x + 12, h.y + 2.5F, h.z + 15), (float) Math.toDegrees(0.5F * Mth.sin(cumul)));
            e.main(false, c.x - 6.5F, c.y + 1.2F, c.z + 2);
        }
    }

    /** Serrer les boulons à la clé : la clé suit la main. */
    static final class Boulonner extends Gestes.Tourner {
        Boulonner(Chantier e) {
            super(e, 1.6F, 1.5F);
        }

        @Override
        int sens() {
            return 1;
        }

        @Override
        Vector3f centre(int i) {
            return place(e, i, e.coups());
        }

        @Override
        float[] vue() {
            return vers(centre(), 0.5F, 0.5F, 0.82F);
        }

        @Override
        String consigne() {
            return tient ? "Tourne la clé vers la droite" : "Prends le manche : garde le clic et tourne vers la droite";
        }

        @Override
        String tropVite() {
            return "Trop fort, la clé glisse";
        }

        @Override
        void mord(float force) {
            e.son(SoundEvents.CHAIN_STEP, 0.9F, 0.4F);
        }

        @Override
        void finir() {
            for (int i = 0; i < e.coups(); i++) e.restes.add(new Chantier.Reste(Maille.de("boulon"), new Matrix4f().translate(centre(i)).rotateY(i).scale(0.55F), 0.4F));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            for (int i = 0; i < Math.min(e.faits(), e.coups()); i++) s.pose("boulon", new Matrix4f().translate(centre(i)).rotateY(i).scale(0.55F));
            if (e.faits() >= e.coups()) return;
            Vector3f c = centre();
            float sort = 0.8F * (1 - fait);
            Matrix4f b = new Matrix4f().translate(c.x, c.y + sort, c.z).rotateY(-angle);
            s.pose("boulon", new Matrix4f(b).scale(0.55F));
            // le manche pointe vers la souris
            Matrix4f m = new Matrix4f().translate(c.x, c.y + sort + (tient ? 0.35F : 1), c.z).rotateY(-angle - Mth.HALF_PI).rotateX((float) Math.toRadians(86)).scale(0.6F);
            s.pose("cle", m);
            Vector3f h = Chantier.lieu(m, 0, 15, 0.6F);
            e.main(true, new Vector3f(h.x, h.y + 0.4F, h.z), new Vector3f(h.x * 0.6F + 9, h.y + 8, h.z + 18), 0);
            e.main(false, c.x - 7.5F, c.y + 1.2F, Math.max(2, c.z + 2.5F));
        }
    }

    /** Un cordon de colle d'un bout à l'autre, puis on presse. */
    static final class Coller extends Gestes.Suivre {
        private final Maille colle = new Maille(Chantier.image("blanc"), false, true);

        Coller(Chantier e) {
            super(e, 0.95F, 13);
        }

        @Override
        List<float[]> trace(int i) {
            List<float[]> l = new ArrayList<>();
            for (int k = 0; k <= 40; k++) {
                float[] p = e.piece.point(k, 41);
                l.add(new float[] {p[0] * 0.92F, p[1] + 0.7F * Mth.sin(k * 0.55F)});
            }
            return l;
        }

        @Override
        float hauteur() {
            return e.dessus(0, e.piece.point(20, 41)[1]);
        }

        @Override
        String consigne() {
            return tient ? "Suis la ligne en appuyant doucement" : "Pose le bec sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "La colle coule à côté";
        }

        @Override
        String tropVite() {
            return "Trop vite, le cordon se casse";
        }

        @Override
        void mord(float x, float z) {
            e.son(SoundEvents.HONEY_BLOCK_STEP, 1.5F, 0.3F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            float y = hauteur();
            ligne(s, y + 0.06F, 0.18F, new float[] {0.98F, 0.94F, 0.82F}, null);
            List<Vector3f> l = new ArrayList<>();
            for (float d = 0; d <= fait; d += 0.4F) {
                float[] p = point(d);
                l.add(new Vector3f(p[0], Math.max(y * 0.6F, e.dessus(p[0], p[1])) + 0.06F, p[1]));
            }
            s.pose(colle.tube(l, 0.34F, 1), new Matrix4f()).teinte(0.93F, 0.88F, 0.72F).matiere(0.8F, 0).relief(0);
            float[] p = point(fait);
            float x = tient ? p[0] : e.x, z = tient ? p[1] : e.z;
            Matrix4f m = Chantier.outil(x, Math.max(y * 0.6F, e.dessus(x, z)) + (tient ? 0.35F : 1.6F), z, 58, 52, 0, 0.72F);
            s.pose("colle", m);
            Vector3f main = Chantier.lieu(m, 0, 9, 0);
            e.main(true, main.x, main.y, main.z);
        }
    }

    /** Une corde ou du ruban adhésif serré autour de la pièce, tour après tour. */
    static final class Enrouler extends Gestes.Tourner {
        private final boolean ruban;
        private final Maille lien;

        Enrouler(Chantier e, boolean ruban) {
            super(e, 4, 2.4F);
            this.ruban = ruban;
            lien = new Maille(Chantier.image(ruban ? "ruban" : "corde"), false, true);
        }

        @Override
        Vector3f centre(int i) {
            return place(e, i + (e.coups() < 3 ? 1 : 0), e.coups() + (e.coups() < 3 ? 2 : 0));
        }

        @Override
        float[] vue() {
            return vers(centre(), 0.6F, 0.8F, 0.76F);
        }

        @Override
        String consigne() {
            return tient ? "Tourne autour en gardant le lien tendu" : ruban ? "Garde le clic et fais tourner le rouleau autour" : "Garde le clic et enroule la corde";
        }

        @Override
        String tropVite() {
            return ruban ? "Trop vite, le ruban se déchire" : "Trop vite, la corde saute";
        }

        @Override
        void mord(float force) {
            e.son(ruban ? SoundEvents.WOOL_BREAK : SoundEvents.LEASH_KNOT_PLACE, 1.4F, 0.3F);
        }

        /** Le lien enroulé autour de la pièce au point {@code i} ; il finit à l'angle {@code fin} si on le tient encore. */
        private List<Vector3f> tours(int i, float tours) {
            Vector3f c = centre(i);
            float large = 0.5F;
            for (float[] p : e.piece.contour) if (Math.abs(p[0] - c.x) < 0.6F) large = Math.max(large, Math.abs(p[1] - c.z) + 0.15F);
            float h = c.y / 2 + 0.1F, r = ruban ? 0.07F : 0.2F;
            List<Vector3f> l = new ArrayList<>();
            int n = Math.max(2, (int) (tours * 22));
            for (int k = 0; k <= n; k++) {
                float a = k / 22F * Mth.TWO_PI, u = k / 22F;
                // au quatrième tour, on repasse par-dessus
                float pas = ruban ? 0.18F * Mth.sin(u * 1.7F) : (u - 2) * 2.1F * r, co = Mth.cos(a), si = Mth.sin(a);
                l.add(new Vector3f(c.x + pas, Math.max(0.1F, h + (h + r) * (float) (Math.signum(co) * Math.pow(Math.abs(co), 0.6))), c.z + (large + r) * (float) (Math.signum(si) * Math.pow(Math.abs(si), 0.8))));
            }
            return l;
        }

        private Maille serre(Maille m, List<Vector3f> l) {
            if (!ruban) return m.tube(l, 0.22F, 0.5F);
            m.vider();
            for (int k = 1; k < l.size(); k++) {
                Vector3f a = l.get(k - 1), b = l.get(k), d = new Vector3f(b).sub(a), n = new Vector3f(1, 0, 0).cross(d).normalize();
                if (!Float.isFinite(n.x)) continue;
                m.face(new Vector3f(a).add(-1, 0, 0), new Vector3f(b).add(-1, 0, 0), new Vector3f(b).add(1, 0, 0), new Vector3f(a).add(1, 0, 0), n, new float[] {k * 0.1F, 0, k * 0.1F + 0.1F, 1});
            }
            return m;
        }

        @Override
        void suivant() {
            garder(e.faits() - 1);
            super.suivant();
        }

        @Override
        void finir() {
            garder(e.coups() - 1);
        }

        private void garder(int i) {
            e.restes.add(new Chantier.Reste(serre(new Maille(Chantier.image(ruban ? "ruban" : "corde"), false, false), tours(i, 4)), new Matrix4f(), ruban ? 0.45F : 0.05F));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            if (e.faits() >= e.coups()) return;
            List<Vector3f> l = tours(e.faits(), Math.max(0.1F, 4 * fait));
            Vector3f bout = l.get(l.size() - 1), c = centre();
            float r = 4.6F, mx = c.x + r * 0.35F * Mth.cos(angle), my = c.y + 1.6F + 1.5F * (1 - Mth.sin(angle)), mz = c.z + r * Mth.sin(angle) + 1;
            l.add(new Vector3f(bout).lerp(new Vector3f(mx, my, mz), 0.5F).sub(0, 0.3F, 0));
            l.add(new Vector3f(mx, my, mz));
            s.pose(serre(lien, l), new Matrix4f()).matiere(ruban ? 0.45F : 0.05F, 0);
            if (ruban) s.pose("rouleau", new Matrix4f().translate(mx, my, mz + 0.6F).rotateZ(-cumul).rotateX((float) Math.toRadians(90)).scale(0.6F));
            e.main(true, mx + 0.6F, my + 0.2F, mz + 1);
            e.main(false, c.x - 7, c.y + 1.2F, c.z + 2.2F);
        }
    }

    /** Coudre à la main : l'aiguille passe dans chaque trou, le fil suit. */
    static final class Coudre extends Tache {
        private static final int POINTS = 4;
        private final Maille fil = new Maille(Chantier.image("fil"), false, true);
        private int passe;
        private float pique;

        Coudre(Chantier e) {
            super(e);
        }

        /** Le trou numéro {@code i}, en zigzag de part et d'autre de la couture. */
        private Vector3f trou(int i) {
            int n = e.coups() * POINTS;
            float[] p = e.piece.point(i, n);
            float z = p[1] + (i % 2 == 0 ? -0.75F : 0.75F);
            // pas de trou hors du tissu, dans une encoche ou une partie étroite
            if (!e.piece.dedans(p[0], z)) z = p[1] + (i % 2 == 0 ? -0.2F : 0.2F);
            if (!e.piece.dedans(p[0], z)) z = e.piece.pres(p[0], z);
            return new Vector3f(p[0], Math.max(0.15F, e.dessus(p[0], z)) + 0.05F, z);
        }

        private int fait() {
            return e.faits() * POINTS + (e.faits() < e.coups() ? passe : 0);
        }

        @Override
        float hauteur() {
            return trou(Math.min(fait(), e.coups() * POINTS - 1)).y;
        }

        @Override
        float[] vue() {
            return vers(trou(Math.min(fait(), e.coups() * POINTS - 1)), 0.6F, 0.4F, 0.66F);
        }

        @Override
        String consigne() {
            return "Pique l'aiguille au centre du cercle, trou après trou";
        }

        @Override
        void presser() {
            Vector3f c = trou(fait());
            float d = (float) Math.hypot(e.x - c.x, e.z - c.z);
            if (d > 4) return;
            pique = 1;
            if (d > 0.62F) {
                rate("Aïe, à côté du trou");
                return;
            }
            e.son(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.5F, 0.5F);
            if (++passe >= POINTS) {
                passe = 0;
                e.reussi(c.x, c.y, c.z);
            }
        }

        @Override
        void animer(float dt) {
            pique = Math.max(0, pique - dt * 5);
        }

        @Override
        void finir() {
            List<Vector3f> l = new ArrayList<>();
            for (int i = 0; i < e.coups() * POINTS; i++) l.add(trou(i));
            e.restes.add(new Chantier.Reste(new Maille(Chantier.image("fil"), false, false).tube(l, 0.11F, 1), new Matrix4f(), 0.1F));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            int n = fait();
            for (int i = n; i < e.coups() * POINTS; i++) s.pose("trou", new Matrix4f().translate(trou(i)).scale(0.45F));
            if (n >= e.coups() * POINTS) return;
            float y = hauteur() + 0.5F - 1.3F * pique;
            Matrix4f m = Chantier.outil(e.x, y, e.z, 60, 62, 0, 0.62F);
            s.pose("aiguille", m);
            List<Vector3f> l = new ArrayList<>();
            for (int i = 0; i < n; i++) l.add(trou(i));
            Vector3f chas = Chantier.lieu(m, 0, 10.4F, 0);
            if (n > 0) {
                // le fil pend entre le dernier trou et l'aiguille
                Vector3f a = l.get(n - 1);
                for (int k = 1; k <= 10; k++) l.add(new Vector3f(a).lerp(chas, k / 10F).sub(0, 2.2F * Mth.sin(k / 10F * Mth.PI) * (1 - 0.6F * pique), 0));
                for (Vector3f v : l) v.y = Math.max(0.1F, v.y);
            } else {
                l.add(chas);
                l.add(new Vector3f(chas).add(2, -1, 3));
                l.add(new Vector3f(chas).add(5, -2.4F, 9));
            }
            s.pose(fil.tube(l, 0.11F, 1), new Matrix4f()).matiere(0.1F, 0);
            Vector3f main = Chantier.lieu(m, 0, 7.2F, 0);
            e.main(true, main.x + 0.7F, main.y + 0.4F, main.z + 0.7F);
            e.main(false, e.x - 7, hauteur() + 1.2F, 2.8F);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            Vector3f c = trou(Math.min(fait(), e.coups() * POINTS - 1));
            boolean bon = Math.hypot(e.x - c.x, e.z - c.z) <= 0.62F;
            e.halo(g, c.x, c.y, c.z, 1.6F, bon ? Geste.VERT : 0xFFE8C0, bon ? 0.8F : 0.4F);
            e.cercle(g, c.x, c.y, c.z, 0.62F + (bon ? 0 : 0.15F * Gestes.bat(t)), 1.8F, bon ? Geste.VERT : Geste.CRAIE, 1);
        }
    }

    /** Le vrai ingrédient, pris à côté et mis à sa place : cette partie de l'objet prend ses couleurs. */
    static final class Monter extends Gestes.Poser {
        private final Piece3D ingredient;
        private final int rang, total;
        private float entre;

        Monter(Chantier e, String sujet) {
            super(e, 15.5F, 3.5F, 3.6F, 1.5F);
            ingredient = e.objet(sujet, 8);
            int[] r = e.montage();
            rang = r[0];
            total = r[1];
            e.etat = Chantier.FORME;
        }

        @Override
        Vector3f cible(int i) {
            // chaque ingrédient à un autre endroit de l'objet
            return place(e, (rang + i) * 2 % Math.max(1, total | 1), Math.max(1, total | 1));
        }

        @Override
        String consigne() {
            return porte ? "Pose-la juste sur le cercle" : "Prends la pièce posée à droite";
        }

        @Override
        String aCote() {
            return "Elle ne va pas là";
        }

        @Override
        void pose(Vector3f c) {
            entre = 1;
            e.son(SoundEvents.CHAIN_PLACE, 1.1F, 0.8F);
            e.eclats(c.x, c.y, c.z, 6, 0xFFE8DCC0, 0.7F);
            e.piece.travailler(c.x, c.z, 16F / total + 2, 1);
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            entre = Math.max(0, entre - dt * 2.2F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            if (entre > 0) {
                // elle s'enfonce dans l'objet
                Vector3f c = e.faits() > 0 ? cible(e.faits() - 1) : cible();
                float k = Gestes.doux(entre);
                ingredient.objet(s, new Matrix4f().translate(c.x, c.y - 0.6F * (1 - k), c.z).scale(0.35F + 0.65F * k), null).lueur(1, 0.8F, 0.45F, 0.5F * (1 - k));
            }
            if (e.faits() >= e.coups()) return;
            float y = leve();
            ingredient.objet(s, new Matrix4f().translate(vx, y, vz).rotateY(porte ? 0 : 0.4F), null);
            if (porte) e.main(true, vx + 1.6F, y + ingredient.maille.max.y * 0.6F + 0.8F, vz + 1.8F);
            else e.main(true, e.x + 1, 3.6F, e.z + 1.5F);
        }
    }
}
