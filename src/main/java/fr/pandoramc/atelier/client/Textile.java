package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** La table de couture : épingler les pièces de tissu, les piquer à la machine, puis donner sa forme à l'objet au fer. */
final class Textile {
    private Textile() {
    }

    /** Une épingle prise sur la pelote et piquée dans le tissu. */
    static final class Epingler extends Gestes.Poser {
        Epingler(Chantier e) {
            super(e, 15.5F, 1, 3.6F, 1.1F);
        }

        @Override
        Vector3f cible(int i) {
            float[] p = e.piece.point(i, e.coups());
            return new Vector3f(p[0], e.epaisseur, p[1]);
        }

        @Override
        String consigne() {
            return porte ? "Pique l'épingle au centre du cercle" : "Prends une épingle sur la pelote";
        }

        @Override
        String aCote() {
            return "Aïe, l'épingle a glissé";
        }

        @Override
        void pose(Vector3f c) {
            e.son(SoundEvents.WOOL_PLACE, 1.7F, 0.5F);
        }

        /** L'épingle couchée dans le tissu, la perle vers le joueur. */
        private static Matrix4f piquee(Vector3f c, int i) {
            return Chantier.outil(c.x - 0.9F, c.y - 0.02F, c.z - 0.25F, 74 + 9 * Mth.sin(i * 2.3F), 84, 0, 0.5F);
        }

        @Override
        void finir() {
            for (int i = 0; i < e.coups(); i++) e.restes.add(new Chantier.Reste(Maille.de("epingle"), piquee(cible(i), i), 0.4F));
        }

        @Override
        void scene(Scene3D s, float t) {
            e.dessinerPiece();
            s.pose("pelote", new Matrix4f().translate(reserveX, 0, reserveZ));
            if (e.faits() >= e.coups()) return;
            for (int i = 0; i < e.faits(); i++) s.pose("epingle", piquee(cible(i), i));
            if (porte) {
                Vector3f c = cible();
                float k = descend > 0 ? 1 - descend : 0;
                Matrix4f m = Chantier.outil(vx - 0.9F * k, c.y + 2.2F * (1 - k), vz - 0.25F * k, 58 + 16 * k, 58 + 26 * k, 0, 0.6F - 0.1F * k);
                s.pose("epingle", m);
                Vector3f h = Chantier.lieu(m, 0, 5, 0);
                e.main(true, h.x + 0.6F, h.y + 0.5F, h.z + 0.7F);
            } else e.main(true, e.x + 1, 4.6F, e.z + 1.5F);
            e.tenir(e.piece.plaque[0] + 2.5F, 1.3F, 3);
        }
    }

    /** À la machine : la pédale entraîne le tissu, les deux mains le guident pour garder le trait sous l'aiguille. */
    static final class Piquer extends Tache {
        private static final float ECART = 0.75F, PLAN = 1.12F, POINT = 0.55F;
        private final Maille trait = new Maille(Chantier.image("blanc"), false, true), couture = new Maille(Chantier.image("blanc"), false, true), fil = new Maille(Chantier.image("fil"), false, true);
        private float x0, x1, fait, vitesse, cote, tour, bruit;
        private int ligne = -1;
        private List<float[]> trace;
        private final List<List<float[]>> cousues = new ArrayList<>();

        Piquer(Chantier e) {
            super(e);
            x0 = Float.MAX_VALUE;
            x1 = -Float.MAX_VALUE;
            for (float[] p : e.piece.contour) {
                x0 = Math.min(x0, p[0]);
                x1 = Math.max(x1, p[0]);
            }
            x0 += 0.7F;
            x1 -= 0.7F;
        }

        /** Le trait à suivre sur le tissu : z pour chaque x, le long d'un bord puis de l'autre. */
        private List<float[]> trace() {
            if (ligne == e.faits() || e.faits() >= e.coups()) return trace;
            ligne = e.faits();
            trace = new ArrayList<>();
            int n = 48;
            float[] z = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float x = Mth.lerp(i / (float) n, x1, x0), bas = -99, haut = 99;
                for (float w = -6; w <= 6; w += 0.2F) if (e.piece.dedans(x, w)) {
                    bas = Math.max(bas, w);
                    haut = Math.min(haut, w);
                }
                z[i] = bas < haut ? 0 : Mth.lerp(e.coups() == 1 ? 0.5F : ligne % 2 == 0 ? 0.8F : 0.2F, haut, bas) + 0.35F * Mth.sin(x * 0.8F + ligne * 2);
            }
            // au bout d'une manche, le bord saute d'un coup : le trait coupe en biais dans l'étoffe, on doit pouvoir le suivre
            boolean bord = ligne % 2 == 0;
            float pente = 0.4F * (x1 - x0) / n;
            for (int i = 1; i <= n; i++) z[i] = bord ? Math.min(z[i], z[i - 1] + pente) : Math.max(z[i], z[i - 1] - pente);
            for (int i = n - 1; i >= 0; i--) z[i] = bord ? Math.min(z[i], z[i + 1] + pente) : Math.max(z[i], z[i + 1] - pente);
            // une main ne tourne pas à angle droit : le trait est adouci
            for (int k = 0; k < 6; k++) for (int i = 1; i < n; i++) z[i] = (z[i - 1] + 2 * z[i] + z[i + 1]) / 4;
            for (int i = 0; i <= n; i++) trace.add(new float[] {Mth.lerp(i / (float) n, x1, x0), z[i]});
            cote = -z[0];
            return trace;
        }

        private float z(float d) {
            List<float[]> l = trace();
            float k = Mth.clamp(d / (x1 - x0), 0, 1) * (l.size() - 1);
            int i = Math.min((int) k, l.size() - 2);
            return Mth.lerp(k - i, l.get(i)[1], l.get(i + 1)[1]);
        }

        /** De combien le trait est à droite de l'aiguille. */
        private float ecart() {
            return z(fait) + cote;
        }

        @Override
        String consigne() {
            return tient ? "Glisse à gauche ou à droite pour garder le trait sous l'aiguille" : "Garde le clic pour appuyer sur la pédale";
        }

        @Override
        float hauteur() {
            return PLAN;
        }

        @Override
        float[] vue() {
            return new float[] {1.4F, 2.4F, 0.6F, 0.74F};
        }

        @Override
        void suivant() {
            cousues.add(trace);
            fait = vitesse = 0;
            trace();
        }

        @Override
        void animer(float dt) {
            if (e.faits() >= e.coups()) vitesse = Math.max(0, vitesse - dt * 3);
            tour += dt * vitesse * 26;
        }

        @Override
        void avancer(float dt) {
            trace();
            vitesse = Mth.clamp(vitesse + dt * (tient ? vitesse < 0.7F ? 0.9F : 0.42F : -1.8F), 0, 1.1F);
            // les mains tirent le tissu, il suit avec un peu de retard
            cote = Mth.lerp(Math.min(1, dt * 7), cote, Mth.clamp(e.x * 0.75F, -6, 6));
            if (vitesse > 0.02F) {
                fait += dt * 7.5F * Math.min(1, vitesse);
                if ((bruit += dt * vitesse * 13) > 1) {
                    bruit = 0;
                    e.son(SoundEvents.WOOL_HIT, 1.7F, 0.4F);
                    e.son(SoundEvents.CHAIN_STEP, 1.9F, 0.12F);
                }
            }
            if (Math.abs(ecart()) > ECART * (fait < 1.2F ? 2.4F : 1) && vitesse > 0.1F) {
                vitesse = 0;
                rate("La couture sort du trait");
                fait = Math.max(0, fait - 1.5F);
                cote = -z(fait);
            } else if (vitesse > 1.05F) {
                vitesse = 0.3F;
                rate("Trop vite, le fil casse");
            } else if (fait >= x1 - x0) {
                fait = x1 - x0;
                tient = false;
                e.reussi(0, PLAN, 0);
            }
        }

        @Override
        void finir() {
            cousues.add(trace);
            // les épingles sont retirées, la couture reste
            e.restes.clear();
            Maille m = new Maille(Chantier.image("blanc"), false, false);
            for (List<float[]> l : cousues) points(m, l, x1 - x0);
            e.restes.add(new Chantier.Reste(m, new Matrix4f(), 0.1F, new float[] {0.72F, 0.14F, 0.10F}));
        }

        /** Des points de couture en relief le long du trait. */
        private void points(Maille m, List<float[]> l, float longueur) {
            float y = e.epaisseur + 0.03F;
            for (float d = 0; d + POINT * 0.6F < longueur; d += POINT) {
                float k = d / (x1 - x0) * (l.size() - 1), q = (d + POINT * 0.65F) / (x1 - x0) * (l.size() - 1);
                m.ruban(List.of(lieu(l, k, y), lieu(l, (k + q) / 2, y + 0.05F), lieu(l, q, y)), 0.2F);
            }
        }

        private static Vector3f lieu(List<float[]> l, float k, float y) {
            int i = Mth.clamp((int) k, 0, l.size() - 2);
            float[] a = l.get(i), b = l.get(i + 1);
            return new Vector3f(Mth.lerp(k - i, a[0], b[0]), y, Mth.lerp(k - i, a[1], b[1]));
        }

        @Override
        void scene(Scene3D s, float t) {
            List<float[]> l = trace();
            boolean fini = e.faits() >= e.coups();
            // le tissu tourné vers le fond : son bout droit passe d'abord sous l'aiguille
            Matrix4f ou = new Matrix4f().translate(cote, PLAN, 0).mul(new Matrix4f(0, 0, -1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, x1 - fait, 1));
            e.dessinerPiece(ou);
            if (!fini) {
                trait.vider();
                List<Vector3f> p = new ArrayList<>();
                for (float[] a : l) if (a[0] <= x1 - fait) p.add(new Vector3f(a[0], e.epaisseur + 0.02F, a[1]));
                if (p.size() > 1) s.pose(trait.ruban(p, 0.16F), ou).teinte(0.92F, 0.94F, 0.98F).relief(0).sansOmbre();
                couture.vider();
                points(couture, l, fait);
                for (List<float[]> c : cousues) points(couture, c, x1 - x0);
                s.pose(couture, ou).teinte(0.72F, 0.14F, 0.10F);
            }
            float coup = 0.5F - 0.5F * Mth.cos(tour * 2);
            s.pose("machine", new Matrix4f());
            s.pose("machine_aiguille", new Matrix4f().translate(0, 0.75F + 1.9F * (vitesse > 0.02F ? coup : 0.7F), 0));
            s.pose("machine_pied", new Matrix4f().translate(0, PLAN + e.epaisseur + (tient ? 0 : 0.35F), 0));
            s.pose("machine_volant", new Matrix4f().translate(17.9F, 8.4F, -1.2F).rotateX(-tour));
            float chas = 0.75F + 1.9F * coup + 1.4F;
            List<Vector3f> f = new ArrayList<>(List.of(new Vector3f(6.7F, 13.2F, -0.8F), new Vector3f(3, 12.4F, 0), new Vector3f(1.1F, 11.8F, 1), new Vector3f(0.4F, 9.4F, 1.5F), new Vector3f(0.4F, 7.6F, 2.1F), new Vector3f(-0.4F, 6.4F, 1.5F), new Vector3f(-0.1F, 5.2F, 0.6F), new Vector3f(0, chas, 0.15F), new Vector3f(0, PLAN + e.epaisseur, 0.05F)));
            s.pose(fil.tube(f, 0.07F, 1), new Matrix4f());
            // les deux mains à plat, de chaque côté du trait
            float v = tient ? 0.05F * Mth.sin(tour) : 0, g = Mth.clamp(cote * 0.6F - 4.6F, -7, -3.2F), d = Mth.clamp(cote * 0.6F + 4.6F, 3.2F, 7);
            e.main(false, new Vector3f(g, PLAN + 1.3F + v, 3.4F), new Vector3f(g - 6, PLAN + 7, 24), 10);
            e.main(true, new Vector3f(d, PLAN + 1.3F - v, 3.4F), new Vector3f(d + 6, PLAN + 7, 24), -10);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            if (e.faits() >= e.coups()) return;
            boolean bon = Math.abs(ecart()) < ECART * 0.6F;
            float x = ecart();
            // un point sur le trait, juste devant l'aiguille
            e.cercle(g, x, PLAN + e.epaisseur, 0.9F, 0.55F, 2, bon ? Geste.VERT : 0xFFE8A060, 1);
            ForgeScene.jauge(g, vitesse, 0.25F, 1.02F, false, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), fait / (x1 - x0), 0xFFE8DCC0);
        }
    }

    /** Le fer efface les plis ; à la fin, l'objet prend son volume et ses couleurs. */
    static final class Repasser extends Gestes.Frotter {
        private static final float PLANCHE = 0.78F;
        private float forme, va, chaud;

        Repasser(Chantier e) {
            super(e, e.piece, 2.5F, 4.5F);
            if (e.etat != Chantier.FORME) e.etat = Chantier.DECOUPE;
            e.piece.effacer();
        }

        @Override
        float hauteur() {
            return PLANCHE + (e.etat == Chantier.DECOUPE ? e.epaisseur : super.hauteur());
        }

        @Override
        String consigne() {
            return tient ? "Passe partout, sans t'arrêter sur place" : "Garde le clic et glisse le fer sur les plis";
        }

        @Override
        void frotte(float x, float z) {
            chaud = 0;
            e.son(SoundEvents.WOOL_STEP, 1.2F, 0.3F);
            if (e.hasard.nextInt(3) == 0) e.son(SoundEvents.FIRE_EXTINGUISH, 1.8F, 0.10F);
            for (int i = 0; i < 2; i++) e.bouffee(x, 1.5F, z, 0x58F0F4F6, 9);
        }

        @Override
        void use(float d) {
            va += d;
            chaud = Math.max(0, chaud - d * 0.35F);
        }

        @Override
        void avancer(float dt) {
            super.avancer(dt);
            chaud = tient && e.piece.dedans(e.x, e.z) ? chaud + dt * 0.55F : Math.max(0, chaud - dt);
            if (chaud > 0.6F && e.hasard.nextInt(4) == 0) e.bouffee(e.x, 1.6F, e.z, 0x70605850, 10);
            if (chaud >= 1) {
                chaud = 0;
                rate("Trop longtemps au même endroit, le tissu brûle");
            }
        }

        @Override
        void finir() {
            e.former();
            forme = 0.01F;
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            if (forme > 0) forme = Math.min(1, forme + dt * 1.9F);
        }

        @Override
        void scene(Scene3D s, float t) {
            s.pose("planche_repasser", new Matrix4f());
            Matrix4f ou = new Matrix4f().translate(0, PLANCHE, 0);
            if (forme > 0) {
                float k = Gestes.doux(forme);
                e.piece.objet(s, ou.scale(1, 0.04F + 0.96F * k + 0.12F * Mth.sin(k * Mth.PI), 1), null);
            } else if (e.etat == Chantier.DECOUPE) e.dessinerRugueux("froisse", ou);
            else e.dessinerPiece(ou);
            float y = PLANCHE + (e.etat == Chantier.DECOUPE ? e.epaisseur : e.piece.hauteur(e.x, e.z)) + (1 - posee) * 1.6F + 9 * Gestes.doux(forme * 1.5F), a = 0.35F * Mth.sin(va * 0.25F) + 0.35F;
            Matrix4f m = new Matrix4f().translate(e.x + 5 * forme, y, e.z + 8 * forme).rotateY(a);
            s.pose("fer_repasser", new Matrix4f(m).scale(0.95F));
            Vector3f h = Chantier.lieu(m, 0, 5.3F, 0.4F);
            e.main(true, new Vector3f(h), new Vector3f(h.x + 9, h.y + 5, h.z + 20), -10);
            if (forme == 0) e.tenir(e.piece.plaque[0] + 1.5F, PLANCHE + 1.4F, 3);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            super.reperes(g, t);
            ForgeScene.jauge(g, chaud, 0, 0.7F, false, t);
        }
    }
}
