package fr.pandoramc.atelier.client;

import java.util.Random;

import fr.pandoramc.atelier.Atelier;
import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** Les gestes des métiers, joués autour de l'objet : {@link Atelier#COUPS} réussites pour finir. Coordonnées sur le plan 448×252 de l'écran. */
abstract class Geste {
    private static final int VERT = 0xFF8EE070, OMBRE = 0xB4100C08, CRAIE = 0xFFF4EAD0;

    final Fabrication f;
    final float cx, cy;
    final Random hasard = new Random();

    Geste(Fabrication f) {
        this.f = f;
        this.cx = f.cx;
        this.cy = f.cy;
    }

    static Geste pour(Dossier d, Fabrication f) {
        return switch (d) {
            case FORTUNE -> new Enrouler(f);
            case MUNITIONS -> new Presser(f);
            case MENUISIER -> new Scier(f);
            case COUTURE -> new Coudre(f);
            case PHARMACIE -> new Verser(f);
            case ELECTRONIQUE -> new Souder(f);
            case MECANICIEN -> new Serrer(f);
            case FORGE -> new Marteler(f);
        };
    }

    abstract String consigne();

    /** Clic, ou barre d'espace ({@code x} et {@code y} valent alors NaN). */
    abstract void presser(float x, float y);

    void relacher() {
    }

    abstract void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now);

    /** Secondes depuis la dernière image, sans saut après un ralentissement. */
    private long avant;

    final float pas(long now) {
        float dt = avant == 0 ? 0 : Math.min(0.1F, (now - avant) / 1000F);
        avant = now;
        return dt;
    }

    /** Forge : frapper quand le cercle qui se resserre touche l'anneau clair. */
    private static final class Marteler extends Geste {
        private float x, y, r, attente;

        Marteler(Fabrication f) {
            super(f);
            suivant();
        }

        private void suivant() {
            x = cx + hasard.nextInt(61) - 30;
            y = cy + hasard.nextInt(41) - 20;
            r = 36;
            attente = 0.35F;
        }

        @Override
        String consigne() {
            return "Frappe quand les deux cercles se touchent";
        }

        @Override
        void presser(float mx, float my) {
            if (attente > 0) return;
            if (r >= 8.5F && r <= 17) f.reussi();
            else f.rate(r > 17 ? "Trop tôt" : "Trop tard");
            suivant();
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            float dt = pas(now);
            if (attente > 0) {
                attente -= dt;
                return;
            }
            r -= dt * (26 + 4 * f.coups());
            if (r < 6) {
                f.rate("Trop tard");
                suivant();
                return;
            }
            boolean bon = r >= 8.5F && r <= 17;
            Dessin.disque(g, x, y, 12, 0x58FF7A20);
            Dessin.anneau(g, x, y, 12.5F, 5, OMBRE, 0);
            Dessin.anneau(g, x, y, 12.5F, 3, bon ? VERT : CRAIE, 0);
            Dessin.anneau(g, x, y, r, 3.4F, OMBRE, 0);
            Dessin.anneau(g, x, y, r, 1.8F, 0xFFFF9A30, 0);
        }
    }

    /** Mécanicien : quatre boulons, cliquer quand l'aiguille passe dans la zone verte. */
    private static final class Serrer extends Geste {
        private double angle, zone;

        Serrer(Fabrication f) {
            super(f);
            zone = hasard.nextDouble() * Math.PI * 2;
        }

        private double demi() {
            return 0.56 - 0.05 * f.coups();
        }

        @Override
        String consigne() {
            return "Serre quand l'aiguille est dans le vert";
        }

        @Override
        void presser(float mx, float my) {
            if (Math.abs(Mth.wrapDegrees(Math.toDegrees(angle - zone))) <= Math.toDegrees(demi()) + 3) f.reussi();
            else f.rate("Le boulon a glissé");
            zone = angle + 2 + hasard.nextDouble() * 2.4;
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            angle += pas(now) * (2.9 + 0.45 * f.coups());
            for (int i = 0; i < Atelier.COUPS; i++) {
                float x = cx + (i == 0 || i == 3 ? -40 : 40), y = cy + (i < 2 ? -26 : 26);
                boolean fait = i < f.coups(), actif = i == f.coups();
                if (actif) {
                    Dessin.disque(g, x, y, 21, 0xA0100C08);
                    Dessin.anneau(g, x, y, 17, 4, 0x60FFFFFF, 0);
                    Dessin.arc(g, x, y, 17, 5, zone - demi(), zone + demi(), VERT);
                    Dessin.ligne(g, x, y, x + 20 * (float) Math.cos(angle), y + 20 * (float) Math.sin(angle), 1.8F, 0xFFFFF4DC);
                }
                // tête hexagonale, tournée tant qu'elle n'est pas serrée
                double t = fait ? 0 : actif ? angle * 0.25 : 0.4;
                for (int c = 0; c < 6; c++) {
                    double a = t + c * Math.PI / 3, b = a + Math.PI / 3;
                    Dessin.ligne(g, x + 4 * (float) Math.cos((a + b) / 2), y + 4 * (float) Math.sin((a + b) / 2), x, y, 8.4F, fait ? 0xFFB8C0C4 : 0xFF7C7468);
                }
                Dessin.disque(g, x, y, 3, fait ? 0xFF8A9296 : 0xFF544C42);
            }
        }
    }

    /** Munitions : maintenir pour baisser le levier de la presse, lâcher dans la zone verte. */
    private static final class Presser extends Geste {
        private float v, zone = 0.6F;
        private boolean tient;

        Presser(Fabrication f) {
            super(f);
        }

        @Override
        String consigne() {
            return "Maintiens, puis lâche dans le vert";
        }

        @Override
        void presser(float mx, float my) {
            if (v < 0.05F) tient = true;
        }

        @Override
        void relacher() {
            if (!tient) return;
            tient = false;
            if (v < 0.12F) return; // simple clic
            if (v >= zone && v <= zone + 0.22F) f.reussi();
            else f.rate(v < zone ? "Pas assez serré" : "Trop serré");
            zone = 0.42F + hasard.nextFloat() * 0.32F;
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            float dt = pas(now);
            if (tient) {
                v += dt * (0.62F + 0.08F * f.coups());
                if (v >= 1) {
                    tient = false;
                    f.rate("Trop serré");
                }
            } else v = Math.max(0, v - dt * 3.5F);
            float x = cx + 58, haut = cy - 44, h = 88;
            Dessin.ligne(g, x, haut - 3, x, haut + h + 3, 13, OMBRE);
            Dessin.ligne(g, x, haut, x, haut + h, 8, 0xFF4A443C);
            if (v == 0 || tient) Dessin.ligne(g, x, haut + h * zone, x, haut + h * (zone + 0.22F), 8, VERT);
            float y = haut + h * v;
            // le levier et sa poignée
            Dessin.ligne(g, x - 34, y - 9 + 14 * v, x, y, 7, OMBRE);
            Dessin.ligne(g, x - 34, y - 9 + 14 * v, x, y, 4, 0xFFB4382A);
            Dessin.disque(g, x, y, 7.5F, OMBRE);
            Dessin.disque(g, x, y, 5.5F, 0xFFE8DCC0);
        }
    }

    /** Pharmacie : maintenir pour verser, lâcher au niveau du trait ; quatre doses. */
    private static final class Verser extends Geste {
        private static final float DOSE = 0.225F, HAUT = 0.04F, BAS = 0.035F;
        private float niveau;
        private boolean tient;

        Verser(Fabrication f) {
            super(f);
        }

        private float cible() {
            return DOSE * (f.coups() + 1);
        }

        @Override
        String consigne() {
            return "Maintiens pour verser, lâche sur le trait";
        }

        @Override
        void presser(float mx, float my) {
            tient = true;
        }

        @Override
        void relacher() {
            tient = false;
            if (niveau >= cible() - BAS) {
                niveau = cible();
                f.reussi();
            }
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            float dt = pas(now);
            if (tient) niveau += dt * (0.17F + 0.02F * f.coups());
            if (niveau > cible() + HAUT) {
                tient = false;
                niveau = DOSE * f.coups();
                f.rate("Trop versé");
            }
            float x = cx + 50, bas0 = cy + 46, h = 92, l = 24;
            Dessin.ligne(g, x, bas0 - h - 2, x, bas0 + 3, l + 6, OMBRE);
            Dessin.ligne(g, x, bas0 - h, x, bas0, l, 0x50D8ECF0);
            float y = bas0 - h * niveau;
            if (niveau > 0) {
                Dessin.ligne(g, x, y, x, bas0, l, 0xE03AA898);
                Dessin.ligne(g, x - l / 2, y, x + l / 2, y, 1.5F, 0xFF9CF0DC);
            }
            if (tient) Dessin.ligne(g, x, bas0 - h - 14, x, y, 2.6F, 0xF04CC4B0);
            for (int i = 0; i < Atelier.COUPS; i++) {
                float t = bas0 - h * DOSE * (i + 1);
                boolean actif = i == f.coups();
                if (actif) Dessin.ligne(g, x, t - h * HAUT, x, t + h * BAS, l, 0x708EE070);
                Dessin.ligne(g, x - l / 2, t, x + (actif ? l / 2 : 0), t, actif ? 1.6F : 1, actif ? 0xFFF4FFE8 : 0xA0F4EAD0);
            }
            for (int s = -1; s <= 1; s += 2) Dessin.ligne(g, x + s * (l / 2 + 1), bas0 - h, x + s * (l / 2 + 1), bas0 + 1, 2, 0xE0E8F4F4);
            Dessin.ligne(g, x - l / 2 - 1, bas0 + 1, x + l / 2 + 1, bas0 + 1, 2, 0xE0E8F4F4);
        }
    }

    /** Menuisier : scier d'avant en arrière sans quitter le trait. */
    private static final class Scier extends Geste {
        private static final double[] ANGLES = {-0.2, 0.28, -0.5, 0.05};
        private static final float LONG = 58, TRAJET = 330;
        private float fait, dernier = Float.NaN;
        private boolean tient;

        Scier(Fabrication f) {
            super(f);
        }

        @Override
        String consigne() {
            return "Maintiens et fais des allers-retours sur le trait";
        }

        @Override
        void presser(float mx, float my) {
            tient = !Float.isNaN(mx);
            dernier = Float.NaN;
        }

        @Override
        void relacher() {
            tient = false;
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            float c = (float) Math.cos(ANGLES[f.coups()]), s = (float) Math.sin(ANGLES[f.coups()]);
            float lelong = (mx - cx) * c + (my - cy) * s, ecart = Math.abs((my - cy) * c - (mx - cx) * s);
            if (tient) {
                if (Float.isNaN(dernier)) {
                    // il faut commencer sur le trait
                    if (ecart <= 9 && Math.abs(lelong) <= LONG + 8) dernier = lelong;
                } else if (ecart > 13) {
                    tient = false;
                    f.rate("La scie a dérapé");
                } else {
                    float x = Mth.clamp(lelong, -LONG, LONG);
                    fait += Math.min(40, Math.abs(x - dernier));
                    dernier = x;
                }
            }
            float p = Math.min(1, fait / TRAJET);
            float ax = cx - LONG * c, ay = cy - LONG * s, bx = cx + LONG * c, by = cy + LONG * s;
            Dessin.ligne(g, ax, ay, bx, by, 18, 0x38100C08);
            Dessin.pointilles(g, ax, ay, bx, by, 2.4F, tient && !Float.isNaN(dernier) ? VERT : CRAIE);
            // l'entaille avance
            Dessin.ligne(g, ax, ay, ax + (bx - ax) * p, ay + (by - ay) * p, 4.4F, 0xFF1A0E06);
            Dessin.ligne(g, ax, ay + 1.4F, ax + (bx - ax) * p, ay + (by - ay) * p + 1.4F, 1.2F, 0xFFD8A868);
            if (tient && !Float.isNaN(dernier)) for (int i = 0; i < 5; i++) {
                float u = hasard.nextFloat() * 14, v = hasard.nextFloat() * 16 - 8;
                Dessin.disque(g, mx + v, my + u, 1.1F, 0xD0E0B070);
            }
            if (p >= 1) {
                fait = 0;
                tient = false;
                f.reussi();
            }
        }
    }

    /** Couture : piquer les points dans l'ordre avant que l'anneau se referme. */
    private static final class Coudre extends Geste {
        private static final int POINTS = 12, PAR_COUP = POINTS / Atelier.COUPS;
        private static final float DELAI = 2.2F;
        private int fait;
        private float reste = DELAI;

        Coudre(Fabrication f) {
            super(f);
        }

        private float x(int i) {
            return cx - 61 + i * 11;
        }

        private float y(int i) {
            return cy + (i % 2 == 0 ? -11 : 11) + 13 * Mth.sin(i * 0.55F);
        }

        @Override
        String consigne() {
            return "Pique les points un par un";
        }

        @Override
        void presser(float mx, float my) {
            if (Float.isNaN(mx) || Math.abs(mx - cx) > 90 || Math.abs(my - cy) > 66) return;
            reste = DELAI;
            if (Math.hypot(mx - x(fait), my - y(fait)) > 7) {
                f.rate("Piqué à côté");
                return;
            }
            fait++;
            Fabrication.son(SoundEvents.WOOL_PLACE, 1.5F, 0.5F);
            if (fait % PAR_COUP == 0) f.reussi();
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            float dt = pas(now);
            // le premier point attend le joueur
            if (fait > 0) reste -= dt;
            if (reste <= 0) {
                reste = DELAI;
                f.rate("Le fil s'est détendu");
            }
            for (int i = 1; i < POINTS; i++) {
                if (i < fait) {
                    Dessin.ligne(g, x(i - 1), y(i - 1), x(i), y(i), 3.6F, OMBRE);
                    Dessin.ligne(g, x(i - 1), y(i - 1), x(i), y(i), 2, 0xFFE04038);
                } else Dessin.pointilles(g, x(i - 1), y(i - 1), x(i), y(i), 1, 0x90F4EAD0);
            }
            if (fait > 0 && fait < POINTS) Dessin.ligne(g, x(fait - 1), y(fait - 1), mx, my, 1.1F, 0xFFE04038);
            for (int i = 0; i < POINTS; i++) {
                Dessin.disque(g, x(i), y(i), 3.4F, OMBRE);
                Dessin.disque(g, x(i), y(i), 2.2F, i < fait ? 0xFFE04038 : CRAIE);
            }
            if (fait < POINTS) {
                Dessin.anneau(g, x(fait), y(fait), 5 + 8 * reste / DELAI, 3, OMBRE, 0);
                Dessin.anneau(g, x(fait), y(fait), 5 + 8 * reste / DELAI, 1.6F, VERT, 0);
            }
        }
    }

    /** Électronicien : suivre la piste du circuit avec le fer, sans la quitter. */
    private static final class Souder extends Geste {
        private final float[] px = new float[6], py = new float[6];
        private float fait;
        private boolean tient;

        Souder(Fabrication f) {
            super(f);
            piste();
        }

        /** Une piste en marches d'escalier, différente à chaque fois. */
        private void piste() {
            float y1 = hasard.nextInt(57) - 28, y2 = y1 > 0 ? y1 - 30 - hasard.nextInt(12) : y1 + 30 + hasard.nextInt(12), y3 = hasard.nextInt(57) - 28;
            float a = -30 + hasard.nextInt(17), b = 12 + hasard.nextInt(19);
            float[] x = {-62, a, a, b, b, 62}, y = {y1, y1, y2, y2, y3, y3};
            for (int i = 0; i < 6; i++) {
                px[i] = cx + x[i];
                py[i] = cy + y[i];
            }
            fait = 0;
        }

        private float longueur(int i) {
            return (float) Math.hypot(px[i + 1] - px[i], py[i + 1] - py[i]);
        }

        private float total() {
            float t = 0;
            for (int i = 0; i < 5; i++) t += longueur(i);
            return t;
        }

        private float[] point(float d) {
            for (int i = 0; i < 5; i++) {
                float l = longueur(i);
                if (d <= l && l > 0) return new float[] {px[i] + (px[i + 1] - px[i]) * d / l, py[i] + (py[i + 1] - py[i]) * d / l};
                d -= l;
            }
            return new float[] {px[5], py[5]};
        }

        @Override
        String consigne() {
            return "Maintiens et suis la piste avec le fer";
        }

        @Override
        void presser(float mx, float my) {
            if (Float.isNaN(mx)) return;
            float[] p = point(fait);
            tient = Math.hypot(p[0] - mx, p[1] - my) <= 10;
        }

        @Override
        void relacher() {
            tient = false;
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            if (tient) {
                // le point de la piste le plus proche du fer, un peu plus loin que le dernier soudé
                float mieux = fait;
                double loin = 99;
                for (float d = fait; d <= Math.min(total(), fait + 26); d += 1) {
                    float[] p = point(d);
                    double e = Math.hypot(p[0] - mx, p[1] - my);
                    if (e < loin) {
                        loin = e;
                        mieux = d;
                    }
                }
                fait = mieux;
                if (loin > 9) {
                    tient = false;
                    fait = 0;
                    f.rate("Le fer a quitté la piste");
                }
            }
            for (int i = 0; i < 5; i++) Dessin.ligne(g, px[i], py[i], px[i + 1], py[i + 1], 9, OMBRE);
            for (int i = 0; i < 5; i++) Dessin.ligne(g, px[i], py[i], px[i + 1], py[i + 1], 4.4F, 0xFFC87838);
            float d = fait;
            for (int i = 0; i < 5 && d > 0; i++) {
                float l = longueur(i), k = l <= 0 ? 0 : Math.min(1, d / l);
                Dessin.ligne(g, px[i], py[i], px[i] + (px[i + 1] - px[i]) * k, py[i] + (py[i + 1] - py[i]) * k, 4.8F, 0xFFE4ECF0);
                d -= l;
            }
            for (int i = 0; i < 6; i += 5) {
                Dessin.disque(g, px[i], py[i], 7.5F, OMBRE);
                Dessin.disque(g, px[i], py[i], 5.5F, i == 0 && fait > 0 ? 0xFFE4ECF0 : 0xFFE0A050);
                Dessin.disque(g, px[i], py[i], 2, 0xFF201810);
            }
            float[] p = point(fait);
            Dessin.anneau(g, p[0], p[1], 9.5F, 1.8F, tient ? 0xFFFFB040 : VERT, tient ? 0 : 8);
            if (tient) Dessin.disque(g, p[0], p[1], 3.6F, 0xFFFFE8A0);
            if (tient && fait >= total() - 2) {
                tient = false;
                piste();
                f.reussi();
            }
        }
    }

    /** Fortune : tourner autour de l'objet pour l'attacher, sans aller trop vite. */
    private static final class Enrouler extends Geste {
        private static final double PAR_COUP = 1.5 * Math.PI * 2, LIMITE = 2.6 * Math.PI * 2;
        private double dernier = Double.NaN, tours, vite;

        Enrouler(Fabrication f) {
            super(f);
        }

        @Override
        String consigne() {
            return "Maintiens et tourne autour, sans tirer trop fort";
        }

        @Override
        void presser(float mx, float my) {
            dernier = Double.NaN;
        }

        @Override
        void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
            float dt = pas(now);
            double a = Math.atan2(my - cy, mx - cx), r = Math.hypot(mx - cx, my - cy), v = 0;
            boolean tient = bas && r > 14 && r < 84;
            if (tient && !Double.isNaN(dernier)) {
                double d = Math.toRadians(Mth.wrapDegrees(Math.toDegrees(a - dernier)));
                tours += d;
                if (dt > 0) v = Math.abs(d) / dt;
            }
            dernier = tient ? a : Double.NaN;
            vite += (v - vite) * Math.min(1, dt * 5);
            if (vite > LIMITE) {
                vite = 0;
                dernier = Double.NaN;
                tours = 0;
                f.rate("La corde a lâché");
            }
            // tours de corde déjà faits, puis celui en cours
            double complet = Math.min(1, Math.abs(tours) / PAR_COUP);
            for (int i = 0; i <= f.coups(); i++) {
                double p = i < f.coups() ? 1 : complet;
                if (p <= 0) continue;
                double fin = Math.PI * 2 * p * (tours < 0 && i == f.coups() ? -1 : 1);
                float ray = 25 + i * 4.6F;
                Dessin.arc(g, cx, cy, ray, 5.2F, -Math.PI / 2, -Math.PI / 2 + fin, OMBRE);
                Dessin.arc(g, cx, cy, ray, 3.4F, -Math.PI / 2, -Math.PI / 2 + fin, 0xFFC8A468);
            }
            Dessin.anneau(g, cx, cy, 52, 1.6F, tient ? VERT : CRAIE, 20);
            if (tient) {
                Dessin.ligne(g, cx + 25 * (float) Math.cos(a), cy + 25 * (float) Math.sin(a), mx, my, 4, OMBRE);
                Dessin.ligne(g, cx + 25 * (float) Math.cos(a), cy + 25 * (float) Math.sin(a), mx, my, 2.4F, 0xFFC8A468);
            }
            // tension de la corde
            float t = (float) Math.min(1, vite / LIMITE), x = cx + 66, y = cy + 38;
            Dessin.ligne(g, x, y + 1.5F, x, y - 77.5F, 7.5F, OMBRE);
            if (t > 0.01F) Dessin.ligne(g, x, y, x, y - 76 * t, 4.6F, t > 0.75F ? 0xFFFF5A40 : t > 0.55F ? 0xFFFFB040 : VERT);
            if (Math.abs(tours) >= PAR_COUP) {
                tours = 0;
                f.reussi();
            }
        }
    }
}
