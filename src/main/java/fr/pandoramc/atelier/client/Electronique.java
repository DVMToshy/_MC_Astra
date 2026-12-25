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

/** L'établi d'électronique : dénuder trois fils, placer les composants, les souder, brancher les fils par couleur, puis régler le signal. */
final class Electronique extends Etabli {
    private static final float[] CABLE = {62, 78, 295, 64}, GAINE = {63, 93, 290, 24}, CARTE = {80, 74, 288, 86}, BAC = {8, 78, 60, 63}, BORNIERS = {79, 64, 290, 100}, ECRAN = {94, 48, 260, 123};
    /** Le milieu des trois composants, puis les pastilles à souder. */
    private static final float[][] PLACES = {{147.7F, 103.6F}, {228, 103.6F}, {302.3F, 103.6F}}, PASTILLES = {{142.6F, 137.7F}, {228.3F, 137.7F}, {307.5F, 137.7F}};
    private static final Modeles[] COMPOSANTS = {Modeles.PUCE, Modeles.CONDENSATEUR, Modeles.RESISTANCE};
    private static final float[] TAILLES = {6.4F, 7.4F, 6.2F};
    private static final int[] FILS = {0xD8402C, 0xE8C030, 0x3E8AD8, 0x9A9A9A};

    Electronique(Fabrication f) {
        super(f, Dossier.ELECTRONIQUE);
    }

    @Override
    Jeu creer(String etape) {
        return switch (etape) {
            case "denuder" -> new Denuder();
            case "composants" -> new Placer();
            case "souder" -> new Souder();
            case "cabler" -> new Cabler();
            default -> new Tester();
        };
    }

    private static void decor(GuiGraphics g, float ombre) {
        ForgeScene.decor(g, "metiers/electronique", 1);
        ForgeScene.ombre(g, X + 8, ombre, 380, 80, 0.7F);
    }

    private static void debout(GuiGraphics g, Modeles m, float x, float y, float z, float taille) {
        outil(g, q -> {
            q.mulPose(Axis.XP.rotationDegrees(90));
            m.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
        }, x, y, z, taille, 0, 0, 0, 0, 0);
    }

    private static int melange(int a, int b, float k) {
        int c = 0;
        for (int d = 0; d <= 16; d += 8) c |= Math.round(Mth.lerp(k, a >> d & 255, b >> d & 255)) << d;
        return c;
    }

    private void etincelles(float x, float y, int n, int couleur) {
        for (int i = 0; i < n; i++) grain(x, y, hasard.nextInt(181) - 90, -20 - hasard.nextInt(90), 0.35F, couleur, 1, 190);
    }

    /** Les pinces mordent la gaine et la tirent, sans arracher le cuivre. */
    private final class Denuder extends Mecaniques.Suivre {
        private static final float DEBUT = 246, FIN = 352, AXE = 105;
        private float arrive = 1;

        Denuder() {
            super(Electronique.this, 9, 110);
        }

        @Override
        float[][] trace(int i) {
            return new float[][] {{DEBUT - 18 * i, AXE}, {FIN - 18 * i, AXE}};
        }

        @Override
        String consigne() {
            return tient ? "Tire la gaine doucement, bien droit" : "Prends la gaine sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "La pince a dérapé";
        }

        @Override
        String tropVite() {
            return "Trop vite, le cuivre casse";
        }

        @Override
        void suivant() {
            super.suivant();
            arrive = 0;
        }

        @Override
        void animer(float dt) {
            arrive = Math.min(1, arrive + dt * 2.6F);
        }

        @Override
        void avance(float x, float y) {
            if (hasard.nextInt(6) == 0) Fabrication.son(SoundEvents.WOOL_HIT, 1.7F, 0.25F);
            if (hasard.nextInt(3) == 0) grain(x, y, hasard.nextInt(31) - 15, -10 - hasard.nextInt(20), 0.5F, 0xFF000000 | FILS[Math.min(e.faits(), 2)], 1.3F, 130);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 126);
            int n = Math.min(e.faits(), 2);
            // les fils finis attendent en haut
            for (int i = 0; i < e.faits(); i++) {
                float y = 62 + 9 * i;
                Dessin.ligne(g, 70, y + 2, 320, y + 2, 5, 0x60000000);
                Dessin.ligne(g, 290, y, 330, y, 3, 0xFFD88A50);
                Dessin.ligne(g, 70, y, 290, y, 6, 0xFF000000 | melange(FILS[i], 0, 0.3F));
                Dessin.ligne(g, 70, y - 1.4F, 290, y - 1.4F, 1.6F, 0xFF000000 | melange(FILS[i], 0xFFFFFF, 0.35F));
            }
            g.flush();
            boolean dernier = e.faits() >= e.coups();
            float glisse = -300 * (1 - arrive) * (1 - arrive), debut = trace()[0][0], tire = dernier ? total() : fait;
            float[] c = GAINE.clone();
            c[0] += glisse;
            float[] base = CABLE.clone();
            base[0] += glisse * 0.2F;
            piece(g, "cable_base", base);
            ForgeScene.Lot lot = new ForgeScene.Lot(g, "metiers/cable_gaine", false);
            int couleur = 0xFF000000 | FILS[n];
            float a = c[0] + 46, b = debut + glisse, d = c[0] + c[2], h = c[1] + c[3];
            lot.morceau(c, new float[][] {{a, c[1]}, {a, h}, {b, h}, {b, c[1]}}, 0, 0, couleur);
            if (!dernier) lot.morceau(c, new float[][] {{b, c[1]}, {b, h}, {d, h}, {d, c[1]}}, tire, 0, couleur);
            lot.fin();
            // l'entaille, et le cuivre qui brille
            Dessin.ligne(g, b, c[1] + 1, b, h - 1, 1.4F, 0xA0000000);
            g.flush();
            if (tire > 4) ForgeScene.halo(g, b + tire / 2, AXE, tire + 20, 40, 0xFFB070, 0.35F);
            float[] p = point(fait);
            float x = tient || fait > 0 ? p[0] : mx, y = tient || fait > 0 ? AXE : my;
            ForgeScene.ombre(g, x + 14, y + 34, 60, 70, 0.4F);
            outil(g, Modeles.PINCE_DENUDER, x + 3, y + 6, 240, 5.6F, 186, 12, 0, 3, 0);
        }
    }

    /** Une pièce différente pour chaque place de la carte. */
    private final class Placer extends Mecaniques.Poser {
        private float enfonce;

        Placer() {
            super(Electronique.this, BAC[0] + 30, BAC[1] + 26, 29, 5);
        }

        @Override
        float[] cible(int i) {
            return PLACES[Math.min(i, 2)];
        }

        @Override
        String consigne() {
            return porte ? "Pose la pièce juste sur son dessin" : "Prends une pièce dans le bac";
        }

        @Override
        String aCote() {
            return "Les pattes sont pliées";
        }

        @Override
        void pose(float x, float y) {
            enfonce = 1;
            etincelles(x, y, 8, 0xFFE8F0C0);
        }

        @Override
        void animer(float dt) {
            enfonce = Math.max(0, enfonce - dt * 5);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 160);
            piece(g, "carte", CARTE);
            ForgeScene.ombre(g, BAC[0] + 38, BAC[1] + 46, 90, 50, 0.6F);
            piece(g, "bac_composants", BAC);
            for (int i = 0; i < posees.size(); i++) composant(g, i, i == posees.size() - 1 ? 8 * enfonce : 0);
            int n = Math.min(e.faits(), 2);
            if (e.faits() >= 3) return;
            if (porte) {
                ForgeScene.ombre(g, mx + 7, my + 14, 66, 34, 0.45F);
                debout(g, COMPOSANTS[n], mx, my - 6, 220, TAILLES[n]);
                outil(g, Modeles.PINCE, mx, my - 16, 300, 6, 200, 4, 0, 0, 0);
            } else {
                debout(g, COMPOSANTS[n], BAC[0] + 30, BAC[1] + 24 - 3 * Mth.sin((float) (t * 3 % 6283)), 180, TAILLES[n] * 0.72F);
                outil(g, Modeles.PINCE, mx, my, 300, 6, 200, 4, 0, 0, 0);
            }
        }
    }

    private static void composant(GuiGraphics g, int i, float haut) {
        ForgeScene.ombre(g, PLACES[i][0] + 5, PLACES[i][1] + 6, 70, 34, 0.6F);
        debout(g, COMPOSANTS[i], PLACES[i][0], PLACES[i][1] - haut, 160, TAILLES[i]);
    }

    /** L'étain fond tant que le fer touche : une goutte ni trop petite, ni trop grosse. */
    private final class Souder extends Mecaniques.Doser {
        private final float[][] zones = new float[3][];
        private float x = PASTILLES[0][0];

        Souder() {
            super(Electronique.this, 0.5F);
            for (int i = 0; i < 3; i++) {
                float z = 0.5F + hasard.nextFloat() * 0.28F;
                zones[i] = new float[] {z, z + 0.13F - 0.015F * i};
            }
        }

        @Override
        float[] zone(int i) {
            return zones[i];
        }

        @Override
        float[] centre() {
            return PASTILLES[Math.min(e.faits(), 2)];
        }

        @Override
        String consigne() {
            return tient ? "Lâche un peu avant le vert, l'étain fond encore" : dose > 0.02F ? "Encore un petit peu" : "Maintiens le fer sur la pastille";
        }

        @Override
        String tropPlein() {
            return "Trop chaud, la piste est brûlée";
        }

        @Override
        void tombe(float force) {
            float[] c = centre();
            if (hasard.nextInt(4) == 0) grain(c[0], c[1] - 8, hasard.nextInt(17) - 8, -26 - hasard.nextInt(20), 1.3F, 0x50E8E8F0, 10, -8);
            if (hasard.nextInt(3) == 0) etincelles(c[0], c[1] - 2, 1, 0xFFFFC060);
            if (hasard.nextInt(7) == 0) Fabrication.son(SoundEvents.LAVA_EXTINGUISH, 1.9F, 0.06F);
        }

        @Override
        void animer(float dt) {
            x = Mth.lerp(Math.min(1, dt * 9), x, centre()[0]);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 160);
            piece(g, "carte", CARTE);
            for (int i = 0; i < 3; i++) composant(g, i, 0);
            for (int i = 0; i < 3; i++) {
                float v = i < e.faits() ? 0.7F : i == e.faits() ? dose : 0;
                if (v > 0.03F) goutte(g, PASTILLES[i], v, i == e.faits() ? 1 : 0);
            }
            float[] c = centre();
            float leve = 8 * (1 - coule);
            ForgeScene.halo(g, c[0], c[1] - 3, 90, 70, 0xFF9030, 0.7F * coule);
            ForgeScene.ombre(g, x + 40, c[1] + 6, 90, 40, 0.35F);
            // le fil d'étain, puis le fer
            devant(g, 230, () -> {
                float bx = x - 4, by = c[1] - 3 - leve;
                Dessin.ligne(g, bx, by, bx - 40, by - 30, 2.4F, 0xFF6A7074);
                Dessin.ligne(g, bx, by - 0.7F, bx - 40, by - 30.7F, 1, 0xFFE4ECEE);
                g.flush();
            });
            outil(g, Modeles.FER_SOUDER, x + 3, c[1] - 4 - leve, 250, 5.4F, 226 + 2 * Mth.sin((float) (t * 3 % 6283)), 22, 0, 0, 0);
            devant(g, 340, () -> ForgeScene.halo(g, x + 4, c[1] - 6 - leve, 22, 20, 0xFF7020, 0.55F + 0.4F * coule));
        }

        /** La goutte d'étain, encore rouge au milieu quand elle est chaude. */
        private void goutte(GuiGraphics g, float[] c, float v, float chaude) {
            float r = 4 + 8 * v;
            g.pose().pushPose();
            g.pose().translate(c[0], c[1] - 1, 0);
            g.pose().scale(1, 0.8F, 1);
            Dessin.disque(g, 1, 2.5F, r + 0.6F, 0x90000000);
            Dessin.disque(g, 0, 0, r, 0xFF6E7880);
            Dessin.disque(g, -r * 0.1F, -r * 0.14F, r * 0.8F, 0xFF9CA8B0);
            Dessin.disque(g, -r * 0.24F, -r * 0.3F, r * 0.42F, 0xFFD8E2E8);
            Dessin.disque(g, -r * 0.32F, -r * 0.4F, r * 0.16F, 0xFFFFFFFF);
            g.flush();
            g.pose().popPose();
            if (chaude > 0) ForgeScene.halo(g, c[0], c[1], r * 3.4F, r * 2.8F, 0xFF6A20, 0.55F * chaude * (0.4F + 0.6F * coule));
        }
    }

    /** Chaque fil va sur la borne de sa couleur ; à droite, les couleurs sont mélangées, avec une borne de trop. */
    private final class Cabler extends Jeu {
        private static final float[][] GAUCHE = {{114.4F, 75.9F}, {109.5F, 97.7F}, {104.1F, 121.5F}}, DROITE = {{332.3F, 70.6F}, {336.5F, 89}, {341, 108.9F}, {345.9F, 130.5F}};
        private static final float DY = 8;
        /** Couleur de chaque borne, de haut en bas. */
        private final List<Integer> gauche = new ArrayList<>(List.of(0, 1, 2)), droite = new ArrayList<>(List.of(0, 1, 2, 3));
        private final boolean[] faits = new boolean[3];
        private int pris = -1;
        private float vibre;

        Cabler() {
            super(Electronique.this);
            Collections.shuffle(gauche, hasard);
            // au moins un croisement
            do Collections.shuffle(droite, hasard);
            while (droite.indexOf(gauche.get(0)) < droite.indexOf(gauche.get(1)) && droite.indexOf(gauche.get(1)) < droite.indexOf(gauche.get(2)));
        }

        private int borne(float[][] bornes, float x, float y) {
            for (int i = 0; i < bornes.length; i++) if (Math.hypot(x - bornes[i][0], y - DY - bornes[i][1]) < 11.5F) return i;
            return -1;
        }

        @Override
        String consigne() {
            return pris >= 0 ? "Branche-le sur la même couleur, à droite" : "Tire chaque fil vers sa couleur";
        }

        @Override
        void presser(float x, float y) {
            if (pris >= 0) {
                brancher(x, y);
                return;
            }
            int i = borne(GAUCHE, x, y);
            if (i < 0 || faits[i]) return;
            pris = i;
            Fabrication.son(SoundEvents.ITEM_PICKUP, 1.4F, 0.3F);
        }

        @Override
        void relacher() {
            // glisser puis lâcher, ou deux clics
            if (pris >= 0 && borne(GAUCHE, e.mx, e.my) != pris) brancher(e.mx, e.my);
        }

        private void brancher(float x, float y) {
            int b = borne(DROITE, x, y), fil = pris;
            pris = -1;
            if (b < 0) return;
            float bx = DROITE[b][0], by = DROITE[b][1] + DY;
            if (droite.get(b).equals(gauche.get(fil))) {
                faits[fil] = true;
                etincelles(bx, by, 14, 0xFFA0E8FF);
                e.reussi(bx, by);
            } else {
                vibre = 1;
                e.choc = 1;
                etincelles(bx, by, 34, 0xFFFFF0A0);
                for (int i = 0; i < 5; i++) grain(bx, by, hasard.nextInt(21) - 10, -20, 1.2F, 0x60303030, 12, -8);
                Fabrication.son(SoundEvents.FIRECHARGE_USE, 1.8F, 0.25F);
                rate("Mauvaise borne, court-circuit");
            }
        }

        @Override
        void animer(float dt) {
            vibre = Math.max(0, vibre - dt * 3);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 170);
            piece(g, "borniers", new float[] {BORNIERS[0], BORNIERS[1] + DY, BORNIERS[2], BORNIERS[3]});
            for (int i = 0; i < 3; i++) bague(g, GAUCHE[i], gauche.get(i));
            for (int i = 0; i < 4; i++) bague(g, DROITE[i], droite.get(i));
            for (int i = 0; i < 3; i++) if (faits[i]) {
                float[] b = DROITE[droite.indexOf(gauche.get(i))];
                fil(g, GAUCHE[i][0], GAUCHE[i][1] + DY, b[0], b[1] + DY, gauche.get(i), 14 + 5 * i);
                // le courant passe
                float p = (float) (t * 0.8 % 1);
                float[] q = courbe(GAUCHE[i][0], GAUCHE[i][1] + DY, b[0], b[1] + DY, 14 + 5 * i, p);
                ForgeScene.halo(g, q[0], q[1], 26, 22, 0xC0F0FF, 0.7F);
            }
            for (int i = 0; i < 3; i++) if (faits[i]) {
                float[] b = DROITE[droite.indexOf(gauche.get(i))];
                debout(g, Modeles.FICHE, b[0], b[1] + DY, 170, 5);
            }
            for (int i = 0; i < 3; i++) debout(g, Modeles.FICHE, GAUCHE[i][0], GAUCHE[i][1] + DY, 170, 5);
            if (pris >= 0) devant(g, 260, () -> fil(g, GAUCHE[pris][0], GAUCHE[pris][1] + DY - 14, mx, my - 16, gauche.get(pris), 22));
            if (pris >= 0) debout(g, Modeles.FICHE, mx, my, 280, 5.6F);
            if (vibre > 0) devant(g, 300, () -> ForgeScene.halo(g, X, Y, 460, 260, 0xE8F4FF, 0.5F * vibre * vibre));
        }

        private void bague(GuiGraphics g, float[] b, int couleur) {
            g.pose().pushPose();
            g.pose().translate(b[0], b[1] + DY, 0);
            g.pose().scale(1, 0.76F, 1);
            Dessin.anneau(g, 0, 0, 12.6F, 4.6F, 0xFF000000 | melange(FILS[couleur], 0, 0.35F), 0);
            Dessin.anneau(g, 0, -0.8F, 12.4F, 2.6F, 0xFF000000 | FILS[couleur], 0);
            g.flush();
            g.pose().popPose();
        }

        /** Le point du fil à la part {@code k} : il pend un peu. */
        private float[] courbe(float x1, float y1, float x2, float y2, float pend, float k) {
            return new float[] {Mth.lerp(k, x1, x2), Mth.lerp(k * k * (3 - 2 * k), y1, y2) + pend * 4 * k * (1 - k)};
        }

        private void fil(GuiGraphics g, float x1, float y1, float x2, float y2, int couleur, float pend) {
            int c = FILS[couleur];
            for (int couche = 0; couche < 4; couche++) {
                float[] a = {x1, y1};
                float dy = couche == 0 ? 6 : couche == 3 ? -1.4F : 0;
                for (int i = 1; i <= 24; i++) {
                    float[] b = courbe(x1, y1, x2, y2, pend, i / 24F);
                    Dessin.ligne(g, a[0], a[1] + dy, b[0], b[1] + dy, new float[] {7, 6.4F, 4.8F, 1.3F}[couche],
                            couche == 0 ? 0x50000000 : 0xFF000000 | (couche == 1 ? melange(c, 0, 0.55F) : couche == 2 ? c : melange(c, 0xFFFFFF, 0.5F)));
                    a = b;
                }
            }
            g.flush();
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            float bat = 0.5F + 0.5F * Mth.sin((float) (t * 5 % 6283));
            for (int i = 0; i < 3; i++) if (pris < 0 && !faits[i]) ForgeScene.cercle(g, GAUCHE[i][0], GAUCHE[i][1] + DY, 14 + 3 * bat, 2, CRAIE, 1);
            int b = pris < 0 ? -1 : borne(DROITE, e.mx, e.my);
            if (b >= 0) ForgeScene.cercle(g, DROITE[b][0], DROITE[b][1] + DY, 16, 2.4F, CRAIE, 1);
        }
    }

    /** L'écran montre le bon signal en pointillés : la souris règle le sien, de gauche à droite et de haut en bas. */
    private final class Tester extends Jeu {
        private static final float X0 = 126, X1 = 279, Y0 = 66, Y1 = 150, MILIEU = 108;
        private float ondes, ample, onde = 2, haut = 12, temps, pret;

        Tester() {
            super(Electronique.this);
            tirer();
        }

        /** Un signal différent à chaque fois, loin du réglage du moment. */
        private void tirer() {
            float o, a;
            do {
                o = 1.3F + hasard.nextFloat() * 2.6F;
                a = 11 + hasard.nextFloat() * 22;
            } while (Math.abs(o - ondes) < 0.8F || Math.abs(a - ample) < 6);
            ondes = o;
            ample = a;
        }

        @Override
        void suivant() {
            tirer();
        }

        /** De 0 (rien à voir) à 1 (superposés). */
        private float accord() {
            return Mth.clamp(1 - (Math.abs(onde - ondes) / 1.3F + Math.abs(haut - ample) / 17), 0, 1);
        }

        private boolean bon() {
            return accord() > 0.82F;
        }

        @Override
        String consigne() {
            return bon() ? "C'est aligné, clique pour valider" : "Bouge la souris pour superposer les deux courbes";
        }

        @Override
        void presser(float x, float y) {
            if (pret < 0.3F) return;
            if (bon()) {
                etincelles(X, MILIEU, 20, 0xFF90FFB0);
                Fabrication.son(SoundEvents.NOTE_BLOCK_BIT.value(), 1.6F, 0.5F);
                e.reussi((X0 + X1) / 2, MILIEU);
            } else rate("Le signal n'est pas bon");
        }

        @Override
        void animer(float dt) {
            temps += dt;
        }

        @Override
        void avancer(float dt, float mx, float my) {
            pret += dt;
            onde = Mth.lerp(Math.min(1, dt * 9), onde, Mth.clamp(1 + 3.2F * (mx - 110) / 228, 1, 4.2F));
            haut = Mth.lerp(Math.min(1, dt * 9), haut, Mth.clamp(36 - 28 * (my - 66) / 100, 7, 36));
        }

        private float y(float x, float o, float a) {
            double k = (x - (X0 + X1) / 2) / (X1 - X0);
            return MILIEU - a * (float) Math.sin(k * o * Math.PI * 2 + temps * 2.2F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 176);
            piece(g, "oscillo", new float[] {ECRAN[0], ECRAN[1] + 7, ECRAN[2], ECRAN[3]});
            float k = accord();
            boolean bon = bon();
            for (float x = X0; x < X1 - 3; x += 7) Dessin.ligne(g, x, y(x, ondes, ample), x + 4, y(x + 4, ondes, ample), 1.8F, 0xE0F0E0A0);
            int c = bon ? 0xFFB0FFC8 : 0xFF3EE080;
            for (int couche = 0; couche < 2; couche++) for (float x = X0; x < X1 - 1; x += 2) Dessin.ligne(g, x, y(x, onde, haut), x + 2.2F, y(x + 2.2F, onde, haut), couche == 0 ? 5 : 2, couche == 0 ? 0x4040FF90 : c);
            // la ligne de balayage
            float b = Mth.lerp((float) (t * 0.45 % 1), X0, X1);
            Dessin.ligne(g, b, Y0 + 1, b, Y1 - 1, 1.2F, 0x4060FFA0);
            g.flush();
            ForgeScene.halo(g, (X0 + X1) / 2, MILIEU, 210, 130, 0x30FF80, 0.22F + 0.3F * k * k);
            bouton(g, 318, 78, (onde - 1) / 3.2F);
            bouton(g, 318, 113, (haut - 7) / 29);
            if (bon) ForgeScene.halo(g, 318, 147, 60, 44, 0x60FF60, 0.9F);
            Dessin.disque(g, 318, 147, 5, bon ? 0xFF90FF80 : 0xFF6A1410);
            g.flush();
        }

        private void bouton(GuiGraphics g, float x, float y, float v) {
            double a = Math.PI * (0.75 + 1.5 * Mth.clamp(v, 0, 1));
            Dessin.disque(g, x + 1.5F, y + 2.5F, 13, 0x80000000);
            Dessin.disque(g, x, y, 13, 0xFF15171A);
            Dessin.disque(g, x - 0.6F, y - 1, 11, 0xFF2E3236);
            Dessin.disque(g, x - 1, y - 1.6F, 8, 0xFF3E4449);
            for (int i = 0; i <= 8; i++) {
                double q = Math.PI * (0.75 + 1.5 * i / 8);
                Dessin.ligne(g, x + 14.5F * (float) Math.cos(q), y + 14.5F * (float) Math.sin(q), x + 17 * (float) Math.cos(q), y + 17 * (float) Math.sin(q), 1.2F, 0xD0201A14);
            }
            Dessin.ligne(g, x + 3 * (float) Math.cos(a), y + 3 * (float) Math.sin(a), x + 11 * (float) Math.cos(a), y + 11 * (float) Math.sin(a), 2.4F, 0xFFFFE8B0);
            g.flush();
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            ForgeScene.jauge(g, accord(), 0.82F, 1, false, t);
        }
    }
}
