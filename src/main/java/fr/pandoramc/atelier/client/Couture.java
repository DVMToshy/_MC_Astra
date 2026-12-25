package fr.pandoramc.atelier.client;

import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** La table de couture : couper autour du patron, épingler, piquer à la machine, finir à la main, puis repasser l'objet. */
final class Couture extends Etabli {
    private static final float[] TISSU_HAUT = {80, 67, 289, 24}, TISSU_BAS = {55, 141, 338, 30}, TISSU = {60, 79, 329, 74}, COUCHES = {63, 76, 322, 81}, OURLET = {63, 73, 322, 84}, PELOTE = {14, 116, 54, 63};
    private static final int FIL = 0xFFD8402E;

    Couture(Fabrication f) {
        super(f, Dossier.COUTURE);
    }

    @Override
    Jeu creer(String etape) {
        return switch (etape) {
            case "couper" -> new Couper();
            case "epingler" -> new Epingler();
            case "piquer" -> new Piquer();
            case "coudre" -> new Coudre();
            default -> new Repasser();
        };
    }

    private static void decor(GuiGraphics g) {
        ForgeScene.decor(g, "metiers/couture", 1);
        ForgeScene.ombre(g, X + 4, 124, 400, 110, 0.6F);
    }

    /** Un trait de coupe au-dessus du patron, l'autre en dessous ; le même que dans l'image du tissu. */
    private final class Couper extends Mecaniques.Suivre {
        private final float[] part = new float[2];

        Couper() {
            super(Couture.this, 6.5F, 175);
        }

        @Override
        float[][] trace(int i) {
            int n = 40;
            float[][] p = new float[n + 1][];
            for (int k = 0; k <= n; k++) {
                float x = i == 0 ? Mth.lerp(k / (float) n, 80, 368) : Mth.lerp(k / (float) n, 384, 62);
                p[k] = new float[] {x, 116 + (i == 0 ? -1 : 1) * (31 + 6 * Mth.sin((x - 224) / 24 + (i == 0 ? 0 : 1.3F)))};
            }
            return p;
        }

        @Override
        String consigne() {
            return tient ? "Suis le trait autour du patron" : "Pose les ciseaux sur le cercle et garde le clic";
        }

        @Override
        String dehors() {
            return "Coupé à côté du trait";
        }

        @Override
        String tropVite() {
            return "Trop vite, le tissu se déchire";
        }

        @Override
        void avance(float x, float y) {
            if (hasard.nextInt(8) == 0) Fabrication.son(SoundEvents.SHEEP_SHEAR, 1.5F + hasard.nextFloat() * 0.2F, 0.22F);
            if (hasard.nextInt(4) == 0) grain(x, y, hasard.nextInt(41) - 20, -10 - hasard.nextInt(16), 0.7F, 0xE07090C0, 1.2F, 60);
        }

        @Override
        void animer(float dt) {
            for (int i = 0; i < 2; i++) if (i < e.faits()) part[i] = Math.min(1, part[i] + dt * 2);
        }

        private void chute(GuiGraphics g, String nom, float[] c, float p, float dy) {
            morceau(g, nom, c, new float[][] {{c[0], c[1]}, {c[0], c[1] + c[3]}, {c[0] + c[2], c[1] + c[3]}, {c[0] + c[2], c[1]}}, 10 * p, dy * p * p, 1 - p * p);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            piece(g, "tissu_milieu", TISSU);
            chute(g, "tissu_haut", TISSU_HAUT, part[0], -30);
            chute(g, "tissu_bas", TISSU_BAS, part[1], 34);
            ligne(g, 0xD8FFF6E0, 0xE00C1420, 1.7F);
            float[] p = point(fait);
            boolean pose = tient || e.faits() > 1;
            float x = pose ? p[0] : mx, y = pose ? p[1] : my - 6, ouvert = tient ? 9 + 8 * Mth.sin(fait * 0.35F) : 13;
            float cap = -Mth.RAD_TO_DEG * p[2] - 90;
            ForgeScene.ombre(g, x + 4, y + 12, 110, 60, 0.4F);
            outil(g, q -> Modeles.ciseaux(q, g.bufferSource(), LightTexture.FULL_BRIGHT, ouvert), x, y, 200, 5.4F, cap, 10, 0, 5, 0);
        }
    }

    /** Trois épingles à planter sur les marques à la craie. */
    private final class Epingler extends Mecaniques.Poser {
        private final float[][] marques = new float[3][];
        private float plante;

        Epingler() {
            super(Couture.this, PELOTE[0] + PELOTE[2] / 2, PELOTE[1] + 20, 27, 6);
            for (int i = 0; i < 3; i++) marques[i] = new float[] {128 + 96 * i + hasard.nextInt(31) - 15, (hasard.nextBoolean() ? 92 : 130) + hasard.nextInt(7) - 3};
        }

        @Override
        float[] cible(int i) {
            return marques[Math.min(i, 2)];
        }

        @Override
        String consigne() {
            return porte ? "Pose la pointe juste sur la croix" : "Prends une épingle sur la pelote rouge";
        }

        @Override
        String aCote() {
            return "L'épingle est à côté de la marque";
        }

        @Override
        void pose(float x, float y) {
            plante = 1;
            Fabrication.son(SoundEvents.WOOL_PLACE, 1.8F, 0.5F);
        }

        @Override
        void animer(float dt) {
            plante = Math.max(0, plante - dt * 5);
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            piece(g, "couches", COUCHES);
            ForgeScene.ombre(g, PELOTE[0] + 34, PELOTE[1] + 44, 90, 44, 0.6F);
            piece(g, "pelote", PELOTE);
            for (int i = posees.size(); i < 3; i++) {
                float[] c = marques[i];
                int craie = ForgeScene.voile(0xF6F0E4, i == e.faits() ? 1 : 0.5F);
                Dessin.ligne(g, c[0] - 5, c[1] - 3.6F, c[0] + 5, c[1] + 3.6F, 1.6F, craie);
                Dessin.ligne(g, c[0] - 5, c[1] + 3.6F, c[0] + 5, c[1] - 3.6F, 1.6F, craie);
            }
            g.flush();
            for (int i = 0; i < posees.size(); i++) {
                float[] c = posees.get(i);
                float k = i == posees.size() - 1 ? plante : 0;
                ForgeScene.ombre(g, c[0] + 10, c[1] + 6, 40, 16, 0.5F);
                outil(g, Modeles.EPINGLE, c[0], c[1] - 8 * k, 160, 6.6F, 36, 4, 0, -1.4F * (1 - k), 0);
            }
            if (porte) {
                ForgeScene.ombre(g, mx + 14, my + 14, 40, 16, 0.35F);
                outil(g, Modeles.EPINGLE, mx, my, 200, 7.2F, 36, 8, 0, 0, 0);
            }
        }
    }

    /** Le tissu défile sous l'aiguille : la souris le guide pour que la ligne de craie reste sous le pied. */
    private final class Piquer extends Jeu {
        private static final float AIGUILLE_Y = 104, LONG = 620, LARGE = 210, DEVANT = 200;
        private float fait, vitesse, ecart, dehors, glisse, tourne;
        private final float a = hasard.nextFloat() * 6, b = hasard.nextFloat() * 6;
        /** Là où l'aiguille a vraiment piqué. */
        private final java.util.List<float[]> points = new java.util.ArrayList<>();

        Piquer() {
            super(Couture.this);
        }

        /** La ligne de craie, en travers du tissu, à cette distance du début. */
        private float craie(float d) {
            float debut = Mth.clamp(d / 70, 0, 1);
            return debut * (30 * Mth.sin(d / 52 + a) + 15 * Mth.sin(d / 23 + b)) * (0.75F + 0.35F * Mth.clamp(d / LONG, 0, 1));
        }

        @Override
        String consigne() {
            return tient ? "Guide le tissu : la ligne reste sous l'aiguille" : "Garde le clic pour coudre, lâche pour ralentir";
        }

        @Override
        void avancer(float dt, float mx, float my) {
            glisse = Mth.lerp(Math.min(1, dt * 11), glisse, Mth.clamp(mx - X, -90, 90));
            vitesse = Mth.clamp(vitesse + dt * (tient ? 55 : -150), 0, 62 + 26 * fait / LONG);
            fait += vitesse * dt;
            tourne += vitesse * dt * 0.35F;
            ecart = glisse + craie(fait);
            if (vitesse > 4) {
                if (points.isEmpty() || fait - points.getLast()[0] > 6) {
                    points.add(new float[] {fait, -glisse});
                    Fabrication.son(SoundEvents.WOOL_HIT, 1.7F, 0.16F);
                    if (hasard.nextInt(3) == 0) grain(X, AIGUILLE_Y, hasard.nextInt(31) - 15, -12, 0.6F, 0xD0D8C090, 1, 40);
                }
                dehors = Math.abs(ecart) > 9 ? dehors + dt : Math.max(0, dehors - dt * 2);
                if (dehors > 0.4F) {
                    dehors = 0;
                    vitesse = 0;
                    rate("La couture a dévié");
                    // on défait les derniers points
                    fait = Math.max(e.faits() * LONG / 2, fait - 46);
                    points.removeIf(p -> p[0] > fait);
                }
            }
            if (fait >= LONG / 2 * (e.faits() + 1)) e.reussi(X, AIGUILLE_Y);
        }

        @Override
        void animer(float dt) {
            // la machine ralentit toute seule quand on ne peut plus agir
            if (e.faits() >= e.coups()) vitesse = Math.max(0, vitesse - dt * 120);
        }

        private float y(float d) {
            return AIGUILLE_Y + d - fait;
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            ForgeScene.decor(g, "metiers/machine", 1);
            float x = X + glisse, v = -fait / LARGE, haut = 50;
            ForgeScene.ombre(g, x + 6, 150, LARGE + 60, 260, 0.5F);
            // le tissu : la même image, répétée, qui monte avec la couture
            new ForgeScene.Lot(g, "metiers/etoffe_plate", false).pose(x, (haut + DEVANT + 30) / 2, LARGE, DEVANT + 30 - haut, 0, 0xFFFFFFFF, 0, (haut - AIGUILLE_Y) / LARGE - v, 1, (DEVANT + 30 - AIGUILLE_Y) / LARGE - v).fin();
            for (float d = fait - fait % 9; d < Math.min(LONG, fait + DEVANT + 30 - AIGUILLE_Y); d += 9) {
                float d0 = Math.max(d, fait), d1 = d + 5.6F;
                if (d1 > d0) Dessin.ligne(g, x + craie(d0), y(d0), x + craie(d1), y(d1), 2.2F, 0xF0FFFFFF);
            }
            for (float[] p : points) if (y(p[0]) > haut) {
                Dessin.ligne(g, x + p[1] + 0.8F, y(p[0]) - 0.6F, x + p[1] + 0.8F, y(p[0]) - 4.6F, 2, 0x80100804);
                Dessin.ligne(g, x + p[1], y(p[0]) - 1, x + p[1], y(p[0]) - 5, 1.8F, FIL);
            }
            g.flush();
            ForgeScene.ombre(g, X + 10, 84, 190, 70, 0.8F);
            float pique = vitesse > 1 ? 0.5F + 0.5F * Mth.sin(tourne * 3) : 1;
            Dessin.ligne(g, X, 80, X, AIGUILLE_Y - 10 * pique, 2.4F, 0xFF3C4246);
            Dessin.ligne(g, X - 0.4F, 80, X - 0.4F, AIGUILLE_Y - 10 * pique, 1, 0xFFE4E8EA);
            // le fil descend de la machine
            Dessin.ligne(g, X + 3, 80, X + 0.6F, AIGUILLE_Y - 4 - 10 * pique, 0.9F, FIL);
            g.flush();
            float tremble = vitesse > 1 ? 0.5F * Mth.sin(tourne * 6) : 0;
            g.pose().pushPose();
            g.pose().translate(0, tremble, 0);
            ForgeScene.decor(g, "metiers/machine_avant", 1);
            g.pose().popPose();
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            boolean bon = Math.abs(ecart) <= 9;
            if (vitesse < 2 && !tient) ForgeScene.halo(g, X, AIGUILLE_Y, 60, 50, 0xFFE8C0, 0.5F);
            ForgeScene.cercle(g, X, AIGUILLE_Y, 10, 2, bon ? VERT : 0xFFFF7A50, 0.9F);
            ForgeScene.jauge(g, dehors / 0.4F, 0, 0.6F, false, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), fait / LONG, 0xFFE8DCC0);
        }
    }

    /** Trois points à la main : piquer à gauche, passer à droite, tirer le fil juste assez. */
    private final class Coudre extends Jeu {
        private static final float GAUCHE = 204, DROITE = 244;
        private boolean passe;
        private float tension;

        Coudre() {
            super(Couture.this);
        }

        private float ligne(int i) {
            return 91 + 21 * i;
        }

        private float bas() {
            return 0.46F + 0.05F * e.faits();
        }

        @Override
        String consigne() {
            return !tient ? "Pique l'aiguille dans le cercle de gauche" : !passe ? "Passe de l'autre côté, vers la droite" : "Tire le fil, lâche dans le vert";
        }

        @Override
        void presser(float x, float y) {
            tient = Math.hypot(x - GAUCHE, y - ligne(e.faits())) < 15;
            if (tient) Fabrication.son(SoundEvents.WOOL_PLACE, 1.8F, 0.4F);
            passe = false;
            tension = 0;
        }

        @Override
        void relacher() {
            if (!tient) return;
            tient = false;
            if (passe && tension > 0.08F) {
                if (tension >= bas()) {
                    e.reussi(X, ligne(e.faits()));
                    return;
                }
                rate("Le point est trop lâche");
            }
            passe = false;
            tension = 0;
        }

        @Override
        void suivant() {
            passe = false;
            tension = 0;
        }

        @Override
        void avancer(float dt, float mx, float my) {
            if (!tient) return;
            float y = ligne(e.faits());
            if (!passe && mx > DROITE - 4 && Math.abs(my - y) < 16) {
                passe = true;
                Fabrication.son(SoundEvents.WOOL_PLACE, 1.5F, 0.4F);
            }
            if (!passe) return;
            tension = Mth.clamp((float) Math.hypot(mx - DROITE, my - y) / 118, 0, 1.1F);
            if (tension > bas() + 0.26F) {
                rate("Trop tiré, le fil casse");
                passe = false;
                tension = 0;
                for (int i = 0; i < 10; i++) grain(DROITE, y, hasard.nextInt(121) - 60, -30 - hasard.nextInt(50), 0.6F, 0xF0D8402E, 1.6F, 140);
            }
        }

        /** Un brin de fil avec son ombre, un peu détendu au milieu. */
        private void fil(GuiGraphics g, float x0, float y0, float x1, float y1, float mou) {
            for (int s = 0; s < 2; s++) {
                float px = x0, py = y0;
                for (int i = 1; i <= 10; i++) {
                    float k = i / 10F, x = Mth.lerp(k, x0, x1), y = Mth.lerp(k, y0, y1) + mou * Mth.sin(k * Mth.PI) + (s == 0 ? 2 : 0);
                    Dessin.ligne(g, px, py + (s == 0 && i == 1 ? 2 : 0), x, y, 2, s == 0 ? 0x70100804 : FIL);
                    px = x;
                    py = y;
                }
            }
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            piece(g, "ourlet", OURLET);
            for (int i = 0; i < 3; i++) {
                float y = ligne(i);
                if (i < e.faits()) {
                    fil(g, GAUCHE, y, DROITE, y, 0);
                    if (i > 0) fil(g, DROITE, ligne(i - 1), GAUCHE, y, 0);
                }
                Dessin.disque(g, GAUCHE, y, 1.8F, 0xFF120A06);
                Dessin.disque(g, DROITE, y, 1.8F, 0xFF120A06);
            }
            int i = Math.min(e.faits(), 2);
            float y = ligne(i), x = mx, h = my;
            boolean reste = e.faits() < 3;
            if (reste && i > 0 && (tient || passe)) fil(g, DROITE, ligne(i - 1), GAUCHE, y, 3 * (1 - tension));
            if (tient && passe) {
                fil(g, GAUCHE, y, DROITE, y, 3 * (1 - Math.min(1, tension / bas())));
                fil(g, DROITE, y, x, h, 16 * Math.max(0, 1 - tension / bas()));
            } else if (tient) fil(g, GAUCHE, y, x, h, 8);
            else if (i > 0) fil(g, DROITE, ligne(i - 1), x, h, 18);
            g.flush();
            ForgeScene.ombre(g, x - 10, h + 10, 60, 24, 0.4F);
            // la pointe devant quand on pique, le chas devant quand on tire
            float cap = tient && passe ? (float) Math.toDegrees(Math.atan2(y - h, x - DROITE)) - 90 + 180 : -58;
            outil(g, Modeles.AIGUILLE, x, h, 220, 5.6F, tient && passe ? cap : cap, tient && !passe ? 14 : 24, 0, tient && passe ? -11 : 0, 0);
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            float y = ligne(e.faits()), bat = 2 * Mth.sin((float) (t * 5 % 6283));
            if (!tient || !passe) {
                float x = tient ? DROITE : GAUCHE;
                ForgeScene.halo(g, x, y, 46, 36, 0xFFE8C0, 0.5F);
                ForgeScene.cercle(g, x, y, 8 + bat, 2, CRAIE, 1);
            }
            ForgeScene.jauge(g, tension, bas(), bas() + 0.2F, false, t);
        }
    }

    /** Le fer brûle le tissu s'il s'arrête. */
    private final class Repasser extends Mecaniques.Frotter {
        private float brule;

        Repasser() {
            super(Couture.this, 17, 58, 38, 23, 62);
        }

        @Override
        String consigne() {
            return "Garde le clic et repasse partout sans t'arrêter";
        }

        @Override
        void frotte(float x, float y, float d) {
            if (hasard.nextInt(3) == 0) grain(x - 14 + hasard.nextInt(29), y - 8, hasard.nextInt(21) - 10, -26 - hasard.nextInt(26), 1.1F, 0x50FFFFFF, 11, -8);
            if (hasard.nextInt(12) == 0) Fabrication.son(SoundEvents.FIRE_EXTINGUISH, 1.8F, 0.08F);
        }

        @Override
        void avancer(float dt, float mx, float my) {
            super.avancer(dt, mx, my);
            boolean dessus = Math.hypot((mx - X) / 74, (my - Y) / 52) < 1;
            brule = Mth.clamp(brule + dt * (tient && dessus ? 0.95F - bouge / 85 : -0.9F), 0, 1);
            if (brule >= 1) {
                brule = 0.3F;
                rate("Trop longtemps, le tissu brûle");
                for (int i = 0; i < 18; i++) grain(mx - 14 + hasard.nextInt(29), my - 8, hasard.nextInt(41) - 20, -30 - hasard.nextInt(40), 1.4F, 0x90302820, 14, -10);
            }
        }

        @Override
        void dessiner(GuiGraphics g, double t) {
            decor(g);
            ForgeScene.ombre(g, X + 5, Y + 10, 200, 84, 0.6F);
            objet(g, X, Y, ForgeScene.COUCHE, 1);
            taches(g, "pli", 54, 44, 0.85F);
            float x = mx, y = my, leve = tient ? 0 : 9;
            ForgeScene.ombre(g, x + 5, y + 10 + leve, 110, 70, 0.55F);
            outil(g, Modeles.FER, x, y - leve, 270, 4.6F, 24 + 5 * Mth.sin((float) (t * 2 % 6283)), 0, 180, 0, 1.8F);
            if (brule > 0.5F) devant(g, 360, () -> ForgeScene.halo(g, x, y, 90, 70, 0xFF5A20, (brule - 0.5F) * 1.4F));
        }

        @Override
        void reperes(GuiGraphics g, double t) {
            ForgeScene.jauge(g, brule, 0, 0.66F, false, t);
            ForgeScene.cadran(g, 376, 62, e.icone(), 1 - reste(), 0xFFE8DCC0);
        }
    }
}
