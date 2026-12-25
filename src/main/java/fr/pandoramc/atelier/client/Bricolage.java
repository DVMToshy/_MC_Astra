package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.mojang.math.Axis;

import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** La table de fortune : trouver les bonnes pièces dans la ferraille, redresser la tôle, la percer, bander le montage, puis tout attacher. */
final class Bricolage extends Etabli {
    private static final float[] PLATEAU = {63, 65, 322, 114}, CARTON = {4, 62, 64, 47}, TOLE = {84, 77, 280, 91}, PLAQUE = {81, 91, 286, 83}, MONTANTS = {156, 37, 136, 139}, RUBAN = {192, 49, 64, 99};

    Bricolage(Fabrication f) {
        super(f, Dossier.FORTUNE);
    }

    @Override
    Jeu creer(String etape) {
        return switch (etape) {
            case "trier" -> new Trier();
            case "redresser" -> new Redresser();
            case "percer" -> new Percer();
            case "enrouler" -> new Bander();
            default -> new Nouer();
        };
    }

    private static void decor(GuiGraphics g, float ombre, float large) {
        ForgeScene.decor(g, "metiers/fortune", 1);
        ForgeScene.ombre(g, X + 8, ombre, large, 84, 0.75F);
    }

    private static void rond(GuiGraphics g, float x, float y, float r, int couleur) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(1, 0.74F, 1);
        Dessin.disque(g, 0, 0, r, couleur);
        g.pose().popPose();
    }

    /** La ferraille : modèle, taille, couché ou posé à plat, milieu du modèle. */
    private enum Ferraille {
        RESSORT(Modeles.RESSORT, 4, true, 4), ECROU(Modeles.ECROU, 5.4F, false, 0), CANETTE(Modeles.CANETTE, 5, true, 3.2F), PILE(Modeles.PILE, 5, true, 3.2F),
        VIS(Modeles.VIS, 5, true, -2), ENGRENAGE(Modeles.ENGRENAGE, 2.6F, false, 0), BOULON(Modeles.BOULON, 5.6F, false, 0), CLOU(Modeles.CLOU, 6.4F, true, -2.4F);

        private final Modeles modele;
        private final float taille, milieu;
        private final boolean couche;

        Ferraille(Modeles modele, float taille, boolean couche, float milieu) {
            this.modele = modele;
            this.taille = taille;
            this.couche = couche;
            this.milieu = milieu;
        }

        void dessiner(GuiGraphics g, float x, float y, float z, float cap, float echelle) {
            outil(g, q -> {
                if (!couche) q.mulPose(Axis.XP.rotationDegrees(90));
                if (!couche) q.mulPose(Axis.YP.rotationDegrees(cap));
                modele.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            }, x, y, z, taille * echelle, couche ? cap : 0, couche ? 6 : 0, 0, couche ? milieu : 0, 0);
        }
    }

    /** Retrouver dans le tas la pièce dessinée sur le carton. */
    private final class Trier extends Jeu {
        /** x, y, direction, soulevée. */
        private final List<float[]> places = new ArrayList<>();
        private final List<Ferraille> tas = new ArrayList<>();
        private final List<Ferraille> cherchees = new ArrayList<>(List.of(Ferraille.values()));
        private float neuf;

        Trier() {
            super(Bricolage.this);
            Collections.shuffle(cherchees, hasard);
            // chaque pièce cherchée n'est qu'une fois dans le tas, les autres deux fois
            for (Ferraille p : Ferraille.values()) for (int i = cherchees.indexOf(p) < 3 ? 1 : 0; i < 2; i++) tas.add(p);
            Collections.shuffle(tas, hasard);
            melanger();
        }

        private void melanger() {
            List<Integer> cases = new ArrayList<>();
            for (int i = 0; i < 14; i++) cases.add(i);
            Collections.shuffle(cases, hasard);
            for (int i = 0; i < tas.size(); i++) {
                int c = cases.get(i), l = c / 7;
                float x = 112 + 37 * (c % 7) + hasard.nextInt(15) - 7, y = 106 + 32 * l + hasard.nextInt(13) - 6;
                if (places.size() <= i) places.add(new float[] {x, y, hasard.nextInt(360), 0, x, y});
                else {
                    places.get(i)[4] = x;
                    places.get(i)[5] = y;
                }
            }
        }

        private Ferraille voulue() {
            return cherchees.get(Math.min(e.faits(), 2));
        }

        private int sous(float x, float y) {
            int m = -1;
            double d = 17;
            for (int i = 0; i < tas.size(); i++) {
                double q = Math.hypot(x - places.get(i)[0], (y - places.get(i)[1]) * 1.2);
                if (q < d) {
                    d = q;
                    m = i;
                }
            }
            return m;
        }

        @Override
        String consigne() {
            return "Trouve dans le tas la pièce du carton";
        }

        @Override
        void presser(float x, float y) {
            int i = sous(x, y);
            if (i < 0) return;
            float[] p = places.get(i);
            for (int k = 0; k < 8; k++) grain(p[0], p[1] + 4, hasard.nextInt(81) - 40, -10 - hasard.nextInt(30), 0.6F, 0xC08A6A48, 1.5F, 140);
            if (tas.get(i) != voulue()) {
                Fabrication.son(SoundEvents.CHAIN_HIT, 0.7F, 0.5F);
                rate("Ce n'est pas la bonne pièce");
                return;
            }
            float px = p[0], py = p[1];
            tas.remove(i);
            places.remove(i);
            Fabrication.son(SoundEvents.ITEM_PICKUP, 1.2F, 0.4F);
            e.reussi(px, py);
        }

        @Override
        void suivant() {
            // on remue le tas : il faut chercher de nouveau
            melanger();
            neuf = 0;
        }

        @Override
        void animer(float dt) {
            neuf = Math.min(1, neuf + dt * 2.5F);
            int s = sous(e.mx, e.my);
            for (int i = 0; i < places.size(); i++) {
                float[] p = places.get(i);
                p[3] = Mth.lerp(Math.min(1, dt * 12), p[3], i == s ? 1 : 0);
                for (int k = 0; k < 2; k++) p[k] = Mth.lerp(Math.min(1, dt * 6), p[k], p[4 + k]);
            }
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 180, 420);
            piece(g, "plateau_tri", PLATEAU);
            for (int i = 0; i < tas.size(); i++) {
                float[] p = places.get(i);
                ForgeScene.ombre(g, p[0] + 3 + 3 * p[3], p[1] + 5 + 5 * p[3], 42, 24, 0.55F);
            }
            for (int i = 0; i < tas.size(); i++) {
                float[] p = places.get(i);
                tas.get(i).dessiner(g, p[0], p[1] - 8 * p[3], 150 + 6 * (p[1] - 90) / 10 + 50 * p[3], p[2], 1 + 0.12F * p[3]);
            }
            devant(g, 280, () -> {
                ForgeScene.ombre(g, CARTON[0] + 38, CARTON[1] + 34, 90, 54, 0.6F);
                piece(g, "carton", CARTON);
                ForgeScene.halo(g, CARTON[0] + 32, CARTON[1] + 23, 100, 80, 0xFFD890, 0.35F + 0.4F * (1 - neuf));
            });
            voulue().dessiner(g, CARTON[0] + 32, CARTON[1] + 23, 320, 40, 1.15F * neuf * (2 - neuf));
        }
    }

    private final class Redresser extends Mecaniques.Frapper {
        private final float[][] bosses = {{148, 106}, {224, 124}, {300, 106}};

        Redresser() {
            super(Bricolage.this, 2);
        }

        @Override
        float[] cible(int i) {
            return bosses[i];
        }

        @Override
        String consigne() {
            return "Frappe quand les cercles se touchent, 2 coups par bosse";
        }

        @Override
        void touche(float x, float y) {
            Fabrication.son(SoundEvents.ANVIL_LAND, 1.5F + 0.25F * enfonce, 0.18F);
            for (int i = 0; i < 16; i++) grain(x, y, hasard.nextInt(201) - 100, -20 - hasard.nextInt(80), 0.4F, hasard.nextBoolean() ? 0xFFFFC060 : 0xE0A04A20, 1.3F, 190);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 160, 380);
            piece(g, "tole", TOLE);
            for (int i = 0; i < 3; i++) {
                float k = 1 - enfonce(i), l = 58 + 8 * (1 - k), h = 44 * (0.55F + 0.45F * k);
                if (k <= 0) continue;
                ForgeScene.ombre(g, bosses[i][0] + 5 * k, bosses[i][1] + 5, 78, 40, 0.6F * k);
                ForgeScene.image(g, "metiers/bosse", bosses[i][0], bosses[i][1] + 17 - h / 2 - 3, l, h, 0, ForgeScene.voile(0xFFFFFF, Math.min(1, k * 2)), false);
            }
            float l = leve * leve * (3 - 2 * leve), haut = 13 * (1 - enfonce(Math.min(e.faits(), 2)));
            ForgeScene.outil(g, visX, visY - haut, 215, 6, ForgeScene.COUCHE, 1.12F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(38));
                q.translate(0, -15.7F / 16, 3.9F / 16);
                q.mulPose(Axis.XP.rotationDegrees(54 * l));
                q.translate(0, 11 / 16F, 0);
                q.mulPose(Axis.YP.rotationDegrees(-90));
                Modeles.MARTEAU.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
        }
    }

    /** Appuyer sur la chignole, ni trop ni trop peu, jusqu'à traverser. */
    private final class Percer extends Mecaniques.Tenir {
        private static final float[][] TROUS = {{165.8F, 124.3F}, {282.2F, 124.3F}};
        private float tour, x = TROUS[0][0];

        Percer() {
            super(Bricolage.this, 3.6F, 0.66F, 0.5F, 0.25F);
        }

        @Override
        float[] centre() {
            return TROUS[Math.min(e.faits(), 1)];
        }

        @Override
        String consigne() {
            return bon() ? "Bonne pression, continue" : tient ? "La pression monte" : "Maintiens pour appuyer sur la perceuse";
        }

        @Override
        String tropHaut() {
            return "Trop appuyé, la mèche casse";
        }

        @Override
        void animer(float dt) {
            x = Mth.lerp(Math.min(1, dt * 9), x, centre()[0]);
            boolean mord = valeur > 0.12F && e.faits() < e.coups();
            tour += dt * (mord ? 260 + 380 * valeur : 30);
            if (!mord) return;
            float[] c = centre();
            if (hasard.nextFloat() < dt * 34 * valeur) grain(c[0], c[1] - 1, hasard.nextInt(121) - 60, -16 - hasard.nextInt(46), 0.6F, bon() ? 0xFFE8E0D0 : 0xFFC08050, 1.5F, 170);
            if (valeur > 0.8F && hasard.nextFloat() < dt * 12) grain(c[0], c[1] - 4, hasard.nextInt(13) - 6, -22, 1.1F, 0x50504840, 11, -6);
            if (hasard.nextFloat() < dt * 9) Fabrication.son(SoundEvents.GRINDSTONE_USE, 1.3F + 0.6F * valeur, 0.08F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 172, 390);
            piece(g, "plaque_percer", PLAQUE);
            for (int i = 0; i < 2; i++) {
                float k = i < e.faits() ? 1 : i == e.faits() ? Mth.clamp(fait, 0, 1) : 0;
                if (k <= 0.02F) continue;
                rond(g, TROUS[i][0], TROUS[i][1], 5 + 5.5F * k, 0xFF8A8478);
                rond(g, TROUS[i][0], TROUS[i][1] + 0.6F, 3.6F + 5.4F * k, 0xFF0A0705);
                // les copeaux en bourrelet
                for (int s = 0; s < 14 * k; s++) {
                    double a = s * 2.4;
                    float r = 11 + s % 4 * 2.6F, px = TROUS[i][0] + r * (float) Math.cos(a), py = TROUS[i][1] + r * 0.74F * (float) Math.sin(a);
                    Dessin.arc(g, px, py, 2.4F, 1.1F, a, a + 3.6, s % 3 == 0 ? 0xFFF0E8DC : 0xFFA8A298);
                }
                g.flush();
            }
            float[] c = centre();
            float bas = e.faits() >= 2 ? -12 : -8 * (1 - Math.min(1, valeur * 6)) + 9 * fait, y = c[1] + bas, secoue = valeur * 0.8F * Mth.sin((float) (t * 60 % 6283));
            ForgeScene.ombre(g, x + 24, c[1] + 6, 80, 40, 0.45F);
            ForgeScene.outil(g, x + secoue, y, 230, 5, ForgeScene.COUCHE, 1.12F, q -> {
                q.mulPose(Axis.XP.rotationDegrees(82));
                q.pushPose();
                q.mulPose(Axis.YP.rotationDegrees(-tour));
                Modeles.MECHE.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
                q.popPose();
                Modeles.CHIGNOLE.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
                q.translate(1.6F / 16, 12.3F / 16, 0);
                q.mulPose(Axis.YP.rotationDegrees(62));
                q.mulPose(Axis.ZP.rotationDegrees(-tour * 0.45F));
                Modeles.ROUE.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
        }
    }

    /** Le rouleau tourne autour des deux montants, la bande monte. */
    private final class Bander extends Mecaniques.Tourner {
        private static final float RAYON = 58;

        Bander() {
            super(Bricolage.this, X, 104, 4.5F, 1.9F);
        }

        @Override
        String consigne() {
            return "Garde le clic et tourne autour, reste dans le vert";
        }

        @Override
        String tropVite() {
            return "Trop vite, la bande se déchire";
        }

        @Override
        void mord(float force) {
            if (hasard.nextInt(6) == 0) Fabrication.son(SoundEvents.WOOL_PLACE, 1.5F + hasard.nextFloat() * 0.3F, 0.2F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 164, 220);
            float part = e.faits() >= e.coups() ? 1 : (e.faits() + fait) / e.coups(), haut = Mth.lerp(part, 108, 52);
            float s = Mth.sin(angle), rx = X + RAYON * Mth.cos(angle), ry = haut + 0.74F * RAYON * s;
            boolean fini = e.faits() >= e.coups();
            ForgeScene.ombre(g, rx + 4, ry + 0.72F * (108 - haut) + 22, 60, 34, 0.4F);
            if (s < 0 && !fini) rouleau(g, rx, ry, haut, 110);
            devant(g, 150, () -> {
                piece(g, "montants", MONTANTS);
                if (part > 0.01F) {
                    float x0 = RUBAN[0], x1 = x0 + RUBAN[2], bas = RUBAN[1] + RUBAN[3];
                    morceau(g, "ruban", RUBAN, new float[][] {{x0, haut}, {x0, bas}, {x1, bas}, {x1, haut}}, 0, 0, 1);
                    // le dessus de la bande, d'où sortent les montants
                    rond(g, X, haut, 30, 0xFF7A6642);
                    rond(g, X, haut, 27, 0xFFB09A6C);
                    rond(g, X, haut, 23, 0xFF3A2E1C);
                    morceau(g, "montants", MONTANTS, new float[][] {{196, 37}, {196, haut + 7}, {252, haut + 7}, {252, 37}}, 0, 0, 1);
                }
            });
            if (s >= 0 && !fini) rouleau(g, rx, ry, haut, 230);
        }

        private void rouleau(GuiGraphics g, float x, float y, float haut, float z) {
            // la bande tendue entre le rouleau et les montants
            float tx = X - 28 * Mth.sin(angle), ty = haut + 21 * Mth.cos(angle);
            devant(g, z, () -> {
                Dessin.ligne(g, x, y + 3, tx, ty + 3, 13, 0xFF5E4C2E);
                Dessin.ligne(g, x, y, tx, ty, 11, 0xFFA8925E);
                Dessin.ligne(g, x, y - 3, tx, ty - 3, 2, 0xFFD6C496);
                g.flush();
            });
            outil(g, q -> {
                q.mulPose(Axis.XP.rotationDegrees(90));
                q.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(angle) * 1.6F));
                Modeles.ROULEAU.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            }, x, y + 6, z + 20, 5, 0, 0, 0, 0, 0);
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            if (!tient) fleches(g, t, 74);
            super.reperes(g, t);
        }
    }

    /** La corde passe autour de l'objet, puis se noue. */
    private final class Nouer extends Mecaniques.Suivre {
        Nouer() {
            super(Bricolage.this, 9, 300);
        }

        @Override
        float[][] trace(int i) {
            float[][] p = new float[61][];
            for (int k = 0; k <= 60; k++) {
                double a = k / 60.0;
                if (i == 0) {
                    // une boucle autour de l'objet, qui se croise en bas
                    double q = Math.PI * (0.62 + 1.76 * a);
                    p[k] = new float[] {X + 92 * (float) Math.cos(q), 116 + 44 * (float) Math.sin(q)};
                } else {
                    // le nœud : deux boucles couchées
                    double q = Math.PI * 2 * a;
                    p[k] = new float[] {X + 74 * (float) Math.sin(q), 116 + 36 * (float) Math.sin(2 * q)};
                }
            }
            return p;
        }

        @Override
        String consigne() {
            return tient ? "Suis les pointillés sans lâcher la corde" : "Prends la corde sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "La corde a glissé";
        }

        @Override
        String tropVite() {
            return "Trop vite, la corde s'emmêle";
        }

        @Override
        void avance(float x, float y) {
            if (hasard.nextInt(8) == 0) Fabrication.son(SoundEvents.LEASH_KNOT_PLACE, 1.3F, 0.25F);
            if (hasard.nextInt(6) == 0) grain(x, y, hasard.nextInt(31) - 15, -8, 0.6F, 0xD0C8A870, 1.1F, 60);
        }

        /** Une corde torsadée le long du tracé, jusqu'à la distance {@code d}. */
        private void corde(GuiGraphics g, float[][] p, float d) {
            float fait = 0;
            for (int i = 1; i < p.length && fait < d; i++) {
                float l = (float) Math.hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1]), k = Math.min(1, (d - fait) / l);
                float x1 = p[i - 1][0], y1 = p[i - 1][1], x2 = Mth.lerp(k, x1, p[i][0]), y2 = Mth.lerp(k, y1, p[i][1]), ux = (p[i][0] - x1) / l, uy = (p[i][1] - y1) / l;
                Dessin.ligne(g, x1 + 2 - ux, y1 + 5 - uy, x2 + 2 + ux, y2 + 5 + uy, 8, 0x40000000);
                Dessin.ligne(g, x1 - ux, y1 - uy, x2 + ux, y2 + uy, 8.4F, 0xFF3E2E18);
                Dessin.ligne(g, x1 - ux, y1 - uy, x2 + ux, y2 + uy, 6.6F, 0xFF97794A);
                for (float s = 0; s < l * k; s += 4) {
                    float cx = x1 + ux * s, cy = y1 + uy * s;
                    Dessin.ligne(g, cx - uy * 3 - ux * 1.6F, cy + ux * 3 - uy * 1.6F, cx + uy * 3 + ux * 1.6F, cy - ux * 3 + uy * 1.6F, 1.4F, 0xFFD2B47C);
                }
                fait += l;
            }
            g.flush();
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 128, 230);
            objet(g, X, Y, ForgeScene.COUCHE, 1);
            devant(g, 230, () -> {
                boolean fini = e.faits() >= e.coups();
                if (e.faits() >= 1) corde(g, trace(0), 9999);
                if (fini) corde(g, trace(1), 9999);
                else {
                    for (float d = fait + 6; d < total(); d += 9) {
                        float[] a = point(d), b = point(Math.min(total(), d + 5));
                        Dessin.ligne(g, a[0], a[1] + 1, b[0], b[1] + 1, 3.4F, 0x80000000);
                        Dessin.ligne(g, a[0], a[1], b[0], b[1], 2.2F, 0xE0F4EAD0);
                    }
                    g.flush();
                    corde(g, trace(), fait);
                    float[] p = point(fait);
                    // le bout de corde que l'on tient
                    float x = tient ? p[0] : Mth.lerp(0.25F, p[0], mx), y = tient ? p[1] : Mth.lerp(0.25F, p[1], my);
                    Dessin.disque(g, x + 1, y + 3, 7, 0x50000000);
                    Dessin.disque(g, x, y, 6.4F, 0xFF3E2E18);
                    Dessin.disque(g, x, y, 5, 0xFFB89A62);
                    Dessin.disque(g, x - 1, y - 1.4F, 2.4F, 0xFFE8D2A0);
                    g.flush();
                }
            });
        }
    }
}
