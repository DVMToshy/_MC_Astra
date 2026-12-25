package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** Les gestes que plusieurs métiers partagent. Chaque table donne le décor, la pièce, l'outil et les mots. */
final class Mecaniques {
    private Mecaniques() {
    }

    /** Suivre un tracé en gardant le bouton, sans sortir ni aller trop vite. */
    abstract static class Suivre extends Jeu {
        /** Écart permis, et vitesse la plus haute en points par seconde. */
        private final float ecart, vite;
        private float[][] trace;
        private float[] longueurs;
        /** Distance déjà faite, et allure : au-dessus de 1, c'est trop vite. */
        float fait, allure;

        Suivre(Etabli e, float ecart, float vite) {
            super(e);
            this.ecart = ecart;
            this.vite = vite;
        }

        /** Les points du tracé numéro {@code i}. */
        abstract float[][] trace(int i);

        abstract String dehors();

        abstract String tropVite();

        /** L'outil vient d'avancer jusqu'en (x, y). */
        void avance(float x, float y) {
        }

        float[][] trace() {
            if (trace == null) {
                trace = trace(Math.min(e.faits(), e.coups() - 1));
                longueurs = new float[trace.length];
                for (int i = 1; i < trace.length; i++) longueurs[i] = longueurs[i - 1] + (float) Math.hypot(trace[i][0] - trace[i - 1][0], trace[i][1] - trace[i - 1][1]);
            }
            return trace;
        }

        float total() {
            trace();
            return longueurs[longueurs.length - 1];
        }

        /** Le point à cette distance du début : x, y, angle du tracé. */
        float[] point(float d) {
            float[][] p = trace();
            int i = 1;
            while (i < p.length - 1 && longueurs[i] < d) i++;
            float k = Mth.clamp((d - longueurs[i - 1]) / (longueurs[i] - longueurs[i - 1]), 0, 1);
            return new float[] {Mth.lerp(k, p[i - 1][0], p[i][0]), Mth.lerp(k, p[i - 1][1], p[i][1]), (float) Math.atan2(p[i][1] - p[i - 1][1], p[i][0] - p[i - 1][0])};
        }

        @Override
        void presser(float x, float y) {
            float[] p = point(fait);
            tient = Math.hypot(x - p[0], y - p[1]) < 24;
        }

        @Override
        void suivant() {
            trace = null;
            fait = allure = 0;
        }

        @Override
        void avancer(float dt, float mx, float my) {
            if (!tient) {
                allure = Math.max(0, allure - dt * 3);
                return;
            }
            float mieux = Float.MAX_VALUE, ou = fait;
            for (float d = fait; d <= Math.min(total(), fait + 34); d += 1.5F) {
                float[] p = point(d);
                float q = (float) Math.hypot(mx - p[0], my - p[1]);
                if (q < mieux) {
                    mieux = q;
                    ou = d;
                }
            }
            if (mieux > ecart * 2) {
                rate(dehors());
                fait = Math.max(0, fait - 24);
                return;
            }
            if (mieux > ecart) ou = fait;
            allure = Mth.lerp(Math.min(1, dt * 7), allure, dt > 0 ? (ou - fait) / dt / vite : 0);
            fait = ou;
            float[] p = point(fait);
            if (ou > 0) avance(p[0], p[1]);
            if (allure > 1.25F) {
                rate(tropVite());
                allure = 0.4F;
            } else if (fait >= total() - 4) {
                fait = total();
                tient = false;
                e.reussi(p[0], p[1]);
            }
        }

        /** Le tracé en pointillés, et la partie faite en trait plein. */
        void ligne(GuiGraphics g, int aFaire, int fini, float epaisseur) {
            float n = total();
            for (float d = fait; d < n; d += 8) {
                float[] a = point(d), b = point(Math.min(n, d + 4.4F));
                Dessin.ligne(g, a[0], a[1], b[0], b[1], epaisseur, aFaire);
            }
            for (float d = 0; d < fait; d += 4) {
                float[] a = point(d), b = point(Math.min(fait, d + 4.3F));
                Dessin.ligne(g, a[0], a[1], b[0], b[1], epaisseur, fini);
            }
            g.flush();
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            float[] p = point(fait);
            float bat = 0.5F + 0.5F * Mth.sin((float) (t * 5 % 6283));
            if (!tient) {
                ForgeScene.halo(g, p[0], p[1], 56, 44, 0xFFE8C0, 0.5F);
                ForgeScene.cercle(g, p[0], p[1], 8 + 3 * bat, 2, Geste.CRAIE, 1);
            }
            ForgeScene.jauge(g, allure * 0.68F, 0, 0.68F, false, t);
        }
    }

    /** Aller et venir en gardant le bouton : de grands gestes, mais pas trop vite sinon l'outil chauffe. */
    abstract static class VaEtVient extends Jeu {
        final float x, y;
        private final float dx, dy, course, gestes;
        /** Place de l'outil (-1 à 1), travail fait et chauffe (0 à 1). */
        float place, fait, chauffe;
        private float retour;
        private int sens;

        /** {@code course} : demi-longueur du geste, dans la direction (dx, dy) ; {@code gestes} : longueurs à parcourir. */
        VaEtVient(Etabli e, float x, float y, float dx, float dy, float course, float gestes) {
            super(e);
            this.x = x;
            this.y = y;
            this.dx = dx;
            this.dy = dy;
            this.course = course;
            this.gestes = gestes;
        }

        abstract String tropChaud();

        /** L'outil mord : {@code force} de 0 à 1. */
        void mord(float force) {
        }

        @Override
        void suivant() {
            fait = chauffe = 0;
        }

        float milieuX() {
            return x;
        }

        @Override
        void avancer(float dt, float mx, float my) {
            float avant = place;
            place = Mth.lerp(Math.min(1, dt * 22), place, Mth.clamp(((mx - milieuX()) * dx + (my - y) * dy) / course, -1, 1));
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
            if (Math.abs(d) > 0.01F) mord(ample);
            if (chauffe >= 1) {
                chauffe = 0.35F;
                rate(tropChaud());
            } else if (fait >= 1) {
                fait = 1;
                tient = false;
                e.reussi(milieuX(), y);
            }
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            ForgeScene.jauge(g, chauffe, 0, 0.7F, false, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), fait, 0xFFE8DCC0);
        }
    }

    /** Frapper quand le cercle qui se referme touche l'autre ; il faut {@code parPoint} coups au même endroit. */
    abstract static class Frapper extends Jeu {
        private final int parPoint;
        float r, attente, leve = 1, visX, visY;
        int enfonce;

        Frapper(Etabli e, int parPoint) {
            super(e);
            this.parPoint = parPoint;
            armer(0.35F);
        }

        /** Où frapper pour le geste numéro {@code i}. */
        abstract float[] cible(int i);

        abstract void touche(float x, float y);

        private void armer(float pause) {
            r = 38;
            attente = pause;
        }

        /** Part déjà enfoncée au point {@code i}, de 0 à 1. */
        float enfonce(int i) {
            return i < e.faits() ? 1 : i > e.faits() ? 0 : enfonce / (float) parPoint;
        }

        private boolean bon() {
            return r >= 8 && r <= 17;
        }

        float[] cible() {
            return cible(Math.min(e.faits(), e.coups() - 1));
        }

        @Override
        void presser(float mx, float my) {
            if (attente > 0) return;
            leve = 0;
            float[] c = cible();
            if (bon()) {
                e.choc = 1;
                enfonce++;
                touche(c[0], c[1]);
                if (enfonce >= parPoint) {
                    // le compte repart avant le point suivant
                    enfonce = 0;
                    e.reussi(c[0], c[1]);
                }
            } else rate(r > 17 ? "Trop tôt" : "Trop tard");
            armer(0.3F);
        }

        @Override
        void animer(float dt) {
            leve = Math.min(1, leve + dt * 2.8F);
            float[] c = cible();
            if (visX == 0) {
                visX = c[0];
                visY = c[1];
            } else if (attente < 0.15F || leve > 0.5F) {
                visX = Mth.lerp(Math.min(1, dt * 12), visX, c[0]);
                visY = Mth.lerp(Math.min(1, dt * 12), visY, c[1]);
            }
        }

        @Override
        void avancer(float dt, float mx, float my) {
            if (attente > 0) {
                attente -= dt;
                return;
            }
            // chaque coup au même endroit vient plus vite
            r -= dt * (30 + 5 * e.faits() + 14 * enfonce);
            if (r < 5.5F) {
                rate("Trop tard");
                armer(0.3F);
            }
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            if (attente > 0) return;
            float[] c = cible();
            ForgeScene.halo(g, c[0], c[1], 54, 42, bon() ? Geste.VERT : 0xFFE8C0, bon() ? 0.8F : 0.35F);
            ForgeScene.cercle(g, c[0], c[1], 12.5F, 2.6F, bon() ? Geste.VERT : Geste.CRAIE, 1);
            ForgeScene.cercle(g, c[0], c[1], r, 1.8F, bon() ? 0xD8FFC0 : 0xFFA030, Mth.clamp((40 - r) / 6, 0, 1));
        }
    }

    /** Passer l'outil partout sur l'objet, en gardant le bouton. */
    abstract static class Frotter extends Jeu {
        /** x, y, ce qu'il reste à faire. */
        final float[][] taches;
        private final float rayon, effort;
        float bouge;
        private float dernierX = Float.NaN, dernierY;

        Frotter(Etabli e, int nombre, float large, float haut, float rayon, float effort) {
            super(e);
            this.rayon = rayon;
            this.effort = effort;
            taches = new float[nombre][];
            for (int i = 0; i < nombre; i++) {
                double a = i * 2.4, d = Math.sqrt((i + 0.5) / nombre);
                taches[i] = new float[] {Etabli.X + large * (float) (d * Math.cos(a)) + e.hasard.nextInt(5) - 2, Etabli.Y + haut * (float) (d * Math.sin(a)) + e.hasard.nextInt(5) - 2, 1};
            }
        }

        /** L'outil peut-il agir en ce moment ? */
        boolean pret() {
            return true;
        }

        /** Il vient de parcourir {@code d} points en travaillant. */
        void frotte(float x, float y, float d) {
        }

        float reste() {
            float s = 0;
            for (float[] t : taches) s += Math.max(0, t[2]);
            return s / taches.length;
        }

        @Override
        void presser(float x, float y) {
            super.presser(x, y);
            dernierX = Float.NaN;
        }

        @Override
        void avancer(float dt, float mx, float my) {
            float d = !tient || Float.isNaN(dernierX) ? 0 : Math.min(40, (float) Math.hypot(mx - dernierX, my - dernierY));
            bouge = Mth.lerp(Math.min(1, dt * 8), bouge, dt > 0 ? d / dt : 0);
            boolean utile = false;
            if (d > 0 && pret()) for (float[] t : taches) {
                if (t[2] <= 0 || Math.hypot(mx - t[0], my - t[1]) > rayon) continue;
                t[2] -= d / effort;
                utile = true;
            }
            if (utile && d > 0.4F) frotte(mx, my, d);
            dernierX = tient ? mx : Float.NaN;
            dernierY = my;
            // les dernières traces partent avec le reste
            if (reste() <= 0.02F) {
                for (float[] t : taches) t[2] = 0;
                tient = false;
                e.reussi(Etabli.X, Etabli.Y);
            }
        }

        /** Ce qui reste à faire, dessiné sur l'objet avec les images {@code nom}0 et {@code nom}1. */
        void taches(GuiGraphics g, String nom, float large, float haut, float force) {
            ForgeScene.surLaPiece(g, () -> {
                for (int s = 0; s < 2; s++) {
                    ForgeScene.Lot lot = new ForgeScene.Lot(g, "metiers/" + nom + s, false);
                    for (int i = s; i < taches.length; i += 2) if (taches[i][2] > 0) lot.pose(taches[i][0], taches[i][1], large, haut, i * 1.9F, ForgeScene.voile(0xFFFFFF, force * Math.min(1, taches[i][2] * 1.3F)));
                    lot.fin();
                }
            });
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            ForgeScene.cadran(g, 404, 62, e.icone(), 1 - reste(), 0xFFE8DCC0);
        }
    }

    /** Prendre une petite pièce dans la réserve et la poser juste sur sa marque. */
    abstract static class Poser extends Jeu {
        private final float reserveX, reserveY, rayon, precis;
        boolean porte;
        /** Les pièces posées : x, y. */
        final List<float[]> posees = new ArrayList<>();

        Poser(Etabli e, float reserveX, float reserveY, float rayon, float precis) {
            super(e);
            this.reserveX = reserveX;
            this.reserveY = reserveY;
            this.rayon = rayon;
            this.precis = precis;
        }

        abstract float[] cible(int i);

        abstract String aCote();

        void pose(float x, float y) {
        }

        @Override
        void presser(float x, float y) {
            if (!porte && Math.hypot(x - reserveX, y - reserveY) <= rayon) {
                porte = true;
                Fabrication.son(net.minecraft.sounds.SoundEvents.ITEM_PICKUP, 1.6F, 0.3F);
            } else if (porte) lacher(x, y);
        }

        @Override
        void relacher() {
            // glisser puis lâcher, ou deux clics
            if (porte && Math.hypot(e.mx - reserveX, e.my - reserveY) > rayon) lacher(e.mx, e.my);
        }

        private void lacher(float x, float y) {
            float[] c = cible(e.faits());
            float d = (float) Math.hypot(x - c[0], y - c[1]);
            porte = false;
            if (d <= precis) {
                posees.add(new float[] {c[0], c[1]});
                pose(c[0], c[1]);
                e.reussi(c[0], c[1]);
            } else if (d < 60) rate(aCote());
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            float bat = 0.5F + 0.5F * Mth.sin((float) (t * 5 % 6283));
            if (!porte) {
                ForgeScene.cercle(g, reserveX, reserveY, rayon * (0.8F + 0.12F * bat), 2, Geste.CRAIE, 1);
                return;
            }
            float[] c = cible(e.faits());
            boolean bon = Math.hypot(e.mx - c[0], e.my - c[1]) <= precis;
            ForgeScene.halo(g, c[0], c[1], 50, 40, bon ? Geste.VERT : 0xFFE8C0, bon ? 0.8F : 0.45F);
            ForgeScene.cercle(g, c[0], c[1], bon ? 8 : 9 + 3 * bat, 2, bon ? Geste.VERT : Geste.CRAIE, 1);
        }
    }
}
