package fr.pandoramc.atelier.client;

import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** L'établi de menuisier : tracer la pièce sur une planche brute, scier les bouts, raboter, clouer l'assemblage, puis vernir l'objet. */
final class Menuiserie extends Etabli {
    private static final float[] PLANCHE = {58, 78, 332, 74}, ASSEMBLAGE = {58, 65, 332, 89}, POT = {30, 96, 64, 71};
    /** Les deux traits de scie : x en haut (y = 79) et en bas (y = 141) de la planche. */
    private static final float[][] COUPES = {{119, 111}, {329, 337}};
    private static final float HAUT = 79, BAS = 141, CHANT = 152;
    private static final int SCIURE = 0xF0E2BE84, COPEAU = 0xF0F0D09A;

    Menuiserie(Fabrication f) {
        super(f, Dossier.MENUISIER);
    }

    @Override
    Jeu creer(String etape) {
        return switch (etape) {
            case "tracer" -> new Tracer();
            case "scier" -> new Scier();
            case "raboter" -> new Raboter();
            case "clouer" -> new Clouer();
            default -> new Vernir();
        };
    }

    private static void decor(GuiGraphics g) {
        ForgeScene.decor(g, "metiers/menuisier", 1);
    }

    private static void ombre(GuiGraphics g) {
        ForgeScene.ombre(g, X + 6, 132, 400, 90, 0.75F);
    }

    private void copeau(float x, float y, int n, float force) {
        for (int i = 0; i < n; i++) grain(x - 5 + hasard.nextInt(11), y - 3 + hasard.nextInt(7), (hasard.nextFloat() - 0.5F) * 130 * force, -20 - hasard.nextInt(50) * force, 0.5F + hasard.nextFloat() * 0.5F, hasard.nextInt(3) == 0 ? COPEAU : SCIURE, 1 + hasard.nextFloat() * 1.4F, 170);
    }

    /** Le contour de la pièce, au crayon : par le haut, puis par le bas. */
    private final class Tracer extends Mecaniques.Suivre {
        Tracer() {
            super(Menuiserie.this, 7, 260);
        }

        @Override
        float[][] trace(int i) {
            float[][] haut = {{COUPES[0][1], BAS - 3}, {COUPES[0][0], HAUT + 5}, {180, HAUT + 5}, {204, HAUT + 15}, {244, HAUT + 15}, {268, HAUT + 5}, {COUPES[1][0], HAUT + 5}};
            float[][] bas = {{COUPES[1][0], HAUT + 5}, {COUPES[1][1], BAS - 3}, {276, BAS - 3}, {246, BAS - 16}, {202, BAS - 16}, {172, BAS - 3}, {COUPES[0][1], BAS - 3}};
            return i == 0 ? haut : bas;
        }

        @Override
        String consigne() {
            return tient ? "Suis les pointillés sans te presser" : "Pose le crayon sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "Le trait a dévié";
        }

        @Override
        String tropVite() {
            return "Trop vite, la mine casse";
        }

        @Override
        void avance(float x, float y) {
            if (hasard.nextInt(9) == 0) Fabrication.son(SoundEvents.BRUSH_GENERIC, 1.8F, 0.16F);
            if (hasard.nextInt(6) == 0) grain(x, y, hasard.nextInt(21) - 10, -6, 0.5F, 0xC0302A26, 1, 40);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            ombre(g);
            piece(g, "planche_brute", PLANCHE);
            if (e.faits() == 1) {
                float[][] p = trace(0);
                for (int i = 1; i < p.length; i++) Dessin.ligne(g, p[i - 1][0], p[i - 1][1], p[i][0], p[i][1], 1.8F, 0xF0F4ECD8);
            }
            ligne(g, 0xC0F4ECD8, 0xF0F4ECD8, 1.8F);
            float[] p = point(fait);
            float x = tient ? p[0] : mx, y = tient ? p[1] : my, leve = tient ? 0 : 6;
            ForgeScene.ombre(g, x + 10, y + 8, 60, 26, 0.45F);
            outil(g, Modeles.CRAYON, x, y - leve, 200, 7, 38 + 3 * Mth.sin(fait * 0.12F), 6, 0, 0, 0);
        }
    }

    /** Les deux bouts à scier. */
    private final class Scier extends Mecaniques.VaEtVient {
        /** Les chutes qui tombent, une par coupe. */
        private final float[] tombe = new float[2];

        Scier() {
            super(Menuiserie.this, X, 110, 0, 1, 26, 17);
        }

        private int coupe() {
            return Math.min(e.faits(), 1);
        }

        @Override
        float milieuX() {
            return (COUPES[coupe()][0] + COUPES[coupe()][1]) / 2;
        }

        @Override
        String consigne() {
            return "Garde le clic et scie de haut en bas";
        }

        @Override
        String tropChaud() {
            return "Trop vite, la lame se coince";
        }

        @Override
        void mord(float force) {
            float[] c = COUPES[coupe()];
            if (hasard.nextFloat() < 0.7F) copeau(Mth.lerp(0.5F + 0.4F * place, c[0], c[1]), Mth.lerp(0.5F + 0.4F * place, HAUT, BAS), 1, force);
            if (Math.abs(place) < 0.18F) Fabrication.son(SoundEvents.AXE_STRIP, 1.3F + hasard.nextFloat() * 0.2F, 0.3F);
        }

        @Override
        void animer(float dt) {
            for (int i = 0; i < 2; i++) if (i < e.faits()) tombe[i] = Math.min(1, tombe[i] + dt * 2.2F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            ombre(g);
            float[] a = COUPES[0], b = COUPES[1];
            morceau(g, "planche_brute", PLANCHE, new float[][] {{a[0], 78}, {a[1], CHANT}, {b[1], CHANT}, {b[0], 78}}, 0, 0, 1);
            for (int i = 0; i < 2; i++) {
                float bout = i == 0 ? PLANCHE[0] : PLANCHE[0] + PLANCHE[2], p = tombe[i] * tombe[i];
                float[][] q = i == 0 ? new float[][] {{bout, 78}, {bout, CHANT}, {a[1], CHANT}, {a[0], 78}} : new float[][] {{b[0], 78}, {b[1], CHANT}, {bout, CHANT}, {bout, 78}};
                morceau(g, "planche_brute", PLANCHE, q, (i == 0 ? -34 : 34) * p, 46 * p, 1 - p);
            }
            for (int i = e.faits(); i < 2; i++) {
                float[] c = COUPES[i];
                Dessin.pointilles(g, c[0], HAUT, c[1], BAS, 1.4F, 0xD0F4ECD8);
                if (i == e.faits() && fait > 0) {
                    Dessin.ligne(g, c[0], HAUT, Mth.lerp(fait, c[0], c[1]), Mth.lerp(fait, HAUT, BAS), 2.6F, 0xFF160C06);
                    if (fait > 0.75F) Dessin.ligne(g, c[1], BAS, c[1] + (c[1] - c[0]) * 0.15F, BAS + (CHANT - BAS) * (fait - 0.75F) * 4, 2.6F, 0xFF160C06);
                }
            }
            g.flush();
            float x = milieuX(), y = 104 + 24 * place;
            ForgeScene.ombre(g, x + 16, y + 26, 50, 130, 0.45F);
            outil(g, Modeles.SCIE, x, y, 210, 6.2F, -4 + 3 * place, 14, coupe() == 0 ? 132 : 228, 9, 2);
        }
    }

    /** Trois passes de rabot, de gauche à droite. */
    private final class Raboter extends Jeu {
        private final float[] rangs = {HAUT, 97, 118, BAS};
        private float fait, allure, tourne;

        Raboter() {
            super(Menuiserie.this);
        }

        private int rang() {
            return Math.min(e.faits(), 2);
        }

        private float ligne() {
            return (rangs[rang()] + rangs[rang() + 1]) / 2;
        }

        /** Les bords de la planche sciée, à cette hauteur. */
        private float bord(int cote, float y) {
            return Mth.lerp((y - HAUT) / (BAS - HAUT), COUPES[cote][0], COUPES[cote][1]);
        }

        @Override
        String consigne() {
            return tient ? "Pousse jusqu'au bout, sans t'arrêter" : "Pose le rabot à gauche et garde le clic";
        }

        @Override
        void presser(float x, float y) {
            tient = x < bord(0, ligne()) + 34 && Math.abs(y - ligne()) < 26;
        }

        @Override
        void relacher() {
            // levé en route : la passe est à refaire
            tient = false;
        }

        @Override
        void suivant() {
            fait = 0;
        }

        @Override
        void avancer(float dt, float mx, float my) {
            if (!tient) {
                fait = Math.max(0, fait - dt * 3);
                allure = Math.max(0, allure - dt * 3);
                return;
            }
            float a = bord(0, ligne()), b = bord(1, ligne()), but = Mth.clamp((mx - a) / (b - a), fait, 1), avant = fait;
            fait = Mth.lerp(Math.min(1, dt * 14), fait, but);
            if (but - fait < 0.004F) fait = but;
            float v = dt > 0 ? (fait - avant) * (b - a) / dt : 0;
            allure = Mth.lerp(Math.min(1, dt * 6), allure, v / 230);
            tourne += (fait - avant) * 40;
            if (v > 12) {
                float x = Mth.lerp(fait, a, b);
                if (hasard.nextFloat() < dt * 40) grain(x - 4, ligne() - 14, -30 - hasard.nextInt(50), -50 - hasard.nextInt(50), 0.9F, COPEAU, 2.6F, 160);
                if (hasard.nextFloat() < dt * 9) Fabrication.son(SoundEvents.AXE_STRIP, 0.8F + hasard.nextFloat() * 0.2F, 0.35F);
            }
            if (allure > 1.2F) {
                rate("Trop vite, le rabot saute");
                fait = 0;
                allure = 0.3F;
            } else if (fait > 0.985F) {
                fait = 1;
                tient = false;
                copeau(b, ligne(), 24, 1.4F);
                e.reussi(X, ligne());
            }
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            ombre(g);
            float[] a = COUPES[0], b = COUPES[1];
            morceau(g, "planche_brute", PLANCHE, new float[][] {{a[0], 78}, {a[1], CHANT}, {b[1], CHANT}, {b[0], 78}}, 0, 0, 1);
            for (int i = 0; i <= rang(); i++) {
                float k = i < e.faits() ? 1 : fait, h = i == 0 ? 78 : rangs[i], l = i == 2 ? CHANT : rangs[i + 1];
                if (k <= 0) continue;
                float g0 = bord(0, h), g1 = bord(0, l), d0 = Mth.lerp(k, g0, bord(1, h)), d1 = Mth.lerp(k, g1, bord(1, l));
                morceau(g, "planche_nette", PLANCHE, new float[][] {{g0, h}, {g1, l}, {d1, l}, {d0, h}}, 0, 0, 1);
                if (k < 1) Dessin.ligne(g, d0, h, d1, l, 1.2F, 0x90301808);
            }
            g.flush();
            boolean pose = tient || e.faits() > rang();
            float y = ligne(), x = Mth.lerp(fait, bord(0, y), bord(1, y));
            if (!pose && fait < 0.02F) {
                x = mx;
                y = my - 6;
            }
            // le copeau s'enroule devant la lame
            ForgeScene.ombre(g, x + 4, y + 12, 130, 54, 0.6F);
            outil(g, Modeles.RABOT, x, y, 200, 5, -90, 0, 180, 1, 1.9F);
            if (tient && fait > 0.03F) {
                float cx = x - 10, cy = y - 26;
                devant(g, 330, () -> {
                    for (int i = 0; i < 3; i++) {
                        float r = 3.4F + 2.2F * i;
                        Dessin.arc(g, cx, cy, r, 1.8F, tourne + i, tourne + i + 4.4, i % 2 == 0 ? 0xFFF2D6A4 : 0xFFD9B27A);
                    }
                    g.flush();
                });
            }
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            float y = ligne(), a = bord(0, y), b = bord(1, y);
            if (!tient) {
                ForgeScene.halo(g, a + 6, y, 60, 46, 0xFFE8C0, 0.5F);
                ForgeScene.cercle(g, a + 6, y, 9 + 3 * Mth.sin((float) (t * 5 % 6283)), 2, CRAIE, 1);
                // une flèche court vers la droite
                float p = (float) (t * 0.8 % 1);
                for (int i = 0; i < 5; i++) {
                    float x = Mth.lerp((i + p) / 5, a + 30, b - 10), o = Mth.sin((i + p) / 5 * Mth.PI);
                    Dessin.ligne(g, x - 5, y - 5, x, y, 2, ForgeScene.voile(CRAIE, 0.75F * o));
                    Dessin.ligne(g, x - 5, y + 5, x, y, 2, ForgeScene.voile(CRAIE, 0.75F * o));
                }
            }
            ForgeScene.jauge(g, allure * 0.68F, 0, 0.68F, false, t);
        }
    }

    /** Un clou par traverse, deux coups par clou. */
    private final class Clouer extends Mecaniques.Frapper {
        private final float[][] clous = {{121, 94}, {224, 112}, {327, 94}};

        Clouer() {
            super(Menuiserie.this, 2);
        }

        @Override
        float[] cible(int i) {
            return clous[i];
        }

        @Override
        String consigne() {
            return "Frappe quand les cercles se touchent, 2 coups par clou";
        }

        @Override
        void touche(float x, float y) {
            Fabrication.son(SoundEvents.WOOD_HIT, 1 + 0.25F * enfonce, 0.7F);
            copeau(x, y, 12, 1);
            for (int i = 0; i < 7; i++) grain(x, y - 8, hasard.nextInt(161) - 80, -30 - hasard.nextInt(70), 0.3F, 0xFFFFE0A0, 1, 160);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            ForgeScene.ombre(g, X + 6, 134, 400, 100, 0.75F);
            piece(g, "assemblage", ASSEMBLAGE);
            for (int i = 0; i < clous.length; i++) {
                float[] c = clous[i];
                float k = 1 - enfonce(i);
                ForgeScene.ombre(g, c[0] + 5 * k, c[1] + 2, 22 + 14 * k, 12, 0.7F);
                outil(g, q -> {
                    q.scale(1, 1, 0.12F + k);
                    q.mulPose(com.mojang.math.Axis.XP.rotationDegrees(90));
                    q.translate(0, 5F / 16, 0);
                    Modeles.CLOU.dessiner(q, g.bufferSource(), net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
                }, c[0], c[1], 160, 6, 0, 0, 0, 0, 0);
            }
            float l = leve * leve * (3 - 2 * leve), haut = 24 * (1 - enfonce(Math.min(e.faits(), 2)));
            ForgeScene.outil(g, visX, visY - haut * 0.75F, 215, 6, ForgeScene.COUCHE, 1.12F, q -> {
                q.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(38));
                q.translate(0, -15.7F / 16, 3.9F / 16);
                q.mulPose(com.mojang.math.Axis.XP.rotationDegrees(54 * l));
                q.translate(0, 11 / 16F, 0);
                q.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-90));
                Modeles.MARTEAU.dessiner(q, g.bufferSource(), net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            });
        }
    }

    /** Le pinceau se vide : il faut le retremper dans le pot. */
    private final class Vernir extends Mecaniques.Frotter {
        private static final float POT_X = 62, POT_Y = 112;
        private float charge;

        Vernir() {
            super(Menuiserie.this, 17, 58, 38, 19, 52);
        }

        private boolean surLePot() {
            return Math.hypot(e.mx - POT_X, e.my - POT_Y) < 30;
        }

        @Override
        String consigne() {
            return charge <= 0.02F ? "Trempe le pinceau dans le pot de vernis" : "Garde le clic et vernis partout";
        }

        @Override
        boolean pret() {
            return charge > 0.02F;
        }

        @Override
        void frotte(float x, float y, float d) {
            charge = Math.max(0, charge - d / 560);
            if (hasard.nextInt(7) == 0) Fabrication.son(SoundEvents.HONEY_BLOCK_SLIDE, 1.5F + hasard.nextFloat() * 0.3F, 0.18F);
            if (hasard.nextInt(3) == 0) grain(x, y, hasard.nextInt(41) - 20, 10 + hasard.nextInt(20), 0.5F, 0xE0D08A38, 1.4F, 120);
        }

        @Override
        void avancer(float dt, float mx, float my) {
            if (surLePot()) {
                if (charge < 0.9F && tient) {
                    Fabrication.son(SoundEvents.BOTTLE_FILL, 1.3F, 0.4F);
                    for (int i = 0; i < 12; i++) grain(POT_X, POT_Y - 6, hasard.nextInt(81) - 40, -40 - hasard.nextInt(40), 0.5F, 0xE0D08A38, 1.6F, 190);
                }
                if (tient) charge = 1;
            }
            super.avancer(dt, mx, my);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            ForgeScene.ombre(g, X + 5, Y + 10, 200, 84, 0.75F);
            ForgeScene.ombre(g, POT_X + 8, POT_Y + 46, 100, 44, 0.7F);
            piece(g, "pot_vernis", POT);
            objet(g, X, Y, ForgeScene.COUCHE, 1);
            taches(g, "terne", 48, 40, 0.92F);
            // le vernis frais accroche la lumière
            float p = (float) (t * 0.5 % 1), fait = 1 - reste();
            ForgeScene.surLaPiece(g, () -> {
                ForgeScene.halo(g, X, Y, 220, 160, 0xFFB060, 0.22F * fait);
                ForgeScene.image(g, "halo", X - 130 + 260 * p, Y, 50, 260, 0.5F, ForgeScene.voile(0xFFF2D8, 0.6F * fait), true);
            });
            float x = e.mx, y = e.my, leve = tient ? 0 : 7;
            ForgeScene.ombre(g, x + 12, y + 8, 70, 30, 0.45F);
            outil(g, Modeles.PINCEAU, x, y - leve, 270, 6.4F, 40 + 6 * Mth.sin((x + y) * 0.06F), 8, 0, 0, 0);
            if (charge > 0.02F) devant(g, 330, () -> ForgeScene.halo(g, x, y - leve, 22, 18, 0xFFA040, 0.5F * charge));
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            super.reperes(g, t);
            if (charge <= 0.02F) ForgeScene.cercle(g, POT_X, POT_Y - 2, 24 + 3 * Mth.sin((float) (t * 5 % 6283)), 2.4F, CRAIE, 1);
            // ce qu'il reste de vernis sur le pinceau
            Dessin.ligne(g, 390, 84, 418, 84, 5, 0xC00E0B09);
            Dessin.ligne(g, 391, 84, 391 + 26 * charge, 84, 3, 0xFFE09A40);
        }
    }
}
