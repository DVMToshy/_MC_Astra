package fr.pandoramc.atelier.client;

import com.mojang.math.Axis;

import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** La table de pharmacie : peser deux poudres, les broyer, verser trois solutions, chauffer le mélange, puis filtrer dans l'objet. */
final class Pharmacie extends Etabli {
    private static final float[] BALANCE = {153, 47, 142, 140}, MORTIER = {144, 66, 160, 130}, RECHAUD = {169, 102, 145, 123};
    private static final int[] POUDRES = {0xF0D8C060, 0xF0C8583C}, SOLUTIONS = {0xE0982C, 0x3FAE74, 0x4E94D0};
    private static final Modeles[] FLACONS = {Modeles.FLACON_AMBRE, Modeles.FLACON_VERT, Modeles.FLACON_BLEU};

    Pharmacie(Fabrication f) {
        super(f, Dossier.PHARMACIE);
    }

    @Override
    Jeu creer(String etape) {
        return switch (etape) {
            case "peser" -> new Peser();
            case "broyer" -> new Broyer();
            case "verser" -> new Verser();
            case "chauffer" -> new Chauffer();
            default -> new Filtrer();
        };
    }

    private static void decor(GuiGraphics g, float ombre) {
        ForgeScene.decor(g, "metiers/pharmacie", 1);
        ForgeScene.ombre(g, X + 10, ombre, 230, 90, 0.6F);
    }

    /** Un disque couché, vu de biais comme la table. */
    private static void rond(GuiGraphics g, float x, float y, float r, int couleur) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(1, 0.74F, 1);
        Dessin.disque(g, 0, 0, r, couleur);
        g.pose().popPose();
    }

    private static int melange(int a, int b, float k) {
        int c = 0;
        for (int d = 0; d <= 16; d += 8) c |= Math.round(Mth.lerp(k, a >> d & 255, b >> d & 255)) << d;
        return c;
    }

    /** Une couche de liquide dans le verre, entre deux hauteurs. */
    private static void liquide(GuiGraphics g, float x, float bas, float haut, float r, int rgb) {
        int corps = 0xFF000000 | melange(rgb, 0, 0.24F);
        rond(g, x, bas, r, corps);
        Dessin.ligne(g, x, bas, x, haut, 2 * r, corps);
        // le verre rond assombrit les bords et accroche la lumière à gauche
        for (int i = 0; i < 6; i++) {
            float k = 0.6F + 0.07F * i, h = 0.74F * r * Mth.sqrt(1 - k * k);
            Dessin.ligne(g, x + r * k, bas + h, x + r * k, haut, r * 0.07F, (0x0C + 9 * i) << 24);
        }
        for (int i = 0; i < 3; i++) {
            float k = 0.66F + 0.06F * i;
            Dessin.ligne(g, x - r * k, bas + 0.74F * r * Mth.sqrt(1 - k * k) - 2, x - r * k, haut, r * 0.06F, 0x34FFFFFF);
        }
        rond(g, x, haut, r, ForgeScene.voile(rgb, 0.96F));
        rond(g, x - r * 0.12F, haut - 1, r * 0.78F, ForgeScene.voile(melange(rgb, 0xFFFFFF, 0.22F), 0.6F));
    }

    /** Le bécher vide : fond, puis bords par-dessus le liquide. */
    private static void becher(GuiGraphics g, float x, float bas, float h, float r, boolean devant) {
        g.pose().pushPose();
        g.pose().translate(x, 0, 0);
        if (!devant) {
            rond(g, 0, bas, r + 1.5F, 0x60B8D0D4);
            Dessin.ligne(g, 0, bas, 0, bas - h, 2 * r + 3, 0x28C8E0E4);
            rond(g, 0, bas - h, r + 1.5F, 0x30203038);
        } else {
            for (int s = -1; s <= 1; s += 2) Dessin.ligne(g, s * (r + 1), bas, s * (r + 1), bas - h, 1.6F, 0xC0E4F2F4);
            g.pose().pushPose();
            g.pose().scale(1, 0.74F, 1);
            Dessin.arc(g, 0, bas / 0.74F, r + 1, 1.8F, 0, Math.PI, 0xC0E4F2F4);
            Dessin.anneau(g, 0, (bas - h) / 0.74F, r + 1.2F, 2.4F, 0xD8F0FAFA, 0);
            g.pose().popPose();
            Dessin.ligne(g, -r * 0.72F, bas - 4, -r * 0.72F, bas - h + 14, 3, 0x70FFFFFF);
            Dessin.ligne(g, r * 0.8F, bas - 8, r * 0.8F, bas - h * 0.6F, 1.6F, 0x50FFFFFF);
        }
        g.flush();
        g.pose().popPose();
    }

    /** La cuillère verse, l'aiguille de la balance monte avec un peu d'élan. */
    private final class Peser extends Mecaniques.Doser {
        private final float[][] zones = new float[2][];
        private float aiguille, elan;

        Peser() {
            super(Pharmacie.this, 0.36F);
            for (int i = 0; i < 2; i++) {
                float z = 0.48F + hasard.nextFloat() * 0.3F;
                zones[i] = new float[] {z, z + 0.1F};
            }
        }

        @Override
        float[] zone(int i) {
            return zones[i];
        }

        @Override
        float[] centre() {
            return new float[] {X, 86};
        }

        @Override
        String consigne() {
            return tient ? "Lâche un peu avant : la poudre tombe encore" : dose > 0.02F ? "Encore un peu, par petits coups" : "Maintiens pour verser la poudre";
        }

        @Override
        String tropPlein() {
            return "Trop de poudre, on recommence la pesée";
        }

        @Override
        void tombe(float force) {
            if (hasard.nextFloat() < 0.8F * force) grain(X - 5 + hasard.nextInt(11), 58, hasard.nextInt(13) - 6, 40 + hasard.nextInt(30), 0.32F, POUDRES[Math.min(e.faits(), 1)], 1.6F, 200);
            if (hasard.nextInt(6) == 0) Fabrication.son(SoundEvents.SAND_PLACE, 1.8F, 0.12F);
        }

        @Override
        void animer(float dt) {
            float but = e.faits() >= e.coups() ? aiguille : dose;
            elan = Mth.lerp(Math.min(1, dt * 7), elan, (but - aiguille) * 9);
            aiguille += elan * dt;
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 176);
            piece(g, "balance", BALANCE);
            // le cadran : la bonne mesure en vert
            float cx = X, cy = 172;
            for (int i = 0; i <= 20; i++) {
                double a = Math.PI * (1.18 + 0.64 * i / 20);
                float l = i % 5 == 0 ? 6 : 3, r = 28;
                Dessin.ligne(g, cx + 1.5F * r * (float) Math.cos(a), cy + r * (float) Math.sin(a), cx + 1.5F * (r - l) * (float) Math.cos(a), cy + (r - l) * (float) Math.sin(a), 1, 0xFF2A241C);
            }
            float[] z = zone();
            for (float v = z[0]; v <= z[1]; v += 0.01F) {
                double a = Math.PI * (1.18 + 0.64 * v);
                Dessin.ligne(g, cx + 1.5F * 28 * (float) Math.cos(a), cy + 28 * (float) Math.sin(a), cx + 1.5F * 22 * (float) Math.cos(a), cy + 22 * (float) Math.sin(a), 1.6F, 0xFF4E9A3C);
            }
            double a = Math.PI * (1.18 + 0.64 * Mth.clamp(aiguille, 0, 1.05F));
            Dessin.ligne(g, cx + 12 * (float) Math.cos(a), cy + 8 * (float) Math.sin(a), cx + 41 * (float) Math.cos(a), cy + 27 * (float) Math.sin(a), 1.8F, 0xFFC02818);
            g.flush();
            // le tas sur le plateau
            int c = POUDRES[Math.min(e.faits(), 1)];
            float k = (float) Math.sqrt(Math.max(0, dose)), l = 74 * k;
            if (k > 0.05F) {
                ForgeScene.ombre(g, X + 4, 90, l * 1.2F, l * 0.7F, 0.5F);
                ForgeScene.image(g, "metiers/tas", X, 90 - l * 0.12F, l, l * 0.76F, 0, ForgeScene.voile(c, 1), false);
            }
            float verse = coule;
            ForgeScene.ombre(g, X + 26, 96, 60, 30, 0.35F);
            ForgeScene.outil(g, X + 10 * verse, 57 - 5 * (1 - verse), 260, 6.4F, ForgeScene.COUCHE, 1.12F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(62));
                q.mulPose(Axis.YP.rotationDegrees(180 - 55 * verse + (verse > 0.1F ? 5 * Mth.sin((float) (t * 40 % 6283)) : 0)));
                Modeles.CUILLERE.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
        }
    }

    /** Le pilon écrase la poudre, d'abord en gros grains, puis fine. */
    private final class Broyer extends Mecaniques.Tourner {
        Broyer() {
            super(Pharmacie.this, X, 122, 5, 2.1F);
        }

        @Override
        String consigne() {
            return "Garde le clic et tourne dans le mortier, reste dans le vert";
        }

        @Override
        String tropVite() {
            return "Trop vite, la poudre saute dehors";
        }

        @Override
        void mord(float force) {
            if (hasard.nextInt(5) == 0) Fabrication.son(SoundEvents.GRINDSTONE_USE, 1.7F + hasard.nextFloat() * 0.2F, 0.1F);
            if (hasard.nextInt(3) == 0) grain(X - 30 + hasard.nextInt(61), 118 + hasard.nextInt(20), hasard.nextInt(31) - 15, -20 - hasard.nextInt(24), 0.6F, POUDRES[hasard.nextInt(2)], 1.2F, 90);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 172);
            piece(g, "mortier_fond", MORTIER);
            float fin = (e.faits() + (e.faits() < e.coups() ? fait : 0)) / e.coups();
            ForgeScene.image(g, "metiers/tas", X, 136, 96, 56 - 14 * fin, 0, ForgeScene.voile(melange(POUDRES[0], POUDRES[1], 0.5F * fin), 1), false);
            // les gros morceaux rapetissent
            for (int i = 0; i < 22; i++) {
                double a = i * 2.4 + angle * 0.35 * (i % 3 + 1);
                float d = 8 + 30 * (float) Math.sqrt((i + 0.5F) / 22), l = 6.4F * (1 - fin) + 0.6F, x = X + d * (float) Math.cos(a), y = 134 + d * 0.62F * (float) Math.sin(a);
                Dessin.ligne(g, x - l / 2, y + 1, x + l / 2, y + 1, l * 0.9F, 0x80201008);
                Dessin.ligne(g, x - l / 2, y, x + l / 2, y, l * 0.8F, ForgeScene.voile(i % 2 == 0 ? POUDRES[0] : POUDRES[1], 1));
            }
            g.flush();
            float x = X + 25 * Mth.cos(angle), y = 132 + 17 * Mth.sin(angle), leve = tient ? 0 : 8;
            ForgeScene.ombre(g, x, y + 4, 60, 36, 0.6F);
            float px = x, py = y - leve;
            ForgeScene.outil(g, px, py, 200, 6, ForgeScene.COUCHE, 1.1F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(-16 - 13 * Mth.cos(angle)));
                q.mulPose(Axis.XP.rotationDegrees(38 - 10 * Mth.sin(angle)));
                Modeles.PILON.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
            devant(g, 150, () -> piece(g, "mortier_avant", MORTIER));
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            if (!tient) fleches(g, t, 52);
            super.reperes(g, t);
        }
    }

    /** Trois solutions l'une sur l'autre dans le bécher, chacune jusqu'à son trait. */
    private final class Verser extends Mecaniques.Doser {
        private static final float BAS = 170, HAUT = 84, RAYON = 40;
        private final float[][] zones = new float[3][];

        Verser() {
            super(Pharmacie.this, 0.52F);
            for (int i = 0; i < 3; i++) {
                float z = 0.5F + hasard.nextFloat() * 0.28F;
                zones[i] = new float[] {z, z + 0.13F};
            }
        }

        @Override
        float[] zone(int i) {
            return zones[i];
        }

        @Override
        float[] centre() {
            return new float[] {X, niveau()};
        }

        /** Hauteur de la surface : chaque solution a son tiers du bécher. */
        private float base(int i) {
            float h = 0;
            for (int k = 0; k < i; k++) h += (zones[k][0] + zones[k][1]) / 2;
            return BAS - 28 * h;
        }

        private float niveau() {
            int i = Math.min(e.faits(), 2);
            return base(i) - 28 * (e.faits() > 2 ? (zones[2][0] + zones[2][1]) / 2 : dose);
        }

        @Override
        String consigne() {
            return tient ? "Lâche quand le liquide arrive au trait vert" : dose > 0.02F ? "Encore un filet" : "Maintiens pour pencher le flacon";
        }

        @Override
        String tropPlein() {
            return "Trop versé, le mélange est faux";
        }

        @Override
        void tombe(float force) {
            if (hasard.nextInt(3) == 0) grain(X - 4 + hasard.nextInt(9), niveau() - 2, hasard.nextInt(51) - 25, -30 - hasard.nextInt(30), 0.3F, 0xF0000000 | SOLUTIONS[Math.min(e.faits(), 2)], 1.3F, 220);
            if (hasard.nextInt(9) == 0) Fabrication.son(SoundEvents.BOTTLE_FILL, 0.9F + 0.5F * dose, 0.18F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 178);
            becher(g, X, BAS, BAS - HAUT, RAYON, false);
            int n = Math.min(e.faits(), 2);
            for (int i = 0; i <= n; i++) {
                float b = base(i), h = i < e.faits() ? base(i) - 28 * (zones[i][0] + zones[i][1]) / 2 : niveau();
                if (b - h > 0.6F) liquide(g, X, b, h, RAYON, SOLUTIONS[i]);
            }
            float y = niveau();
            if (coule > 0.05F) {
                // le filet et ses ronds dans le liquide
                Dessin.ligne(g, X, 60, X, y, 4.4F * coule, ForgeScene.voile(SOLUTIONS[n], 0.95F));
                Dessin.ligne(g, X - 0.8F, 60, X - 0.8F, y, 1.2F * coule, 0x90FFFFFF);
                g.flush();
                float p = (float) (t * 2.4 % 1);
                g.pose().pushPose();
                g.pose().translate(X, y, 0);
                g.pose().scale(1, 0.74F, 1);
                Dessin.anneau(g, 0, 0, 5 + 26 * p, 1.6F, ForgeScene.voile(0xFFFFFF, 0.6F * (1 - p)), 0);
                g.flush();
                g.pose().popPose();
            }
            becher(g, X, BAS, BAS - HAUT, RAYON, true);
            if (e.faits() < 3) {
                // le trait à atteindre
                float a = base(n) - 28 * zones[n][0], b = base(n) - 28 * zones[n][1];
                Dessin.ligne(g, X + RAYON - 9, (a + b) / 2, X + RAYON + 7, (a + b) / 2, a - b, 0x908EE070);
                Dessin.ligne(g, X + RAYON - 9, a, X + RAYON + 7, a, 1, VERT);
                Dessin.ligne(g, X + RAYON - 9, b, X + RAYON + 7, b, 1, VERT);
                g.flush();
            }
            for (int i = 0; i < 3; i++) {
                if (i == n && e.faits() < 3) continue;
                float x = 78 + 34 * i;
                ForgeScene.ombre(g, x + 6, 166, 54, 26, 0.5F);
                flacon(g, FLACONS[i], x, 150, 150, 0, 3.4F);
            }
            if (e.faits() < 3) flacon(g, FLACONS[n], X + 3, 58 - 4 * (1 - coule), 260, 58 + 62 * coule, 5);
        }

        /** Tenu par le goulot : {@code penche} en degrés, 0 = debout. */
        private void flacon(GuiGraphics g, Modeles m, float x, float y, float z, float penche, float taille) {
            ForgeScene.outil(g, x, y, z, taille, 28, 1.15F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(penche));
                q.translate(0, penche == 0 ? 0 : -6.2F / 16, 0);
                m.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
        }
    }

    /** Le bouton ouvre le gaz : le mélange doit frémir sans déborder. */
    private final class Chauffer extends Mecaniques.Tenir {
        private static final float BAS = 120, HAUT = 52, RAYON = 38;
        private float flamme = 0.2F;

        Chauffer() {
            super(Pharmacie.this, 6.5F, 0.62F, 0.4F, 0.24F);
        }

        @Override
        String consigne() {
            return bon() ? "C'est la bonne température, tiens-la" : tient ? "Le gaz est ouvert, ça monte" : "Maintiens pour ouvrir le gaz";
        }

        @Override
        String tropHaut() {
            return "Trop chaud, le mélange déborde";
        }

        @Override
        float[] centre() {
            return new float[] {X, 95};
        }

        @Override
        void animer(float dt) {
            flamme = Mth.lerp(Math.min(1, dt * 7), flamme, tient ? 1 : 0.28F);
            if (hasard.nextFloat() < dt * 26 * valeur * valeur) grain(X - 24 + hasard.nextInt(49), HAUT + 10, hasard.nextInt(15) - 7, -24 - hasard.nextInt(26), 1.4F, 0x40FFFFFF, 12, -8);
            if (valeur > 0.35F && hasard.nextFloat() < dt * 4) Fabrication.son(SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 0.8F + 0.6F * valeur, 0.25F);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 190);
            piece(g, "rechaud", RECHAUD);
            ForgeScene.halo(g, X, 142, 170, 100, 0x4A90FF, 0.4F * flamme);
            feu(g, t, false);
            // le verre
            int c = melange(0x6E9A5C, 0xC89040, Mth.clamp(fait, 0, 1));
            float ecume = Math.max(0, valeur - 0.55F) * 34, y = 82 - ecume;
            becher(g, X, BAS, BAS - HAUT, RAYON, false);
            liquide(g, X, BAS, y, RAYON, c);
            for (int i = 0; i < 26; i++) {
                double p = (t * (0.5 + 0.9 * valeur) * (0.7 + i % 5 * 0.12) + i * 0.618) % 1;
                float k = Mth.clamp(valeur * 34 - i, 0, 1), x = X + (RAYON - 8) * Mth.sin(i * 12.9F), r = 1.2F + 1.8F * (float) p;
                if (k > 0) Dessin.anneau(g, x, Mth.lerp((float) p, BAS + 8, y), r, 1, ForgeScene.voile(0xFFFFFF, 0.55F * k), 0);
            }
            // l'écume monte quand c'est trop chaud
            if (ecume > 0) for (int i = 0; i < 30; i++) {
                double a = i * 2.4;
                float d = (RAYON - 3) * (float) Math.sqrt((i + 0.5F) / 30);
                Dessin.disque(g, X + d * (float) Math.cos(a), y + d * 0.74F * (float) Math.sin(a), 2.4F + 1.6F * Mth.sin((float) (t * 9 % 6283) + i), ForgeScene.voile(0xF4ECD8, Math.min(0.75F, ecume / 12)));
            }
            g.flush();
            becher(g, X, BAS, BAS - HAUT, RAYON, true);
            feu(g, t, true);
            if (valeur > 0.72F) ForgeScene.halo(g, X, 95, 150, 130, 0xFF5020, (valeur - 0.72F) * 1.8F);
        }

        /** La couronne de flammes : celles de derrière, puis celles qui lèchent le verre par devant. */
        private void feu(GuiGraphics g, double t, boolean devant) {
            for (int s = 0; s < 3; s++) {
                ForgeScene.Lot lot = new ForgeScene.Lot(g, "flamme" + s, true);
                for (int i = s; i < 18; i += 3) {
                    double a = i * Math.PI / 9;
                    if (Math.sin(a) > 0.05 != devant) continue;
                    float h = (13 + 25 * flamme) * (0.8F + 0.25F * Mth.sin((float) (t * 17 % 6283) + i * 2)), x = X + 31 * (float) Math.cos(a), y = 142 + 19 * (float) Math.sin(a) - h * 0.42F;
                    lot.pose(x, y, h * 0.6F, h, 0, 0xF04884FF);
                    lot.pose(x, y + h * 0.16F, h * 0.34F, h * 0.6F, 0, valeur > 0.8F ? 0xF0FFB060 : 0xF0C0E4FF);
                }
                lot.fin();
            }
        }
    }

    /** L'entonnoir glisse sur sa barre : l'objet se remplit de gouttes claires, sans les gouttes brunes. */
    private final class Filtrer extends Jeu {
        private static final float BARRE = -12, BEC = 125, SOL = 168;
        private static final int PAR_COUP = 5;
        private static final float[] SUPPORT = {46, 33 + BARRE, 356, 117}, ENTONNOIR = {172, 33 + BARRE, 104, 108};
        private final java.util.List<float[]> gouttes = new java.util.ArrayList<>();
        private float x = X, objetX = X, temps = hasard.nextFloat() * 6, prochaine = 0.6F;
        private int prises, brunes;

        Filtrer() {
            super(Pharmacie.this);
        }

        @Override
        String consigne() {
            return "Attrape les gouttes vertes, évite les brunes";
        }

        @Override
        void avancer(float dt, float mx, float my) {
            temps += dt;
            x = X + 78 * (0.7F * Mth.sin(temps * 1.05F) + 0.3F * Mth.sin(temps * 2.1F + 2));
            objetX = Mth.lerp(Math.min(1, dt * 14), objetX, Mth.clamp(mx, 90, 358));
            if ((prochaine -= dt) < 0) {
                // jamais deux brunes de suite
                boolean brune = brunes == 0 && hasard.nextInt(3) == 0;
                brunes = brune ? 1 : 0;
                prochaine = 0.52F - 0.06F * e.faits();
                gouttes.add(new float[] {x, BEC, 0, brune ? 1 : 0});
                Fabrication.son(SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, brune ? 0.7F : 1.4F, 0.35F);
            }
            for (int i = gouttes.size() - 1; i >= 0; i--) {
                float[] p = gouttes.get(i);
                p[2] += dt * 210;
                p[1] += p[2] * dt;
                if (p[1] < SOL - 12) continue;
                gouttes.remove(i);
                boolean prise = Math.abs(p[0] - objetX) < 24;
                int c = p[3] > 0 ? 0xF07A4A24 : 0xFF7AE0A0;
                for (int k = 0; k < 7; k++) grain(p[0], prise ? SOL - 12 : SOL + 8, hasard.nextInt(81) - 40, -30 - hasard.nextInt(40), 0.35F, c, 1.2F, 220);
                if (!prise) continue;
                if (p[3] > 0) rate("Une goutte sale, la préparation est gâchée");
                else if (++prises >= PAR_COUP) {
                    prises = 0;
                    e.reussi(objetX, SOL - 6);
                } else Fabrication.son(SoundEvents.POINTED_DRIPSTONE_DRIP_WATER_INTO_CAULDRON, 1.3F + 0.1F * prises, 0.5F);
            }
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g, 132);
            piece(g, "support_filtre", SUPPORT);
            ForgeScene.ombre(g, objetX + 4, SOL + 12, 100, 46, 0.65F);
            objet(g, objetX, SOL, ForgeScene.COUCHE, 1, 0.52F);
            float fait = Math.min(1, (e.faits() * PAR_COUP + prises) / (float) (PAR_COUP * e.coups()));
            devant(g, 210, () -> {
                ForgeScene.halo(g, objetX, SOL, 110, 80, 0x70E0A0, 0.5F * fait);
                for (float[] p : gouttes) {
                    int c = p[3] > 0 ? 0xFF7A4A24 : 0xFF6AD892;
                    Dessin.disque(g, p[0], p[1], 3.4F, c);
                    Dessin.ligne(g, p[0], p[1] - 7, p[0], p[1] - 1, 2, c);
                    Dessin.disque(g, p[0] - 1, p[1] - 0.6F, 1, 0xB0FFFFFF);
                }
                g.flush();
                for (float[] p : gouttes) if (p[3] == 0) ForgeScene.halo(g, p[0], p[1], 24, 24, 0x60E090, 0.6F);
                float[] c = ENTONNOIR.clone();
                c[0] += x - X;
                piece(g, "entonnoir", c);
                // la goutte qui se forme annonce la suivante
                float k = Mth.clamp(1 - prochaine / 0.4F, 0, 1);
                Dessin.disque(g, x, BEC, 2.8F * k, brunes == 0 ? 0xFF8AD0A0 : 0xFF6AD892);
                g.flush();
            });
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            ForgeScene.cadran(g, 404, 62, e.icone(), (e.faits() * PAR_COUP + prises) / (float) (PAR_COUP * e.coups()), 0xFFE8DCC0);
        }
    }
}
