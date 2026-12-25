package fr.pandoramc.atelier.client;

import com.mojang.math.Axis;

import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** L'établi du mécanicien : dérouiller la pièce, monter les engrenages, visser le couvercle, serrer les boulons, puis lancer le moteur. */
final class Mecanique extends Etabli {
    private static final float[] CARTER = {76, 61, 296, 103}, COUVERCLE = {84, 77, 280, 84}, CULASSE = {59, 72, 286, 86}, MOTEUR = {89, 37, 264, 139};
    private static final float[][] AXES = {{146, 103}, {224, 103}, {297, 103}}, VIS = {{135.2F, 117.3F}, {224, 117.3F}, {312.8F, 117.3F}}, BOULONS = {{112.7F, 100}, {202, 100}, {291.3F, 100}};
    /** Taille des trois engrenages, pour que les dents se touchent. */
    private static final float[] ROUES = {6.4F, 5.1F, 5.7F};

    Mecanique(Fabrication f) {
        super(f, Dossier.MECANICIEN);
    }

    @Override
    Jeu creer(String etape) {
        return switch (etape) {
            case "degripper" -> new Degripper();
            case "engrenages" -> new Monter();
            case "visser" -> new Visser();
            case "serrer" -> new Serrer();
            default -> new Demarrer();
        };
    }

    private static void decor(GuiGraphics g, float ombre) {
        ForgeScene.decor(g, "metiers/mecanicien", 1);
        ForgeScene.ombre(g, X + 8, ombre, 390, 84, 0.75F);
    }

    private static void debout(GuiGraphics g, Modeles m, float x, float y, float z, float taille, float tour) {
        outil(g, q -> {
            q.mulPose(Axis.XP.rotationDegrees(90));
            q.mulPose(Axis.YP.rotationDegrees(tour));
            m.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
        }, x, y, z, taille, 0, 0, 0, 0, 0);
    }

    private void etincelles(float x, float y, int n) {
        for (int i = 0; i < n; i++) grain(x, y, hasard.nextInt(201) - 100, -20 - hasard.nextInt(80), 0.35F, 0xFFFFC868, 1, 190);
    }

    private final class Degripper extends Mecaniques.Frotter {
        Degripper() {
            super(Mecanique.this, 18, 60, 40, 17, 64);
        }

        @Override
        String consigne() {
            return "Garde le clic et frotte toute la rouille";
        }

        @Override
        void frotte(float x, float y, float d) {
            for (int i = 0; i < 2; i++) grain(x + hasard.nextInt(17) - 8, y, hasard.nextInt(91) - 45, -10 - hasard.nextInt(40), 0.6F, hasard.nextInt(3) == 0 ? 0xFFFFB050 : 0xE0A04A20, 1.4F, 150);
            if (hasard.nextInt(5) == 0) grain(x, y, hasard.nextInt(21) - 10, -10, 1, 0x48A05A30, 11, -4);
            if (hasard.nextInt(5) == 0) Fabrication.son(SoundEvents.BRUSH_GRAVEL, 1.3F + hasard.nextFloat() * 0.4F, 0.4F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 124);
            objet(g, X, Y, ForgeScene.COUCHE, 1);
            taches(g, "rouille", 46, 40, 1);
            float p = (float) (t * 0.5 % 1), fait = 1 - reste();
            ForgeScene.surLaPiece(g, () -> ForgeScene.image(g, "halo", X - 130 + 260 * p, Y, 50, 260, 0.5F, ForgeScene.voile(0xFFF6E0, 0.6F * fait), true));
            float x = e.mx, y = e.my;
            ForgeScene.ombre(g, x + 12, y + 8, 80, 34, 0.45F);
            ForgeScene.outil(g, x + 4, y, 290, 5, ForgeScene.COUCHE + (tient ? 4 : 10), 1.1F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(48));
                q.mulPose(Axis.XP.rotationDegrees(-22));
                q.mulPose(Axis.YP.rotationDegrees(180));
                q.translate(0, -4.6F / 16, 0);
                Modeles.BROSSE.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
        }
    }

    /** Chaque roue posée entraîne les autres. */
    private final class Monter extends Mecaniques.Poser {
        private float tour, elan;

        Monter() {
            super(Mecanique.this, 36, 122, 30, 5);
        }

        @Override
        float[] cible(int i) {
            return AXES[Math.min(i, 2)];
        }

        @Override
        String consigne() {
            return porte ? "Enfile la roue bien au milieu de l'axe" : "Prends l'engrenage à gauche";
        }

        @Override
        String aCote() {
            return "Les dents sautent, la roue est mal mise";
        }

        @Override
        void pose(float x, float y) {
            elan = 1;
            etincelles(x, y, 10);
            Fabrication.son(SoundEvents.CHAIN_PLACE, 0.8F, 0.6F);
        }

        @Override
        void animer(float dt) {
            elan = Math.max(posees.size() >= 3 ? 1 : 0.12F, elan - dt * 0.8F);
            tour += dt * 150 * elan * (posees.isEmpty() ? 0 : 1);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 160);
            piece(g, "carter", CARTER);
            for (int i = 0; i < posees.size(); i++) {
                ForgeScene.ombre(g, AXES[i][0] + 4, AXES[i][1] + 7, 15 * ROUES[i], 11 * ROUES[i], 0.55F);
                debout(g, Modeles.ENGRENAGE, AXES[i][0], AXES[i][1], 150 + 4 * i, ROUES[i], i % 2 == 0 ? tour : 11.25F - tour);
            }
            if (e.faits() >= 3) return;
            int n = e.faits();
            if (!porte) {
                ForgeScene.ombre(g, 42, 132, 15 * ROUES[n] * 0.8F, 11 * ROUES[n] * 0.8F, 0.6F);
                debout(g, Modeles.ENGRENAGE, 36, 122, 200, ROUES[n] * 0.8F, 20);
            } else {
                ForgeScene.ombre(g, mx + 8, my + 16, 15 * ROUES[n], 11 * ROUES[n], 0.45F);
                debout(g, Modeles.ENGRENAGE, mx, my - 7, 220, ROUES[n], 6);
            }
        }
    }

    /** Tourner dans le sens des aiguilles d'une montre : la vis descend. */
    private final class Visser extends Mecaniques.Tourner {
        private float x = VIS[0][0];

        Visser() {
            super(Mecanique.this, X, VIS[0][1], 3.6F, 2);
        }

        @Override
        float milieuX() {
            return VIS[Math.min(e.faits(), 2)][0];
        }

        @Override
        int sens() {
            return 1;
        }

        @Override
        String consigne() {
            return "Garde le clic et tourne autour de la vis, vers la droite";
        }

        @Override
        String tropVite() {
            return "Trop vite, le tournevis ripe";
        }

        @Override
        void mord(float force) {
            if (hasard.nextInt(6) == 0) Fabrication.son(SoundEvents.CHAIN_STEP, 1.5F + hasard.nextFloat() * 0.3F, 0.3F);
            if (hasard.nextInt(5) == 0) grain(milieuX(), y, hasard.nextInt(61) - 30, -20 - hasard.nextInt(20), 0.4F, 0xFFD8D0C0, 1, 160);
        }

        @Override
        void animer(float dt) {
            x = Mth.lerp(Math.min(1, dt * 9), x, milieuX());
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 158);
            piece(g, "couvercle", COUVERCLE);
            float tour = -(float) Math.toDegrees(angle);
            for (int i = 0; i < 3; i++) {
                float k = i < e.faits() ? 0 : i > e.faits() ? 1 : 1 - fait;
                ForgeScene.ombre(g, VIS[i][0] + 4 * k, VIS[i][1] + 3, 30, 18, 0.6F);
                // la tige disparaît dans le trou
                float haut = 20 * k;
                outil(g, q -> {
                    q.scale(1, 1, 0.24F + 0.76F * k);
                    q.mulPose(Axis.XP.rotationDegrees(90));
                    q.mulPose(Axis.YP.rotationDegrees(tour));
                    Modeles.VIS.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
                }, VIS[i][0], VIS[i][1] - haut, 160, 6, 0, 0, 0, 0, 0);
            }
            float haut = e.faits() >= 3 ? 8 : 20 * (1 - fait) + 5 + (tient ? 0 : 6);
            ForgeScene.outil(g, x, VIS[0][1] - haut, 230, 5.2F, ForgeScene.COUCHE, 1.12F, q -> {
                q.mulPose(Axis.XP.rotationDegrees(76));
                q.mulPose(Axis.ZP.rotationDegrees(4 * Mth.sin(angle)));
                q.mulPose(Axis.YP.rotationDegrees(tour));
                Modeles.TOURNEVIS.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            if (!tient) fleches(g, t, 40);
            super.reperes(g, t);
        }
    }

    /** La clé tire jusqu'au bon serrage, chaque boulon est plus délicat. */
    private final class Serrer extends Mecaniques.Levier {
        private final float[][] zones = new float[3][];
        private float x = BOULONS[0][0];
        private int cran;

        Serrer() {
            super(Mecanique.this);
            for (int i = 0; i < 3; i++) {
                float z = 0.5F + hasard.nextFloat() * 0.26F;
                zones[i] = new float[] {z, z + 0.16F - 0.02F * i};
            }
        }

        @Override
        float[] zone(int i) {
            return zones[i];
        }

        @Override
        String consigne() {
            return tient ? "Lâche dès que c'est dans le vert" : "Maintiens et tire la clé vers le bas";
        }

        @Override
        String tropFort() {
            return "Trop serré, le filetage casse";
        }

        @Override
        float[] centre() {
            float[] c = BOULONS[Math.min(e.faits(), 2)];
            e.choc = 1;
            etincelles(c[0], c[1], 14);
            Fabrication.son(SoundEvents.ANVIL_PLACE, 1.9F, 0.15F);
            return c;
        }

        @Override
        void animer(float dt) {
            super.animer(dt);
            x = Mth.lerp(Math.min(1, dt * 9), x, BOULONS[Math.min(e.faits(), 2)][0]);
            int c = (int) (force * 12);
            if (tient && c != cran) Fabrication.son(SoundEvents.LEVER_CLICK, 1.2F + force * 0.7F, 0.35F);
            cran = c;
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 156);
            piece(g, "culasse", CULASSE);
            for (int i = 0; i < 3; i++) {
                ForgeScene.ombre(g, BOULONS[i][0] + 3, BOULONS[i][1] + 4, 44, 28, 0.6F);
                debout(g, Modeles.BOULON, BOULONS[i][0], BOULONS[i][1] - (i < e.faits() ? 0 : i == e.faits() ? 4 * (1 - force) : 4), 160, 7.4F, i == e.faits() ? -76 * force : 12 * i);
            }
            float cap = -58 - 76 * force;
            float bx = x + 60 * Mth.cos((float) Math.toRadians(-cap - 90)), by = 108 + 44 * Mth.sin((float) Math.toRadians(-cap - 90));
            ForgeScene.ombre(g, bx, by + 8, 110, 50, 0.4F);
            outil(g, Modeles.CLE, x, 93, 230, 5, cap, 0, 0, 0, 0);
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            super.reperes(g, t);
            if (tient) return;
            float p = (float) (t * 0.9 % 1), cx = Math.min(x + 92, 374);
            for (int i = 0; i < 3; i++) {
                float y = 92 + 14 * (i + p), o = Mth.sin((i + p) / 3 * Mth.PI);
                for (int s = -1; s <= 1; s += 2) Dessin.ligne(g, cx + s * 6, y - 5, cx, y, 2.4F, ForgeScene.voile(CRAIE, o));
            }
        }
    }

    /** D'abord la corde du lanceur, d'un coup sec ; puis le gaz, sans noyer ni emballer le moteur. */
    private final class Demarrer extends Mecaniques.Tenir {
        private static final float VX = 212, VY = 144, CORDE = 74;
        private float px = VX, py = VY + 6, tire, tour, vite, mou;
        private boolean prise;

        Demarrer() {
            super(Mecanique.this, 6, 0.72F, 0.5F, 0.24F);
        }

        private boolean tourne() {
            return e.faits() > 0;
        }

        @Override
        String consigne() {
            if (!tourne()) return mou > 0 ? "Plus vite, d'un coup sec" : prise ? "Tire vite et loin" : "Attrape la poignée et tire d'un coup sec";
            return bon() ? "Il tourne rond, garde ce régime" : tient ? "Le régime monte" : "Maintiens pour donner du gaz";
        }

        @Override
        String tropHaut() {
            return "Le moteur s'emballe et cale";
        }

        @Override
        float[] centre() {
            return new float[] {X, 110};
        }

        @Override
        void presser(float x, float y) {
            if (tourne()) super.presser(x, y);
            else if (Math.hypot(x - px, y - py) < 26) prise = tient = true;
        }

        @Override
        void relacher() {
            super.relacher();
            prise = false;
        }

        @Override
        void suivant() {
            super.suivant();
            prise = false;
            valeur = 0.3F;
        }

        @Override
        void avancer(float dt, float mx, float my) {
            if (tourne()) {
                super.avancer(dt, mx, my);
                return;
            }
            if (!prise) return;
            float d = (float) Math.hypot(mx - VX, my - VY);
            // la corde doit filer d'un trait
            if (d > 16) tire += dt;
            else tire = 0;
            vite = Math.max(vite, Math.min(1, d / CORDE));
            px = mx;
            py = my;
            if (d < CORDE - 14) return;
            prise = tient = false;
            if (tire > 0.55F) {
                mou = 1.6F;
                Fabrication.son(SoundEvents.FIRE_EXTINGUISH, 0.6F, 0.2F);
            } else {
                e.choc = 1;
                fumee(14);
                Fabrication.son(SoundEvents.GENERIC_EXPLODE.value(), 1.9F, 0.12F);
                e.reussi(VX, VY);
            }
            tire = 0;
        }

        private void fumee(int n) {
            for (int i = 0; i < n; i++) grain(101, 50, hasard.nextInt(25) - 16, -26 - hasard.nextInt(30), 1.6F, 0x60403C38, 13, -6);
        }

        @Override
        void animer(float dt) {
            mou = Math.max(0, mou - dt);
            vite = Math.max(0, vite - dt * 0.9F);
            float regime = tourne() ? 0.35F + valeur : vite * 0.4F;
            tour += dt * 900 * regime;
            if (!prise) {
                px = Mth.lerp(Math.min(1, dt * 12), px, VX);
                py = Mth.lerp(Math.min(1, dt * 12), py, VY + 6);
            }
            if (!tourne()) return;
            if (hasard.nextFloat() < dt * (6 + 26 * valeur)) fumee(1);
            // le moteur tousse plus vite quand on accélère
            if (hasard.nextFloat() < dt * (7 + 16 * valeur)) Fabrication.son(SoundEvents.MINECART_RIDING, 0.7F + valeur, 0.12F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 178);
            float bat = tourne() ? 0.5F + 1.6F * valeur : 0, dx = bat * Mth.sin((float) (t * 71 % 6283)), dy = bat * 0.7F * Mth.sin((float) (t * 93 % 6283));
            float[] c = MOTEUR.clone();
            c[0] += dx;
            c[1] += dy;
            piece(g, "moteur", c);
            // le volant tourne derrière sa grille
            g.pose().pushPose();
            g.pose().translate(VX + dx, VY + dy, 0);
            g.pose().scale(1, 0.78F, 1);
            for (int i = 0; i < 6; i++) {
                double a = Math.toRadians(tour) + i * Math.PI / 3;
                Dessin.arc(g, 0, 0, 19, 11, a, a + 0.42, 0x70F0E0C8);
            }
            g.flush();
            g.pose().popPose();
            if (tourne()) {
                ForgeScene.halo(g, 118 + dx, 66 + dy, 70, 50, 0xFF5018, 0.2F + 0.7F * valeur);
                if (valeur > 0.75F) ForgeScene.halo(g, X, 100, 260, 190, 0xFF3010, (valeur - 0.75F) * 2.2F);
            } else {
                float d = (float) Math.hypot(px - VX, py - VY);
                if (d > 8) {
                    Dessin.ligne(g, VX, VY + 5, px, py + 5, 3, 0x50000000);
                    Dessin.ligne(g, VX, VY, px, py, 3.2F, 0xFF3A2C1C);
                    Dessin.ligne(g, VX, VY - 0.6F, px, py - 0.6F, 1.6F, 0xFFC8A878);
                    g.flush();
                }
                float cap = d > 8 ? (float) Math.toDegrees(Math.atan2(px - VX, py - VY)) : 0;
                ForgeScene.ombre(g, px + 5, py + 10, 60, 22, 0.5F);
                outil(g, Modeles.POIGNEE, px, py, 240, 6, cap, 0, 0, 0, 0);
            }
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            if (tourne()) {
                super.reperes(g, t);
                return;
            }
            if (prise) return;
            ForgeScene.cercle(g, px, py, 24 + 3 * Mth.sin((float) (t * 5 % 6283)), 2.2F, CRAIE, 1);
            float p = (float) (t * 1.4 % 1);
            for (int i = 0; i < 3; i++) {
                float k = (i + p) / 3, x = VX + 26 + 46 * k, y = VY + 14 + 34 * k;
                Dessin.ligne(g, x - 7, y + 1, x, y, 2.4F, ForgeScene.voile(CRAIE, Mth.sin(k * Mth.PI)));
                Dessin.ligne(g, x + 1, y - 7, x, y, 2.4F, ForgeScene.voile(CRAIE, Mth.sin(k * Mth.PI)));
            }
        }
    }
}
