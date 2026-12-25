package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** L'établi d'électronique : dénuder les fils, garnir la carte, souder, brancher, puis mesurer au multimètre. */
final class Circuit {
    private static final float[][] COULEURS = {{0.80F, 0.13F, 0.09F}, {0.13F, 0.30F, 0.72F}, {0.92F, 0.74F, 0.16F}};
    private static final float K = 1.3F, CARTE = 0.42F;
    private static final String[] PIECES = {"resistance", "puce", "condensateur"};
    private static final float[][] PLACES = {{-5, -1.4F}, {0, 1.2F}, {5.2F, -1.2F}}, PATTES = {{-6.6F, -1.4F}, {1.88F, 0}, {6.6F, -1.2F}};

    private Circuit() {
    }

    private static Maille gaine() {
        return new Maille(Chantier.image("blanc"), false, true);
    }

    private static Scene3D.Pose cable(Scene3D s, Maille m, List<Vector3f> l, int couleur) {
        float[] c = COULEURS[couleur % 3];
        return s.pose(m.tube(l, 0.32F, 1), new Matrix4f()).teinte(c[0], c[1], c[2]).matiere(0.6F, 0).relief(0);
    }

    private static void cuivre(Scene3D s, Maille m, List<Vector3f> l) {
        s.pose(m.tube(l, 0.17F, 1), new Matrix4f()).teinte(0.95F, 0.50F, 0.25F).matiere(0.65F, 0.8F).relief(0);
    }

    /** La pince coupe la gaine et la fait glisser jusqu'au bout du fil. */
    static final class Denuder extends Gestes.Suivre {
        private static final float COUPE = 0.5F, BOUT = 7.5F, Y = 0.34F;
        private final Maille[] m = new Maille[9];

        Denuder(Chantier e) {
            super(e, 1, 13);
            for (int i = 0; i < m.length; i++) m[i] = gaine();
        }

        private static float z(int i, float x) {
            return -3.6F + 3.6F * i + (0.7F * Mth.sin(x * 0.28F + i * 1.7F)) * Mth.clamp((6 - x) / 6, 0, 1);
        }

        @Override
        List<float[]> trace(int i) {
            List<float[]> l = new ArrayList<>();
            for (float x = COUPE; x <= BOUT; x += 0.5F) l.add(new float[] {x, z(i, x)});
            return l;
        }

        @Override
        float hauteur() {
            return Y;
        }

        @Override
        float[] vue() {
            return new float[] {0, 0.3F, 0, 0.82F};
        }

        @Override
        String consigne() {
            return tient ? "Tire la gaine jusqu'au bout du fil" : "Serre la pince sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "La pince a glissé";
        }

        @Override
        String tropVite() {
            return "Trop vite, le cuivre casse";
        }

        @Override
        void mord(float x, float z) {
            e.son(SoundEvents.WOOL_BREAK, 1.8F, 0.35F);
        }

        private static List<Vector3f> fil(int i, float de, float a, float plus) {
            List<Vector3f> l = new ArrayList<>();
            int n = Math.max(2, Mth.ceil((a - de) / 0.6F));
            for (int k = 0; k <= n; k++) {
                float x = Mth.lerp(k / (float) n, de, a);
                l.add(new Vector3f(x + plus, Y, z(i, x + plus)));
            }
            return l;
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("domino", new Matrix4f().translate(-13.5F, 0, 0).scale(1, 1, 1.15F));
            for (int i = 0; i < 3; i++) {
                cable(s, m[i * 3], fil(i, -12.5F, COUPE, 0), i);
                cuivre(s, m[i * 3 + 1], fil(i, COUPE - 0.3F, BOUT, 0));
                float part = i < e.faits() ? 99 : i == e.faits() ? fait : 0;
                if (part < 90) cable(s, m[i * 3 + 2], fil(i, COUPE + 0.06F, BOUT + 0.3F, part), i);
            }
            if (e.faits() >= e.coups()) return;
            float[] p = point(fait);
            float x = tient ? p[0] : e.x, z = tient ? p[1] : e.z, ouvre = tient ? 1 : 9;
            Matrix4f o = Chantier.outil(x, Y + (tient ? 0.1F : 1.6F), z, 64, 74, 90, 0.8F);
            for (int i = -1; i <= 1; i += 2) s.pose(i < 0 ? "pince_denuder_b" : "pince_denuder_a", new Matrix4f(o).translate(0, 3.4F, 0).rotateZ((float) Math.toRadians(i * -ouvre)).translate(0, -3.4F, 0));
            Vector3f h = Chantier.lieu(o, 0, 10.5F, 0);
            e.main(true, h.x, h.y, h.z);
            e.main(false, Math.min(-3, x - 5), 1.3F, z(e.faits(), x) + 1.6F);
        }
    }

    /** La carte garnie de ses {@code n} premières pièces. */
    private static void carte(Scene3D s, int n) {
        s.pose("carte", new Matrix4f().scale(K));
        for (int i = 0; i < Math.min(n, 3); i++) s.pose(PIECES[i], new Matrix4f().translate(PLACES[i][0] * K, CARTE, PLACES[i][1] * K).scale(K));
    }

    /** Chaque pièce sur son dessin blanc. */
    static final class Garnir extends Gestes.Poser {
        Garnir(Chantier e) {
            super(e, 15.5F, 3, 3.4F, 0.95F);
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(PLACES[i % 3][0] * K, CARTE, PLACES[i % 3][1] * K);
        }

        @Override
        float[] vue() {
            return new float[] {2.5F, 0.3F, 0, 0.84F};
        }

        @Override
        String consigne() {
            return porte ? "Pose la pièce sur son dessin blanc" : "Prends la pièce posée à droite";
        }

        @Override
        String aCote() {
            return "Les pattes ne rentrent pas";
        }

        @Override
        void pose(Vector3f c) {
            e.son(SoundEvents.LEVER_CLICK, 1.9F, 0.5F);
        }

        @Override
        void scene(Scene3D s, float t) {
            carte(s, e.faits());
            e.tenir(-10.5F, 1.4F, 3);
            if (e.faits() >= e.coups()) return;
            // les suivantes attendent dans la coupelle
            for (int i = e.faits() + 1; i < e.coups(); i++) s.pose(PIECES[i % 3], new Matrix4f().translate(14 + 3 * (i - e.faits()), 0, 7.5F).rotateY(i).scale(K));
            float y = leve();
            s.pose(PIECES[e.faits() % 3], new Matrix4f().translate(vx, y, vz).rotateY(porte ? 0 : 0.5F).scale(K));
            if (porte) e.main(true, vx + 1.5F, y + 3.1F, vz + 1.2F);
            else e.main(true, e.x + 1, 3.8F, e.z + 1.5F);
        }
    }

    /** Le fer d'une main, l'étain de l'autre : juste assez chaud, juste assez longtemps. */
    static final class Souder extends Gestes.Viser {
        private final Maille etain = gaine();

        Souder(Chantier e) {
            super(e, 0.58F, 0.9F);
        }

        @Override
        Vector3f cible(int i) {
            return new Vector3f(PATTES[i % 3][0] * K, CARTE + 0.05F, PATTES[i % 3][1] * K);
        }

        @Override
        float[] vue() {
            Vector3f c = cible();
            return new float[] {c.x * 0.6F, 0.3F, c.z * 0.5F, 0.66F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand l'étain brille, dans le vert" : "Pose le fer sur la patte et garde le clic";
        }

        @Override
        String aCote() {
            return "La panne est à côté";
        }

        @Override
        String tropPlein() {
            return "Trop chaud, la carte brûle";
        }

        @Override
        void tombe(float force) {
            Vector3f c = cible();
            if (e.hasard.nextInt(3) == 0) e.bouffee(c.x, c.y + 0.4F, c.z, 0x66E0E4E8, 7);
            if (e.hasard.nextInt(12) == 0) e.son(SoundEvents.LAVA_EXTINGUISH, 1.9F, 0.10F);
        }

        @Override
        void scene(Scene3D s, float t) {
            carte(s, 3);
            for (int i = 0; i < Math.min(e.faits(), e.coups()); i++) s.pose("soudure", new Matrix4f().translate(cible(i)));
            s.pose("bobine_etain", new Matrix4f().translate(-14.5F, 0, 2));
            s.pose("fer_support", new Matrix4f().translate(15, 0, -4));
            if (e.faits() >= e.coups()) return;
            Vector3f c = cible();
            float y = c.y + (tient ? 0.2F : 1.4F), chaud = tient ? Math.min(1, dose * 1.6F) : 0;
            if (dose > 0) s.pose("soudure", new Matrix4f().translate(c).scale(0.25F + 0.85F * Math.min(1, dose))).lueur(1, 0.62F, 0.30F, 0.35F * chaud);
            Matrix4f m = Chantier.outil(e.x, y, e.z, 62, 58, 0, 0.8F);
            s.pose("fer_souder", m);
            Vector3f h = Chantier.lieu(m, 0, 11.6F, 0);
            e.main(true, h.x, h.y, h.z);
            // le fil d'étain vient de la bobine et fond contre la panne
            Vector3f g = new Vector3f(e.x - 4.2F, y + 1.7F, e.z + 0.6F);
            List<Vector3f> l = new ArrayList<>(List.of(new Vector3f(-13, 1.2F, 2.6F), new Vector3f(-11.4F, 1.4F, 4), new Vector3f(g.x - 1.4F, g.y + 0.2F, g.z + 0.8F), g, new Vector3f(e.x - 0.25F, y + 0.1F, e.z)));
            s.pose(etain.tube(l, 0.13F, 1), new Matrix4f()).teinte(0.82F, 0.85F, 0.88F).matiere(0.7F, 0.7F).relief(0);
            e.main(false, g.x - 0.8F, g.y + 0.5F, g.z + 0.7F);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            super.reperes(g, t);
            Vector3f c = cible();
            if (tient) e.halo(g, c.x, c.y, c.z, 1.2F + 1.6F * dose, 0xFFB060, 0.7F * dose);
        }
    }

    /** Un fil tiré du bornier jusqu'à l'objet, sans croiser les autres. */
    static final class Cabler extends Gestes.Suivre {
        private final Maille fil = gaine(), bout = gaine();

        Cabler(Chantier e) {
            super(e, 1.05F, 17);
            if (e.etat != Chantier.FORME) e.etat = Chantier.FORME;
        }

        private static float borne(int i) {
            return -3.8F + 2.53F * i;
        }

        @Override
        List<float[]> trace(int i) {
            float[] b = e.piece.point(i, e.coups());
            List<float[]> l = new ArrayList<>();
            float x0 = -13.4F, z0 = borne(i), z1 = b[1];
            for (int k = 0; k <= 30; k++) {
                float u = k / 30F, d = Gestes.doux(u);
                l.add(new float[] {Mth.lerp(u, x0, b[0]), Mth.lerp(d, z0, z1) + 2.4F * (i - 1) * Mth.sin(u * Mth.PI)});
            }
            return l;
        }

        private float y(float x, float z) {
            return Math.max(0.36F, e.dessus(x, z) + 0.3F);
        }

        @Override
        float hauteur() {
            float[] p = point(fait);
            return y(p[0], p[1]);
        }

        @Override
        float[] vue() {
            return new float[] {-2, 0.8F, 0, 0.9F};
        }

        @Override
        String consigne() {
            return tient ? "Tire le fil jusqu'à sa borne" : "Prends le bout du fil et garde le clic";
        }

        @Override
        String dehors() {
            return "Le fil s'emmêle";
        }

        @Override
        String tropVite() {
            return "Trop vite, le fil s'arrache";
        }

        @Override
        void mord(float x, float z) {
            e.son(SoundEvents.WOOL_STEP, 1.7F, 0.25F);
        }

        private List<Vector3f> tire(float a) {
            List<Vector3f> l = new ArrayList<>();
            for (float d = 0; d <= a; d += 0.5F) l.add(lieu(d));
            l.add(lieu(a));
            // le fil est raide : il ne suit pas chaque creux
            for (int k = 0; k < 3; k++) for (int i = 1; i < l.size() - 1; i++) l.get(i).y = Math.max(l.get(i).y, (l.get(i - 1).y + l.get(i + 1).y) / 2);
            return l;
        }

        private Vector3f lieu(float d) {
            float[] p = point(d);
            return new Vector3f(p[0], y(p[0], p[1]), p[1]);
        }

        @Override
        void suivant() {
            garder(e.faits() - 1);
            super.suivant();
        }

        @Override
        void finir() {
            garder(e.coups() - 1);
            for (int i = 0; i < e.coups(); i++) {
                float[] p = e.piece.point(i, e.coups());
                e.restes.add(new Chantier.Reste(Maille.de("soudure"), new Matrix4f().translate(p[0], e.dessus(p[0], p[1]), p[1]).scale(0.9F), 0.5F));
            }
        }

        private void garder(int i) {
            Maille m = new Maille(Chantier.image("blanc"), false, false).tube(tire(total()), 0.32F, 1);
            e.restes.add(new Chantier.Reste(m, new Matrix4f(), 0.6F, COULEURS[i % 3]));
            e.son(SoundEvents.COMPARATOR_CLICK, 1.4F, 0.5F);
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            s.pose("domino", new Matrix4f().translate(-15, 0, 0).scale(1, 1, 1.15F));
            if (e.faits() >= e.coups()) return;
            float[] c = COULEURS[e.faits() % 3];
            ligne(s, hauteur() + 0.04F, 0.16F, new float[] {0.4F + 0.6F * c[0], 0.4F + 0.6F * c[1], 0.4F + 0.6F * c[2]}, null);
            List<Vector3f> l = tire(Math.max(0.6F, fait));
            Vector3f f = new Vector3f(l.get(l.size() - 1));
            cable(s, fil, l, e.faits());
            Vector3f d = new Vector3f(f).sub(l.get(l.size() - 2)).normalize();
            cuivre(s, bout, List.of(new Vector3f(f), new Vector3f(d).mul(0.6F).add(f), new Vector3f(d).mul(1.1F).add(f)));
            if (tient) e.main(true, f.x + 0.2F, f.y + 0.9F, f.z + 0.9F);
            else e.main(true, e.x + 1, hauteur() + 2.4F, e.z + 1.5F);
        }
    }

    /** Les deux touches du multimètre sur l'objet : la tension doit rester dans le vert. */
    static final class Tester extends Gestes.Tenir {
        private final Maille[] fils = {gaine(), gaine()};
        private static final float AX = 15.8F, AZ = 0.8F, T = 0.66F;

        Tester(Chantier e) {
            super(e, 3.4F, 0.9F, 0.75F, 0.26F);
            e.former();
        }

        @Override
        Vector3f centre() {
            float[] p = e.piece.point(3, 4);
            return new Vector3f(p[0], e.dessus(p[0], p[1]), p[1]);
        }

        @Override
        float[] vue() {
            return new float[] {2.8F, 0.8F, 0, 0.94F};
        }

        @Override
        String consigne() {
            return tient ? "Lâche un peu avant que l'aiguille dépasse" : "Garde le clic pour monter la tension";
        }

        @Override
        String tropHaut() {
            return "Trop de tension, ça fume";
        }

        @Override
        void avancer(float dt) {
            super.avancer(dt);
            if (bon() && e.hasard.nextInt(14) == 0) e.son(SoundEvents.NOTE_BLOCK_BIT.value(), 1.3F + 0.6F * fait, 0.18F);
        }

        @Override
        void scene(Scene3D s, float t) {
            boolean fini = e.faits() >= e.coups();
            Scene3D.Pose q = e.piece.objet(s, new Matrix4f(), null);
            if (bon() || fini) q.lueur(0.55F, 0.9F, 0.65F, (0.05F + 0.10F * fait) * (0.8F + 0.2F * Mth.sin(t * 23)));
            for (Chantier.Reste r : e.restes) r.poser(s, new Matrix4f());
            Matrix4f a = new Matrix4f().translate(AX, 0, AZ).rotateY(-0.12F).scale(T);
            s.pose("multimetre", a);
            s.pose("multimetre_aiguille", new Matrix4f(a).translate(0, 2.3F, -1.3F).rotateY((float) Math.toRadians(-Mth.clamp((valeur - zone) * 120, -52, 52)) + 0.01F * Mth.sin(t * 37)));
            for (int i = 0; i < 2; i++) {
                float[] p = e.piece.point(i == 0 ? 3 : 0, 4);
                float y = e.dessus(p[0], p[1]);
                Matrix4f m = Chantier.outil(p[0], y, p[1], i == 0 ? 60 : -60, 52, 0, 0.8F);
                s.pose(i == 0 ? "touche_rouge" : "touche_noire", m);
                Vector3f h = Chantier.lieu(m, 0, 6.4F, 0), b = Chantier.lieu(m, 0, 9.8F, 0), v = Chantier.lieu(a, i == 0 ? -1.6F : 1.6F, 2.4F, 4.3F);
                List<Vector3f> l = new ArrayList<>(List.of(b, new Vector3f(b.x + (i == 0 ? 1.5F : -1), b.y - 0.6F, b.z + 1.6F), new Vector3f(Mth.lerp(0.45F, b.x, v.x), 0.4F, 9.5F + i), new Vector3f(Mth.lerp(0.8F, b.x, v.x), 0.4F, 9 + i), new Vector3f(v.x, 1.6F, v.z + 1.6F), v));
                float[] c = i == 0 ? COULEURS[0] : new float[] {0.05F, 0.05F, 0.06F};
                s.pose(fils[i].tube(courbe(l), 0.2F, 1), new Matrix4f()).teinte(c[0], c[1], c[2]).matiere(0.55F, 0).relief(0);
                e.main(i == 0, h.x, h.y, h.z);
            }
        }
    }

    /** Une ligne souple par ces points. */
    static List<Vector3f> courbe(List<Vector3f> p) {
        List<Vector3f> l = new ArrayList<>();
        for (int i = 0; i < p.size() - 1; i++) {
            Vector3f a = p.get(Math.max(0, i - 1)), b = p.get(i), c = p.get(i + 1), d = p.get(Math.min(p.size() - 1, i + 2));
            for (int k = 0; k < 8; k++) {
                float u = k / 8F;
                l.add(new Vector3f(Mth.catmullrom(u, a.x, b.x, c.x, d.x), Mth.catmullrom(u, a.y, b.y, c.y, d.y), Mth.catmullrom(u, a.z, b.z, c.z, d.z)));
            }
        }
        l.add(p.get(p.size() - 1));
        return l;
    }
}
