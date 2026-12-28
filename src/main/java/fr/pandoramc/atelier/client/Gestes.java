package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Les gestes que plusieurs étapes partagent, en unités de la scène en 3D ({@link Scene3D}). Chaque étape donne l'outil, la pièce et les mots. */
final class Gestes {
    private Gestes() {
    }

    static float bat(float t) {
        return 0.5F + 0.5F * Mth.sin(t * 5);
    }

    static float doux(float t) {
        t = Mth.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Suivre un tracé en gardant le bouton, sans sortir ni aller trop vite. */
    abstract static class Suivre extends Tache {
        final float ecart, vite;
        private List<float[]> trace;
        private float[] longueurs;
        /** Distance déjà faite, et allure : au-dessus de 1, c'est trop vite. */
        float fait, allure;
        float bruit;
        private final Maille reste = new Maille(Chantier.image("blanc"), false, true), marque = new Maille(Chantier.image("blanc"), false, true);

        Suivre(Chantier e, float ecart, float vite) {
            super(e);
            this.ecart = ecart;
            this.vite = vite;
        }

        /** Les points (x, z) du tracé numéro {@code i}. */
        abstract List<float[]> trace(int i);

        abstract String dehors();

        abstract String tropVite();

        /** L'outil vient d'avancer d'une unité jusqu'en (x, z). */
        void mord(float x, float z) {
        }

        List<float[]> trace() {
            if (trace == null) {
                trace = trace(Math.min(e.faits(), e.coups() - 1));
                longueurs = new float[trace.size()];
                for (int i = 1; i < longueurs.length; i++) longueurs[i] = longueurs[i - 1] + (float) Math.hypot(trace.get(i)[0] - trace.get(i - 1)[0], trace.get(i)[1] - trace.get(i - 1)[1]);
            }
            return trace;
        }

        float total() {
            trace();
            return longueurs[longueurs.length - 1];
        }

        /** Le point à cette distance du début : x, z, et l'angle du tracé en radians. */
        float[] point(float d) {
            List<float[]> p = trace();
            int i = 1;
            while (i < p.size() - 1 && longueurs[i] < d) i++;
            float[] a = p.get(i - 1), b = p.get(i);
            float k = Mth.clamp((d - longueurs[i - 1]) / Math.max(1e-4F, longueurs[i] - longueurs[i - 1]), 0, 1);
            return new float[] {Mth.lerp(k, a[0], b[0]), Mth.lerp(k, a[1], b[1]), (float) Math.atan2(b[1] - a[1], b[0] - a[0])};
        }

        @Override
        void presser() {
            float[] p = point(fait);
            tient = Math.hypot(e.x - p[0], e.z - p[1]) < 2.4F;
        }

        @Override
        void suivant() {
            trace = null;
            fait = allure = 0;
        }

        @Override
        void avancer(float dt) {
            if (!tient) {
                allure = Math.max(0, allure - dt * 3);
                return;
            }
            float mieux = Float.MAX_VALUE, ou = fait;
            for (float d = fait; d <= Math.min(total(), fait + 3.2F); d += 0.15F) {
                float[] p = point(d);
                float q = (float) Math.hypot(e.x - p[0], e.z - p[1]);
                if (q < mieux) {
                    mieux = q;
                    ou = d;
                }
            }
            if (mieux > ecart * 2.2F) {
                rate(dehors());
                fait = Math.max(0, fait - 2.4F);
                return;
            }
            if (mieux > ecart) ou = fait;
            // l'outil a de la peine à suivre une souris trop pressée
            ou = Math.min(ou, fait + dt * vite * 1.7F);
            allure = Mth.lerp(Math.min(1, dt * 7), allure, dt > 0 ? (ou - fait) / dt / vite : 0);
            bruit += ou - fait;
            fait = ou;
            float[] p = point(fait);
            if (bruit > 1) {
                bruit = 0;
                mord(p[0], p[1]);
            }
            if (allure > 1.25F) {
                rate(tropVite());
                allure = 0.4F;
            } else if (fait >= total() - 0.35F) {
                fait = total();
                tient = false;
                e.reussi(p[0], hauteur(), p[1]);
            }
        }

        /** Le tracé posé sur la pièce : pointillés à faire, trait plein pour ce qui est fait. */
        void ligne(Scene3D s, float y, float large, float[] aFaire, float[] faite) {
            reste.vider();
            marque.vider();
            float n = total();
            for (float d = fait; d < n; d += 0.85F) segment(reste, d, Math.min(n, d + 0.5F), y, large);
            if (faite != null && fait > 0) segment(marque, 0, fait, y + 0.01F, large);
            s.pose(reste, new Matrix4f()).teinte(aFaire[0], aFaire[1], aFaire[2]).relief(0).sansOmbre();
            if (faite != null) s.pose(marque, new Matrix4f()).teinte(faite[0], faite[1], faite[2]).relief(0).sansOmbre();
        }

        private void segment(Maille m, float a, float b, float y, float large) {
            List<Vector3f> l = new ArrayList<>();
            for (float d = a; d < b; d += 0.3F) l.add(lieu(point(d), y));
            l.add(lieu(point(b), y));
            m.ruban(l, large);
        }

        private static Vector3f lieu(float[] p, float y) {
            return new Vector3f(p[0], y, p[1]);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            float[] p = point(fait);
            if (!tient) {
                e.halo(g, p[0], hauteur(), p[1], 2.4F, 0xFFE8C0, 0.5F);
                e.cercle(g, p[0], hauteur(), p[1], 0.8F + 0.25F * bat(t), 2, Geste.CRAIE, 1);
            }
            jauge(g, t);
        }

        void jauge(GuiGraphics g, float t) {
            ForgeScene.jauge(g, allure * 0.68F, 0, 0.68F, false, t);
        }
    }

    /**
     * Suivre un tracé à main levée : l'outil va où va la souris, et le trait ou la coupe passe par là. Trop loin du tracé, trop vite, ou
     * trop lentement quand il y a une allure {@code mini}, c'est raté.
     */
    abstract static class Guider extends Suivre {
        private final float mini;
        /** La place de l'outil tant qu'il travaille, et son écart au tracé (1 : c'est raté). */
        float ox, oz, derive;
        /** Depuis combien de temps il va trop lentement. */
        float lent;
        private float decalX, decalZ, exces, horloge;
        /** Ce qui est déjà fait, par part : x, z, distance le long du tracé, moment. */
        private final List<List<float[]>> passes = new ArrayList<>();

        Guider(Chantier e, float ecart, float vite, float mini) {
            super(e, ecart, vite);
            this.mini = mini;
            passes.add(new ArrayList<>());
        }

        String tropLent() {
            return "Trop lent";
        }

        private List<float[]> passe() {
            return passes.get(passes.size() - 1);
        }

        @Override
        void presser() {
            float[] p = point(fait);
            if (Math.hypot(e.x - p[0], e.z - p[1]) > 1.6F) return;
            tient = true;
            ox = p[0];
            oz = p[1];
            // la main part du tracé, même si le clic est un peu à côté
            decalX = ox - e.x;
            decalZ = oz - e.z;
            // la nouvelle part repart du bout de la précédente, sans laisser de trou
            if (passe().isEmpty() && passes.size() > 1) {
                List<float[]> l = passes.get(passes.size() - 2);
                float[] bout = l.isEmpty() ? null : l.get(l.size() - 1);
                if (bout != null && Math.hypot(bout[0] - ox, bout[1] - oz) < 1.5F) passe().add(new float[] {bout[0], bout[1], 0, bout[3]});
            }
            passe().add(new float[] {ox, oz, fait, horloge});
        }

        @Override
        void suivant() {
            super.suivant();
            repos();
            passes.add(new ArrayList<>());
        }

        private void repos() {
            derive = lent = exces = allure = 0;
        }

        @Override
        void avancer(float dt) {
            horloge += dt;
            if (!tient) {
                repos();
                return;
            }
            if (dt <= 0) return;
            float k = (float) Math.exp(-dt * 2.5F);
            decalX *= k;
            decalZ *= k;
            float dx = e.x + decalX - ox, dz = e.z + decalZ - oz, loin = (float) Math.hypot(dx, dz);
            float pas = Math.min(loin * (1 - (float) Math.exp(-dt * 20)), dt * vite * 2.2F);
            if (loin > 1e-4F) {
                ox += dx / loin * pas;
                oz += dz / loin * pas;
            }
            allure = Mth.lerp(Math.min(1, dt * 9), allure, pas / dt / vite);
            float mieux = Float.MAX_VALUE, ou = fait;
            for (float d = fait; d <= Math.min(total(), fait + 2.5F); d += 0.1F) {
                float[] p = point(d);
                float q = (float) Math.hypot(ox - p[0], oz - p[1]);
                if (q < mieux) {
                    mieux = q;
                    ou = d;
                }
            }
            fait = ou;
            derive = mieux / ecart;
            float[] avant = passe().get(passe().size() - 1);
            if (Math.hypot(ox - avant[0], oz - avant[1]) > 0.2F) passe().add(new float[] {ox, oz, fait, horloge});
            bruit += pas;
            if (bruit > 1) {
                bruit = 0;
                mord(ox, oz);
            }
            exces = allure > 1 ? exces + dt : Math.max(0, exces - 2 * dt);
            lent = allure < mini ? lent + dt : Math.max(0, lent - 2 * dt);
            if (derive > 1) manque(dehors());
            else if (exces > 0.2F || allure > 1.7F) manque(tropVite());
            else if (lent > 1.4F) manque(tropLent());
            else if (fait >= total() - 0.35F) {
                fait = total();
                tient = false;
                e.reussi(ox, hauteur(), oz);
            }
        }

        /** On reprend un peu avant la faute. */
        private void manque(String pourquoi) {
            rate(pourquoi);
            fait = Math.max(0, fait - 1.5F);
            passe().removeIf(p -> p[2] > fait);
            repos();
        }

        /** Ajoute à {@code m} ce qui a été fait il y a entre {@code de} et {@code a} secondes. */
        void passage(Maille m, float y, float large, float de, float a) {
            for (List<float[]> l : passes) {
                List<Vector3f> r = new ArrayList<>();
                for (int i = 0; i < l.size(); i++) {
                    float age = horloge - l.get(i)[3];
                    // le point d'après aussi, pour que les morceaux se touchent
                    if (age >= de && age < a || i > 0 && !r.isEmpty() && horloge - l.get(i - 1)[3] >= de) r.add(new Vector3f(l.get(i)[0], y, l.get(i)[1]));
                }
                if (r.size() > 1) m.ruban(r, large);
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            super.reperes(g, t);
            if (tient) e.cercle(g, ox, hauteur(), oz, ecart + 0.25F, 1.6F, derive < 0.5F ? Geste.VERT : derive < 0.8F ? 0xFFFFB040 : 0xFFFF5A3C, 0.9F);
        }

        @Override
        void jauge(GuiGraphics g, float t) {
            ForgeScene.jauge(g, allure * 0.5F, mini * 0.5F, 0.5F, false, t);
        }
    }

    /** Le contour de la pièce, ou une de ses {@code n} parts, un peu écarté de la forme. */
    static List<float[]> contour(Chantier e, int i, int n) {
        List<float[]> c = e.piece.contour, out = new ArrayList<>();
        int m = c.size(), depart = 0;
        // on commence en bas à droite, là où est la main
        for (int k = 0; k < m; k++) if (c.get(k)[0] + 1.6F * c.get(k)[1] > c.get(depart)[0] + 1.6F * c.get(depart)[1]) depart = k;
        for (int k = i * m / n; k <= (i + 1) * m / n; k++) out.add(c.get((depart + k) % m));
        return out;
    }

    /** Aller et venir en gardant le bouton : de grands gestes, mais pas trop vite sinon l'outil chauffe. */
    abstract static class VaEtVient extends Tache {
        final float course;
        private final float gestes;
        /** Place de l'outil (-1 à 1), travail fait et chauffe (0 à 1). */
        float place, fait, chauffe;
        private float retour, bruit;
        private int sens;

        /** {@code course} : demi-longueur du geste, de gauche à droite ; {@code gestes} : longueurs à parcourir. */
        VaEtVient(Chantier e, float course, float gestes) {
            super(e);
            this.course = course;
            this.gestes = gestes;
        }

        abstract String tropChaud();

        /** Où est la souris le long du geste, en unités. */
        abstract float souris();

        /** L'outil mord : {@code force} de 0 à 1. */
        void mord(float force) {
        }

        abstract Vector3f milieu();

        @Override
        void suivant() {
            fait = chauffe = 0;
        }

        @Override
        void avancer(float dt) {
            float avant = place;
            place = Mth.lerp(Math.min(1, dt * 20), place, Mth.clamp(souris() / course, -1, 1));
            chauffe = Math.max(0, chauffe - dt * 0.3F);
            if (!tient || dt <= 0) return;
            float d = place - avant;
            if (d * sens < 0 || sens == 0) {
                sens = d > 0 ? 1 : -1;
                retour = avant;
            }
            // les petits gestes sur place ne coupent rien
            float ample = Math.min(1, Math.abs(place - retour) / 0.6F), v = Math.abs(d) / dt;
            fait += Math.abs(d) * ample / gestes;
            chauffe += dt * 0.011F * v * v;
            bruit += Math.abs(d);
            if (bruit > 0.12F) {
                bruit = 0;
                mord(ample);
            }
            if (chauffe >= 1) {
                chauffe = 0.35F;
                rate(tropChaud());
            } else if (fait >= 1) {
                fait = 1;
                tient = false;
                Vector3f m = milieu();
                e.reussi(m.x, m.y, m.z);
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            if (!tient) {
                Vector3f m = milieu();
                e.halo(g, m.x, m.y, m.z, 2.6F, 0xFFE8C0, 0.3F + 0.2F * bat(t));
            }
            ForgeScene.jauge(g, chauffe, 0, 0.7F, false, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), fait, 0xFFE8DCC0);
        }
    }

    /** Viser la tête, garder le bouton pour lever l'outil, lâcher pour frapper. */
    abstract static class Frapper extends Tache {
        /** Élan pris (0 à 1 et plus), chute de l'outil (1 en haut, 0 : touche), et où il frappe. */
        float elan, chute, tx, tz;
        private float force;
        private boolean frappe;
        private final int parPoint;
        private int donnes;

        /** {@code parPoint} : bons coups au même endroit. */
        Frapper(Chantier e, int parPoint) {
            super(e);
            this.parPoint = parPoint;
        }

        /** Où frapper pour le geste numéro {@code i} : x, hauteur, z. */
        abstract Vector3f cible(int i);

        abstract void touche(Vector3f c, float force);

        abstract String aCote();

        abstract String tropFort();

        float rayon() {
            return 1.1F;
        }

        final Vector3f cible() {
            return cible(Math.min(e.faits(), e.coups() - 1));
        }

        /** Part déjà enfoncée au point {@code i}, de 0 à 1. */
        float enfonce(int i) {
            return i < e.faits() ? 1 : i > e.faits() ? 0 : donnes / (float) parPoint;
        }

        @Override
        float hauteur() {
            return e.f == null ? 0 : cible().y;
        }

        @Override
        void presser() {
            if (!frappe) tient = true;
        }

        @Override
        void relacher() {
            if (!tient) return;
            tient = false;
            if (elan < 0.22F) return;
            force = elan;
            frappe = true;
            chute = 1;
        }

        @Override
        void animer(float dt) {
            tx = Mth.lerp(Math.min(1, dt * 16), tx, e.x);
            tz = Mth.lerp(Math.min(1, dt * 16), tz, e.z);
            if (!tient && !frappe) elan = Math.max(0, elan - dt * 3);
        }

        @Override
        void avancer(float dt) {
            // le bras monte, puis tremble de fatigue
            if (tient) elan = Math.min(1.12F, elan + dt * (elan < 0.75F ? 1.25F : 0.55F));
            if (!frappe) return;
            chute -= dt * 9;
            elan = Math.max(0, force * chute);
            if (chute > 0) return;
            chute = 0;
            frappe = false;
            elan = 0;
            Vector3f c = cible();
            if (Math.hypot(tx - c.x, tz - c.z) > rayon()) {
                e.choc = 0.8F;
                rate(aCote());
            } else if (force > 0.98F) {
                e.choc = 1;
                rate(tropFort());
            } else {
                e.choc = 0.55F + 0.45F * force;
                touche(c, force);
                // un coup trop faible ne compte pas
                if (force < 0.45F) return;
                if (++donnes >= parPoint) {
                    donnes = 0;
                    e.reussi(c.x, c.y, c.z);
                }
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            Vector3f c = cible();
            boolean bon = Math.hypot(tx - c.x, tz - c.z) <= rayon();
            if (!frappe) {
                e.halo(g, c.x, c.y, c.z, 2.2F, bon ? Geste.VERT : 0xFFE8C0, bon ? 0.7F : 0.4F);
                e.cercle(g, c.x, c.y, c.z, rayon() + (bon ? 0 : 0.25F * bat(t)), 2, bon ? Geste.VERT : Geste.CRAIE, 0.9F);
            }
            ForgeScene.jauge(g, elan, 0.45F, 0.98F, false, t);
        }
    }

    /** Passer l'outil partout sur la pièce, en gardant le bouton : on voit ce qui est fait. */
    abstract static class Frotter extends Tache {
        private final float rayon, effort;
        /** Ce qu'on frotte : la pièce, ou un ingrédient à préparer. */
        final Piece3D p;
        float bouge, posee;
        private float dernierX = Float.NaN, dernierZ, bruit, part;

        /** {@code effort} : longueur de frottement pour finir un endroit. */
        Frotter(Chantier e, Piece3D p, float rayon, float effort) {
            super(e);
            this.p = p;
            this.rayon = rayon;
            this.effort = effort;
        }

        /** L'outil peut-il agir en ce moment ? */
        boolean pret() {
            return true;
        }

        /** Il vient de parcourir une unité en travaillant. */
        void frotte(float x, float z) {
        }

        /** Il parcourt {@code d} unités. */
        void use(float d) {
        }

        @Override
        float hauteur() {
            return p.maille.max.y * 0.6F;
        }

        @Override
        void presser() {
            super.presser();
            dernierX = Float.NaN;
        }

        @Override
        void animer(float dt) {
            posee = Mth.lerp(Math.min(1, dt * 14), posee, tient ? 1 : 0);
        }

        @Override
        void avancer(float dt) {
            float d = !tient || Float.isNaN(dernierX) ? 0 : Math.min(5, (float) Math.hypot(e.x - dernierX, e.z - dernierZ));
            bouge = Mth.lerp(Math.min(1, dt * 8), bouge, dt > 0 ? d / dt : 0);
            if (d > 0.01F && pret() && p.dedans(e.x, e.z)) {
                int n = Math.max(1, Mth.ceil(d / 0.5F));
                for (int i = 1; i <= n; i++) p.travailler(Mth.lerp(i / (float) n, dernierX, e.x), Mth.lerp(i / (float) n, dernierZ, e.z), rayon, d / n / effort);
                use(d);
                bruit += d;
                if (bruit > 1) {
                    bruit = 0;
                    frotte(e.x, e.z);
                }
                part = p.avance();
            }
            dernierX = tient ? e.x : Float.NaN;
            dernierZ = e.z;
            // les dernières traces partent avec le reste
            if (part >= 0.965F) {
                p.toutFait();
                tient = false;
                part = 0;
                e.reussi(0, hauteur(), 0);
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            ForgeScene.cadran(g, 404, 62, e.icone(), part, 0xFFE8DCC0);
            float[] o = part > 0.6F ? p.oubli() : null;
            if (o != null) e.cercle(g, o[0], hauteur(), o[1], 0.9F + 0.2F * bat(t), 1.8F, Geste.CRAIE, 0.8F);
        }
    }

    /** Prendre une pièce posée à côté et la porter juste à sa place. */
    abstract static class Poser extends Tache {
        final float reserveX, reserveZ;
        private final float rayon, precis;
        boolean porte;
        /** Descente de la pièce lâchée au bon endroit : 1 en l'air, 0 en place. */
        float descend;
        float vx, vz;

        Poser(Chantier e, float reserveX, float reserveZ, float rayon, float precis) {
            super(e);
            this.reserveX = vx = reserveX;
            this.reserveZ = vz = reserveZ;
            this.rayon = rayon;
            this.precis = precis;
        }

        abstract Vector3f cible(int i);

        abstract String aCote();

        void pose(Vector3f c) {
        }

        final Vector3f cible() {
            return cible(Math.min(e.faits(), e.coups() - 1));
        }

        @Override
        float[] vue() {
            return new float[] {0, 0, 0, 1};
        }

        @Override
        float hauteur() {
            return porte ? cible().y : 0;
        }

        private boolean surReserve() {
            return Math.hypot(e.x - reserveX, e.z - reserveZ) <= rayon;
        }

        @Override
        void presser() {
            if (descend > 0) return;
            if (!porte && surReserve()) {
                porte = true;
                e.son(net.minecraft.sounds.SoundEvents.ITEM_PICKUP, 1.6F, 0.3F);
            } else if (porte) lacher();
        }

        @Override
        void relacher() {
            // glisser puis lâcher, ou deux clics
            if (porte && descend == 0 && !surReserve()) lacher();
        }

        private void lacher() {
            Vector3f c = cible();
            float d = (float) Math.hypot(e.x - c.x, e.z - c.z);
            if (d <= precis) descend = 1;
            else {
                porte = false;
                if (d < 7) rate(aCote());
            }
        }

        @Override
        void animer(float dt) {
            float a = porte ? e.x : reserveX, b = porte ? e.z : reserveZ;
            if (descend > 0) {
                a = cible().x;
                b = cible().z;
            }
            float k = Math.min(1, dt * 15);
            vx = Mth.lerp(k, vx, a);
            vz = Mth.lerp(k, vz, b);
        }

        @Override
        void avancer(float dt) {
            if (descend <= 0) return;
            descend -= dt * 4.5F;
            if (descend > 0) return;
            descend = 0;
            porte = false;
            Vector3f c = cible();
            e.choc = 0.5F;
            pose(c);
            e.reussi(c.x, c.y, c.z);
            vx = reserveX;
            vz = reserveZ;
        }

        /** À quelle hauteur au-dessus de sa place est la pièce portée. */
        float leve() {
            return !porte ? 0 : descend > 0 ? cible().y + 3.2F * descend * descend : cible().y + 3.2F;
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            if (!porte) {
                e.halo(g, reserveX, 0.5F, reserveZ, rayon, 0xFFE8C0, 0.35F);
                e.cercle(g, reserveX, 0.1F, reserveZ, rayon * (0.92F + 0.1F * bat(t)), 2, Geste.CRAIE, 1);
                return;
            }
            if (descend > 0) return;
            Vector3f c = cible();
            boolean bon = Math.hypot(e.x - c.x, e.z - c.z) <= precis;
            e.halo(g, c.x, c.y, c.z, 2.4F, bon ? Geste.VERT : 0xFFE8C0, bon ? 0.8F : 0.45F);
            e.cercle(g, c.x, c.y, c.z, bon ? precis : precis + 0.3F * bat(t), 2, bon ? Geste.VERT : Geste.CRAIE, 1);
        }
    }

    /** Tourner en rond en gardant le bouton, à la bonne vitesse. */
    abstract static class Tourner extends Tache {
        private final float tours, vite;
        /** Travail fait, vitesse (1 : trop vite), angle de l'outil en radians et tours cumulés. */
        float fait, allure, angle, cumul;
        private float avant = Float.NaN, bruit;

        /** {@code tours} : tours à faire dans le vert ; {@code vite} : tours par seconde à ne pas dépasser. */
        Tourner(Chantier e, float tours, float vite) {
            super(e);
            this.tours = tours;
            this.vite = vite;
        }

        abstract Vector3f centre(int i);

        abstract String tropVite();

        /** 1 : seulement dans le sens des aiguilles d'une montre ; -1 : à l'envers ; 0 : les deux. */
        int sens() {
            return 0;
        }

        /** Un huitième de tour bien fait. */
        void mord(float force) {
        }

        final Vector3f centre() {
            return centre(Math.min(e.faits(), e.coups() - 1));
        }

        @Override
        float hauteur() {
            return centre().y;
        }

        @Override
        void suivant() {
            fait = allure = 0;
            avant = Float.NaN;
        }

        boolean bon() {
            return allure >= 0.3F && allure <= 0.8F;
        }

        @Override
        void avancer(float dt) {
            Vector3f c = centre();
            float dx = e.x - c.x, dz = e.z - c.z, d = 0;
            if (Math.hypot(dx, dz) > 0.6F) {
                float a = (float) Math.atan2(dz, dx);
                if (tient && !Float.isNaN(avant)) d = (float) Math.toRadians(Mth.wrapDegrees(Math.toDegrees(a - avant)));
                avant = a;
                angle = a;
            }
            if (sens() != 0) d = Math.max(0, d * sens());
            if (dt <= 0) return;
            allure = Mth.lerp(Math.min(1, dt * 4), allure, Math.abs(d) / dt / Mth.TWO_PI / vite);
            if (!tient) return;
            cumul += d;
            if (bon()) {
                fait += Math.abs(d) / Mth.TWO_PI / tours;
                bruit += Math.abs(d);
                if (bruit > 0.8F) {
                    bruit = 0;
                    mord(allure);
                }
            }
            if (allure > 1) {
                allure = 0.4F;
                rate(tropVite());
            } else if (fait >= 1) {
                fait = 1;
                tient = false;
                e.reussi(c.x, c.y, c.z);
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            Vector3f c = centre();
            ForgeScene.jauge(g, allure, 0.3F, 0.8F, false, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), fait, 0xFFE8DCC0);
            if (!tient || fait < 0.12F) fleches(g, c, t, 4.4F);
        }

        /** Deux flèches qui tournent autour du centre. */
        final void fleches(GuiGraphics g, Vector3f c, float t, float r) {
            float[] p = e.scene.ecran(c.x, c.y, c.z);
            r *= p[2];
            g.pose().pushPose();
            g.pose().translate(p[0], p[1], 0);
            g.pose().scale(1, 0.75F, 1);
            int w = sens() < 0 ? -1 : 1;
            for (int i = 0; i < 2; i++) {
                double a = w * (t * 2.4 % (Math.PI * 2)) + i * Math.PI;
                float px = r * (float) Math.cos(a), py = r * (float) Math.sin(a), wx = -w * (float) Math.sin(a), wy = w * (float) Math.cos(a);
                Dessin.arc(g, 0, 0, r, 2.4F, w > 0 ? a - 1.5 : a, w > 0 ? a : a + 1.5, 0xB0F4EAD0);
                for (int s = -1; s <= 1; s += 2) Dessin.ligne(g, px + wx * 5, py + wy * 5, px - wx * 3 + s * wy * 6, py - wy * 3 - s * wx * 6, 2.4F, 0xF0F4EAD0);
            }
            g.flush();
            g.pose().popPose();
        }
    }

    /** Garder le bouton pour verser, lâcher dans la zone : ce qui est déjà en l'air tombe encore un peu. */
    abstract static class Doser extends Tache {
        private final float debit;
        /** Part versée, débit du moment (0 à 1), attente avant de lire la mesure. */
        float dose, coule, calme;

        Doser(Chantier e, float debit) {
            super(e);
            this.debit = debit;
        }

        /** Du début à la fin de la bonne mesure, pour le geste numéro {@code i}. */
        abstract float[] zone(int i);

        abstract String tropPlein();

        void tombe(float force) {
        }

        abstract Vector3f centre();

        final float[] zone() {
            return zone(Math.min(e.faits(), e.coups() - 1));
        }

        @Override
        void suivant() {
            dose = coule = 0;
        }

        @Override
        void avancer(float dt) {
            coule = Mth.clamp(coule + dt * (tient ? 2.6F : -3.4F), 0, 1);
            dose += coule * debit * dt;
            if (coule > 0.02F) {
                tombe(coule);
                calme = 0;
                if (dose <= zone()[1] + 0.03F) return;
                rate(tropPlein());
                dose = coule = 0;
                return;
            }
            if (tient) return;
            calme += dt;
            if (calme > 0.25F && dose >= zone()[0] && dose <= zone()[1] + 0.005F) {
                Vector3f c = centre();
                e.reussi(c.x, c.y, c.z);
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            ForgeScene.jauge(g, dose, zone()[0], zone()[1], false, t);
        }
    }

    /** Viser un point, y garder le bouton le temps qu'il faut, puis lâcher : une goutte, une soudure. */
    abstract static class Viser extends Doser {
        private final float rayon;

        Viser(Chantier e, float debit, float rayon) {
            super(e, debit);
            this.rayon = rayon;
        }

        abstract Vector3f cible(int i);

        abstract String aCote();

        final Vector3f cible() {
            return cible(Math.min(e.faits(), e.coups() - 1));
        }

        final float loin() {
            Vector3f c = cible();
            return (float) Math.hypot(e.x - c.x, e.z - c.z);
        }

        @Override
        Vector3f centre() {
            return cible();
        }

        @Override
        float hauteur() {
            return cible().y;
        }

        @Override
        float[] zone(int i) {
            return new float[] {0.55F, 0.86F};
        }

        @Override
        void presser() {
            float d = loin();
            if (d <= rayon) tient = true;
            else if (d < 5) rate(aCote());
        }

        @Override
        void avancer(float dt) {
            if (tient && loin() > rayon * 2.2F) {
                rate(aCote());
                dose = coule = 0;
                return;
            }
            super.avancer(dt);
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            super.reperes(g, t);
            Vector3f c = cible();
            boolean bon = loin() <= rayon;
            e.halo(g, c.x, c.y, c.z, 1.8F, bon ? Geste.VERT : 0xFFE8C0, bon ? 0.6F : 0.4F);
            e.cercle(g, c.x, c.y, c.z, rayon + (bon ? 0 : 0.2F * bat(t)), 1.8F, bon ? Geste.VERT : Geste.CRAIE, 1);
        }
    }

    /** Garder une valeur dans une zone qui bouge, en tenant ou en lâchant le bouton. */
    abstract static class Tenir extends Tache {
        private final float duree, monte, descend, large;
        float valeur, fait, zone = 0.55F;
        private float elan, temps;

        /** {@code duree} : secondes à passer dans la zone ; {@code large} : sa hauteur. */
        Tenir(Chantier e, float duree, float monte, float descend, float large) {
            super(e);
            this.duree = duree;
            this.monte = monte;
            this.descend = descend;
            this.large = large;
        }

        abstract String tropHaut();

        abstract Vector3f centre();

        boolean bon() {
            return Math.abs(valeur - zone) <= large / 2;
        }

        @Override
        void suivant() {
            fait = valeur = elan = 0;
        }

        @Override
        void avancer(float dt) {
            temps += dt;
            zone = 0.56F + 0.13F * Mth.sin(temps * 0.7F) + 0.06F * Mth.sin(temps * 1.7F);
            // la valeur a de l'élan : il faut anticiper
            elan = Mth.lerp(Math.min(1, dt * 3.4F), elan, tient ? monte : -descend);
            valeur += elan * dt;
            if (valeur <= 0) {
                valeur = 0;
                elan = Math.max(0, elan);
            }
            if (bon()) fait += dt / duree;
            else fait = Math.max(0, fait - dt * 0.12F);
            if (valeur >= 1) {
                valeur = 0.62F;
                elan = 0;
                rate(tropHaut());
            } else if (fait >= 1) {
                fait = 1;
                tient = false;
                Vector3f c = centre();
                e.reussi(c.x, c.y, c.z);
            }
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            ForgeScene.jauge(g, valeur, zone - large / 2, zone + large / 2, false, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), fait, 0xFFE8DCC0);
        }
    }

    /** Tirer un levier vers le bas et lâcher dans la zone. */
    abstract static class Levier extends Tache {
        private float depart;
        /** Du repos (0) à fond (1). */
        float force;

        Levier(Chantier e) {
            super(e);
        }

        abstract float[] zone(int i);

        abstract String tropFort();

        abstract Vector3f centre();

        final float[] zone() {
            return zone(Math.min(e.faits(), e.coups() - 1));
        }

        @Override
        void presser() {
            tient = true;
            depart = Math.min(e.py, 118) - force * 95;
        }

        @Override
        void relacher() {
            if (!tient) return;
            tient = false;
            if (force >= zone()[0]) {
                Vector3f c = centre();
                e.reussi(c.x, c.y, c.z);
            }
        }

        @Override
        void animer(float dt) {
            if (!tient) force = Math.max(0, force - dt * 1.7F);
        }

        @Override
        void avancer(float dt) {
            if (!tient) return;
            // plus on appuie, plus ça résiste
            force = Mth.lerp(Math.min(1, dt * (8 - 5 * force)), force, Mth.clamp((e.py - depart) / 95, 0, 1.1F));
            if (force > zone()[1]) rate(tropFort());
        }

        @Override
        void reperes(GuiGraphics g, float t) {
            ForgeScene.jauge(g, force, zone()[0], zone()[1], false, t);
        }
    }
}
