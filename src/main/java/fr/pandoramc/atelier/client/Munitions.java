package fr.pandoramc.atelier.client;

import com.mojang.math.Axis;

import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** La table à munitions : nettoyer les douilles, placer les amorces, doser la poudre, poser les ogives, puis sertir l'objet à la presse. */
final class Munitions extends Etabli {
    private static final float[] DOUILLE = {99, 78, 236, 67}, CULOTS = {80, 90, 288, 109}, OUVERTES = {80, 84, 288, 117}, BAC = {6, 104, 74, 56};
    /** Le trou de l'amorce, puis le bord ouvert des trois douilles. */
    private static final float[][] TROUS = {{127, 109}, {224, 109}, {321, 109}}, BOUCHES = {{124.6F, 96.5F}, {224, 96.5F}, {323.4F, 96.5F}};

    Munitions(Fabrication f) {
        super(f, Dossier.MUNITIONS);
    }

    @Override
    Jeu creer(String etape) {
        return switch (etape) {
            case "ecouvillonner" -> new Nettoyer();
            case "amorcer" -> new Amorcer();
            case "doser" -> new Doser();
            case "poser" -> new Poser();
            default -> new Sertir();
        };
    }

    private static void decor(GuiGraphics g, float ombre) {
        ForgeScene.decor(g, "metiers/munitions", 1);
        ForgeScene.ombre(g, X + 8, ombre, 380, 80, 0.7F);
    }

    /** Un petit modèle debout sur la table, {@code taille} points par pixel. */
    private static void debout(GuiGraphics g, Modeles m, float x, float y, float z, float taille) {
        outil(g, q -> {
            q.mulPose(Axis.XP.rotationDegrees(90));
            m.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
        }, x, y, z, taille, 0, 0, 0, 0, 0);
    }

    private final class Nettoyer extends Mecaniques.VaEtVient {
        private float arrive = 1;

        Nettoyer() {
            super(Munitions.this, 262, 112, 1, 0, 58, 15);
        }

        @Override
        String consigne() {
            return "Garde le clic et frotte dans la douille, de gauche à droite";
        }

        @Override
        String tropChaud() {
            return "Trop vite, la brosse se tord";
        }

        @Override
        void suivant() {
            super.suivant();
            arrive = 0;
        }

        @Override
        void animer(float dt) {
            arrive = Math.min(1, arrive + dt * 2.4F);
        }

        @Override
        void mord(float force) {
            if (hasard.nextInt(2) == 0) grain(334, 104 + hasard.nextInt(17), 20 + hasard.nextInt(70), -hasard.nextInt(40), 0.7F, 0xE0383020, 1.6F, 130);
            if (hasard.nextInt(9) == 0) grain(330, 108, 14 + hasard.nextInt(20), -14, 0.9F, 0x50483C2C, 8, -4);
            if (Math.abs(place) < 0.16F) Fabrication.son(SoundEvents.BRUSH_GENERIC, 1.3F + hasard.nextFloat() * 0.3F, 0.5F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 134);
            float glisse = -230 * (1 - arrive) * (1 - arrive);
            float[] c = {DOUILLE[0] + glisse, DOUILLE[1], DOUILLE[2], DOUILLE[3]};
            float x = tient || fait > 0 ? 232 + 62 * place : 400;
            x = tient ? x : Math.max(x, Math.min(410, mx + 40));
            float bout = x;
            ForgeScene.ombre(g, bout + 110, 128, 170, 26, 0.45F);
            ForgeScene.outil(g, bout, 112, 150, 6.2F, ForgeScene.COUCHE, 1.1F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(90));
                q.mulPose(Axis.YP.rotationDegrees(place * 90));
                q.translate(0, -9.6F / 16, 0);
                Modeles.ECOUVILLON.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
            // la douille cache la brosse, et redevient dorée
            devant(g, 230, () -> {
                piece(g, "douille_sale", c);
                float p = e.faits() >= e.coups() ? 1 : fait, d = c[0] + c[2], s = d - c[2] * p;
                if (p > 0) morceau(g, "douille_propre", c, new float[][] {{s, c[1]}, {s, c[1] + c[3]}, {d, c[1] + c[3]}, {d, c[1]}}, 0, 0, 1);
                if (p > 0.02F && p < 1) ForgeScene.image(g, "halo", s, c[1] + c[3] / 2, 30, 90, 0, 0x60FFE8A0, true);
            });
        }
    }

    private final class Amorcer extends Mecaniques.Poser {
        private float enfonce;

        Amorcer() {
            super(Munitions.this, BAC[0] + 37, BAC[1] + 24, 27, 5);
        }

        @Override
        float[] cible(int i) {
            return TROUS[Math.min(i, 2)];
        }

        @Override
        String consigne() {
            return porte ? "Pose l'amorce bien au milieu, doucement" : "Prends une amorce dans le bac";
        }

        @Override
        String aCote() {
            return "L'amorce est de travers";
        }

        @Override
        void pose(float x, float y) {
            enfonce = 1;
            for (int i = 0; i < 8; i++) grain(x, y, hasard.nextInt(101) - 50, -20 - hasard.nextInt(40), 0.3F, 0xFFFFE0A0, 0.9F, 160);
        }

        @Override
        void animer(float dt) {
            enfonce = Math.max(0, enfonce - dt * 4);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 176);
            piece(g, "douilles_culot", CULOTS);
            ForgeScene.ombre(g, BAC[0] + 42, BAC[1] + 40, 100, 44, 0.6F);
            piece(g, "bac_amorces", BAC);
            for (int i = 0; i < posees.size(); i++) debout(g, Modeles.AMORCE, posees.get(i)[0], posees.get(i)[1] - 8 * (i == posees.size() - 1 ? enfonce : 0), 160, 9);
            if (porte) {
                ForgeScene.ombre(g, mx + 6, my + 14, 34, 20, 0.45F);
                debout(g, Modeles.AMORCE, mx, my - 3, 200, 9);
            }
            outil(g, Modeles.PINCE, mx, my - 6, 240, 6.4F, 214 + 3 * Mth.sin((float) (t * 2 % 6283)), porte ? 0 : -6, 0, 0, 0);
        }
    }

    private final class Doser extends Mecaniques.Doser {
        private final float[][] zones = new float[3][];
        private float place = BOUCHES[0][0];

        Doser() {
            super(Munitions.this, 0.6F);
            for (int i = 0; i < 3; i++) {
                float z = 0.45F + hasard.nextFloat() * 0.34F;
                zones[i] = new float[] {z, z + 0.12F - 0.015F * i};
            }
        }

        @Override
        float[] zone(int i) {
            return zones[i];
        }

        @Override
        float[] centre() {
            return BOUCHES[Math.min(e.faits(), 2)];
        }

        @Override
        String consigne() {
            return tient ? "Lâche un peu avant le vert" : dose > 0.02F ? "Encore une pincée" : "Maintiens pour faire couler la poudre";
        }

        @Override
        String tropPlein() {
            return "Trop de poudre, on vide la douille";
        }

        @Override
        void tombe(float force) {
            float[] c = centre();
            for (int i = 0; i < 2; i++) if (hasard.nextFloat() < force) grain(c[0] - 3 + hasard.nextInt(7), c[1] - 14, hasard.nextInt(9) - 4, 50 + hasard.nextInt(40), 0.2F, 0xF0282622, 1.5F, 200);
            if (hasard.nextInt(5) == 0) Fabrication.son(SoundEvents.SAND_PLACE, 1.6F, 0.14F);
        }

        @Override
        void animer(float dt) {
            place = Mth.lerp(Math.min(1, dt * 9), place, centre()[0]);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 178);
            piece(g, "douilles_ouvertes", OUVERTES);
            for (int i = 0; i < 3; i++) {
                float v = i < e.faits() ? 0.75F : i == e.faits() ? dose : 0;
                if (v > 0.03F) poudre(g, BOUCHES[i], v);
            }
            float y = BOUCHES[0][1] - 13 + (coule > 0.05F ? 0.8F * Mth.sin((float) (t * 45 % 6283)) : 0);
            ForgeScene.ombre(g, place + 12, y + 24, 56, 34, 0.4F);
            debout(g, Modeles.MESURE, place, y, 220, 5);
        }
    }

    /** La poudre qui monte dans la douille. */
    private static void poudre(GuiGraphics g, float[] c, float v) {
        g.pose().pushPose();
        g.pose().translate(c[0], c[1] + 5 - 5 * v, 0);
        g.pose().scale(1, 0.72F, 1);
        Dessin.disque(g, 0, 0, 10 + 4 * v, 0xFF2E2C28);
        Dessin.disque(g, -2, -2, 5 + 3 * v, 0xFF45423A);
        g.flush();
        g.pose().popPose();
    }

    private final class Poser extends Mecaniques.Viser {
        Poser() {
            super(Munitions.this, 44, 6);
        }

        @Override
        float[] cible(int i) {
            return BOUCHES[i];
        }

        @Override
        String consigne() {
            return "Clique quand l'ogive est juste au-dessus de la douille";
        }

        @Override
        String aCote() {
            return "L'ogive est tombée à côté";
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 178);
            piece(g, "douilles_ouvertes", OUVERTES);
            for (int i = 0; i < 3; i++) if (i >= e.faits()) poudre(g, BOUCHES[i], 0.75F);
            for (int i = 0; i < e.faits(); i++) debout(g, Modeles.BALLE, BOUCHES[i][0], BOUCHES[i][1] + 1, 160 + i, 9.4F);
            if (e.faits() >= 3) return;
            float[] c = cible();
            float k = tombe * tombe, x = c[0] + ecart, y = c[1] - 24 * (1 - k) + (bon() ? 1 : 22 * k);
            ForgeScene.ombre(g, x, c[1] + 2, 26 + 14 * (1 - k), 18, 0.6F);
            debout(g, Modeles.BALLE, x, y, 200, 9.4F);
            if (tombe == 0) outil(g, Modeles.PINCE, x, y - 34, 260, 6, 200, 0, 0, 0, 0);
        }
    }

    /** Le levier descend la presse sur l'objet. */
    private final class Sertir extends Mecaniques.Levier {
        private static final float[] BAS = {103, 14, 242, 189}, TETE = {104, 37, 240, 125};
        private final float[][] zones = {{0.62F, 0.82F}, {0.72F, 0.88F}};

        Sertir() {
            super(Munitions.this);
        }

        @Override
        float[] zone(int i) {
            return zones[i];
        }

        @Override
        String consigne() {
            return tient ? "Appuie doucement, lâche dans le vert" : "Maintiens et tire le levier vers le bas";
        }

        @Override
        String tropFort() {
            return "Trop fort, la pièce est écrasée";
        }

        @Override
        float[] centre() {
            e.choc = 1;
            for (int i = 0; i < 26; i++) {
                double a = hasard.nextDouble() * Math.PI * 2;
                grain(X + 30 * (float) Math.cos(a), 146 + 16 * (float) Math.sin(a), 110 * (float) Math.cos(a), 60 * (float) Math.sin(a) - 30, 0.4F, 0xFFFFD070, 1, 190);
            }
            Fabrication.son(SoundEvents.ANVIL_PLACE, 1.6F, 0.2F);
            return new float[] {X, 146};
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 186);
            piece(g, "presse_bas", BAS);
            float ecrase = Math.max(0, force - 0.6F);
            ForgeScene.ombre(g, X + 3, 156, 100, 40, 0.6F);
            objet(g, X, 146 + 6 * ecrase, ForgeScene.COUCHE - 10, 1, 0.46F);
            float[] c = TETE.clone();
            c[1] += -22 + 24 * Math.min(1, force * 1.15F);
            devant(g, 220, () -> {
                piece(g, "presse_tete", c);
                if (force > 0.55F) ForgeScene.halo(g, X, 146, 130, 60, 0xFFB050, (force - 0.55F) * 1.1F);
            });
            // le levier tourne autour de l'axe à droite
            ForgeScene.outil(g, 338, 86, 260, 5.4F, ForgeScene.COUCHE, 1.1F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(-28 - 96 * force));
                Modeles.LEVIER.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            super.reperes(g, t);
            if (tient) return;
            float p = (float) (t * 0.9 % 1);
            for (int i = 0; i < 3; i++) {
                float y = 92 + 14 * (i + p), o = Mth.sin((i + p) / 3 * Mth.PI);
                for (int s = -1; s <= 1; s += 2) Dessin.ligne(g, 378 + s * 6, y - 5, 378, y, 2.4F, ForgeScene.voile(CRAIE, o));
            }
        }
    }
}
