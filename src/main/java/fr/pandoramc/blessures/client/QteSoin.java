package fr.pandoramc.blessures.client;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.Random;

import fr.pandoramc.blessures.Actes;
import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Soins;
import fr.pandoramc.defibrillateur.Defibrillateur.Appareil;

/**
 * Mini-jeux du soignant, un par geste, joués à la souris directement sur la blessure. Rien de Minecraft ici : des
 * positions autour de la blessure (1 = rayon du jeu, y vers le bas), une main guidée par la souris et le clic gauche.
 */
public abstract class QteSoin {
    /** De quoi dessiner, par-dessus la blessure. */
    public interface Toile {
        void disque(float x, float y, float r, int argb);

        /** Arc de cercle, de {@code debut} à {@code fin} (en tours, depuis le haut, sens des aiguilles). */
        void anneau(float x, float y, float r, float epais, float debut, float fin, int argb);

        void ligne(float x1, float y1, float x2, float y2, float epais, int argb);

        /** L'objet de soin tenu, son coin utile posé en (x, y). */
        void outil(float x, float y, float angle);
    }

    /** Difficulté : zones plus larges au-dessus de 1, mouvements plus rapides au-dessus de 1. */
    public record Reglage(float zone, float vitesse) {}

    protected static final int VERT = 0xFF3DBA6F, VERT_CLAIR = 0x5530A55E, ROUGE = 0xFFE0484E, BLANC = 0xFFF4F5F7, OMBRE = 0x70101216,
            GRIS = 0x60FFFFFF, FIL = 0xFF20222C;

    protected final Random hasard;
    protected final float zone, vitesse;
    /** La main, sa vitesse (rayons par seconde), le clic. */
    protected float x, y = 0.6F, allure, temps;
    protected boolean tenu, clic, lache;
    /** Avancée de 0 à 1. */
    protected float avance;
    private int erreurs, etapes;
    private float calme;
    /** Pourquoi la dernière erreur, à montrer au joueur. */
    protected String raison = "";

    protected QteSoin(long graine, Reglage r) {
        hasard = new Random(graine);
        zone = r.zone;
        vitesse = r.vitesse;
    }

    /** Le mini-jeu d'un geste ({@link Soins#DESINFECTER}…) ; {@code taille} = gravité, {@code aspect} = pansement posé. */
    public static QteSoin creer(int acte, int taille, int aspect, long graine, Reglage r) {
        return switch (acte) {
            case Soins.DESINFECTER -> new Tamponner(graine, r, 4 + taille);
            case Soins.EXTRAIRE -> aspect == Actes.ECLATS
                    ? new Suite(graine, r, IntStream.range(0, Math.max(2, taille - 1)).<QteSoin>mapToObj(i -> new Extraire(graine + i, r, 2, true)).toList())
                    : new Extraire(graine, r, taille, false);
            case Soins.RECOUDRE -> new Recoudre(graine, r, 1 + Math.max(2, taille));
            case Soins.PANSER -> aspect == Blessure.PANSEMENT || aspect == Blessure.COMPRESSE || aspect == 0
                    ? new Coller(graine, r, aspect == Blessure.COMPRESSE ? 4 : 2) : new Enrouler(graine, r, 3 + taille / 2F);
            case Soins.IMMOBILISER -> new Enrouler(graine, r, 4);
            case Soins.APAISER -> aspect == Blessure.ATTELLE ? new Enrouler(graine, r, 4) : new Masser(graine, r);
            case Soins.GARROT -> new Serrer(graine, r);
            case Soins.INJECTER, Soins.SERUM -> new Piquer(graine, r, true);
            case Soins.AVALER, Soins.ANTIBIOTIQUE -> new Piquer(graine, r, false);
            case Soins.RETIRER -> new Couper(graine, r, 2 + taille);
            case Soins.DEFIBRILLER -> new Defibriller(graine, new Reglage(r.zone * Appareil.de(aspect).zone, r.vitesse), taille);
            default -> new Suite(graine, r, List.of(new Tamponner(graine, r, 5), new Recoudre(graine + 1, r, 2), new Enrouler(graine + 2, r, 3)));
        };
    }

    /**
     * Fait avancer le jeu.
     *
     * @param mx mouvement de la souris depuis la dernière image, en rayons
     */
    public void pas(float dt, float mx, float my, boolean tenu) {
        dt = Math.min(dt, 0.1F);
        if (dt <= 0) return;
        clic = tenu && !this.tenu;
        lache = !tenu && this.tenu;
        this.tenu = tenu;
        temps += dt;
        calme = Math.max(0, calme - dt);
        float limite = porte(), ax = x, ay = y;
        x += mx;
        y += my;
        float d = dist(x, y);
        if (d > limite) {
            x *= limite / d;
            y *= limite / d;
        }
        allure += (dist(x - ax, y - ay) / dt - allure) * Math.min(1, dt * 9);
        jouer(dt);
    }

    protected float porte() {
        return 1.25F;
    }

    protected abstract void jouer(float dt);

    public abstract void dessiner(Toile t);

    /** Ce qu'il faut faire maintenant, en quelques mots. */
    public abstract String consigne();

    /** Une faute : comptée au plus une fois toutes les 0,7 seconde. */
    protected void faute(String raison) {
        if (calme > 0) return;
        calme = 0.7F;
        erreurs++;
        this.raison = raison;
    }

    protected void etape() {
        etapes++;
    }

    public boolean fini() {
        return avance >= 0.999F;
    }

    public float avance() {
        return Math.max(0, Math.min(1, avance));
    }

    public int erreurs() {
        return erreurs;
    }

    /** Nombre de petites réussites depuis le début (un point cousu, une tache nettoyée…). */
    public int etapes() {
        return etapes;
    }

    public String raison() {
        return raison;
    }

    /** Deux endroits du corps à l'écran, autour du centre du jeu (seule la défibrillation s'en sert). */
    public void placer(float ax, float ay, float bx, float by) {}

    /** Hauteur d'un bip à jouer maintenant, ou 0. */
    public float ton() {
        return 0;
    }

    public float mainX() {
        return x;
    }

    public float mainY() {
        return y;
    }

    public boolean appuie() {
        return tenu;
    }

    // --- Désinfecter : frotter chaque tache, clic maintenu, sans brusquer -------------------------

    private static final class Tamponner extends QteSoin {
        private final float[][] taches;

        Tamponner(long graine, Reglage r, int n) {
            super(graine, r);
            taches = new float[n][];
            for (int i = 0; i < n; i++) {
                double a = Math.PI * 2 * (i + 0.6 * hasard.nextFloat()) / n;
                float d = 0.3F + 0.45F * hasard.nextFloat();
                taches[i] = new float[] {(float) Math.cos(a) * d, (float) Math.sin(a) * d, 1, 0.13F + 0.05F * hasard.nextFloat()};
            }
        }

        @Override
        protected void jouer(float dt) {
            if (tenu && allure > 7.5F * zone / vitesse) faute("Trop brusque");
            float reste = 0;
            for (float[] t : taches) {
                if (tenu && t[2] > 0 && dist(x - t[0], y - t[1]) < 0.17F + 0.1F * zone) {
                    t[2] = Math.max(0, t[2] - dt * (allure > 0.25F ? 2.1F : 0.5F));
                    if (t[2] == 0) etape();
                }
                reste += t[2];
            }
            avance = 1 - reste / taches.length;
        }

        @Override
        public void dessiner(Toile t) {
            for (float[] s : taches) {
                if (s[2] > 0) {
                    t.disque(s[0], s[1], s[3] * 1.35F, alpha(0xFF5A1512, 0.35F * s[2]));
                    t.disque(s[0], s[1], s[3], alpha(0xFF7E2018, 0.35F + 0.55F * s[2]));
                    t.anneau(s[0], s[1], s[3] * 1.75F, 0.03F, 0, 1 - s[2], VERT);
                } else {
                    t.disque(s[0], s[1], s[3], 0x50E0A050);
                }
            }
            // Tampon de coton.
            t.disque(x + 0.02F, y + 0.03F, 0.2F, OMBRE);
            t.disque(x, y, 0.18F, tenu ? 0xFFF1E3C8 : 0xD0F4F5F7);
            t.disque(x, y, 0.1F, 0x60C98A3A);
            t.outil(x + 0.16F, y - 0.16F, 0);
        }

        @Override
        public String consigne() {
            return "Maintiens le clic et frotte doucement chaque tache";
        }
    }

    // --- Extraire : pincer la balle et la remonter dans le conduit, sans toucher les bords --------

    private static final class Extraire extends QteSoin {
        private static final float FOND = 0.72F, SORTIE = -0.92F;
        private final float amplitude, phase, large;
        private float bx, by = FOND;
        /** Un éclat d'os au lieu d'une balle. */
        private final boolean os;
        private boolean prise;

        Extraire(long graine, Reglage r, int taille, boolean os) {
            super(graine, r);
            this.os = os;
            amplitude = 0.16F + 0.05F * taille;
            phase = hasard.nextFloat() * 6;
            large = 0.1F + 0.1F * zone;
            bx = axe(by);
            y = -0.9F;
        }

        private float axe(float py) {
            return amplitude * (float) (Math.sin(py * 4.2F + phase) + 0.35 * Math.sin(py * 8.5F + phase * 2));
        }

        @Override
        protected void jouer(float dt) {
            if (!prise) {
                if (clic) {
                    if (dist(x - bx, y - by) < 0.16F + 0.05F * zone) {
                        prise = true;
                        etape();
                    } else faute("Tu as pincé la chair");
                }
                // Lâchée, la balle redescend un peu.
                by = Math.min(FOND, by + dt * 0.12F * vitesse);
                bx = axe(by);
            } else if (!tenu) {
                prise = false;
            } else {
                // La balle suit la pince, lentement : elle est coincée.
                float dx = x - bx, dy = y - by, d = dist(dx, dy), pas = Math.min(d, dt * 1.15F);
                if (d > 0.001F) {
                    bx += dx / d * pas;
                    by += dy / d * pas;
                }
                bx += (float) Math.sin(temps * 13) * 0.05F * dt * vitesse;
                by = Math.min(FOND, by);
                if (by > SORTIE + 0.15F && Math.abs(bx - axe(by)) > large - 0.05F) {
                    faute(os ? "L'éclat a touché le bord" : "La balle a touché le bord");
                    prise = false;
                    by = Math.min(FOND, by + 0.3F);
                    bx = axe(by);
                }
            }
            avance = Math.max(0, (FOND - by) / (FOND - SORTIE));
        }

        @Override
        public void dessiner(Toile t) {
            int n = 22;
            for (int c = 0; c < 3; c++) {
                float e = c == 0 ? large * 2 + 0.1F : c == 1 ? large * 2 : large * 2 - 0.12F;
                int couleur = c == 0 ? 0xFF4A0E12 : c == 1 ? 0xFFA0302C : 0xFF3A0A0C;
                for (int i = 0; i < n; i++) {
                    float a = FOND + 0.08F + (SORTIE + 0.1F - FOND) * i / n, b = FOND + 0.08F + (SORTIE + 0.1F - FOND) * (i + 1) / n;
                    t.ligne(axe(a), a, axe(b), b, e, couleur);
                    t.disque(axe(a), a, e / 2, couleur);
                }
            }
            t.anneau(axe(SORTIE + 0.1F), SORTIE + 0.02F, large + 0.05F, 0.035F, 0, 1, VERT);
            if (os) {
                t.ligne(bx - 0.06F, by + 0.1F, bx + 0.05F, by - 0.1F, 0.1F, 0xFF5A4A34);
                t.ligne(bx - 0.055F, by + 0.09F, bx + 0.045F, by - 0.09F, 0.065F, 0xFFE4D8BA);
                t.ligne(bx - 0.03F, by + 0.05F, bx + 0.03F, by - 0.08F, 0.025F, 0xFFFFFBEE);
            } else {
                t.disque(bx, by, 0.1F, 0xFF7A5A24);
                t.disque(bx, by, 0.08F, 0xFFD0A050);
                t.disque(bx - 0.025F, by - 0.03F, 0.03F, 0xFFFFE6A8);
            }
            if (!prise) t.anneau(bx, by, 0.17F + 0.02F * (float) Math.sin(temps * 6), 0.025F, 0, 1, BLANC);
            // La pince : deux branches qui se referment.
            float px = prise ? bx : x, py = prise ? by : y, e = prise ? 0.09F : 0.15F;
            for (int s = -1; s <= 1; s += 2) {
                t.ligne(px + s * e, py, px + 0.3F + s * 0.09F, py - 0.62F, 0.05F, 0xFF6F7682);
                t.ligne(px + s * e, py, px + 0.3F + s * 0.09F, py - 0.62F, 0.025F, 0xFFD5DAE2);
            }
        }

        @Override
        public String consigne() {
            if (os) return prise ? "Garde le clic et remonte l'éclat sans toucher les bords" : "Pince l'éclat d'os : clic dessus, puis maintiens";
            return prise ? "Garde le clic et remonte la balle sans toucher les bords" : "Pince la balle : clic dessus, puis maintiens";
        }
    }

    // --- Recoudre : piquer d'un côté, puis de l'autre, et tirer le fil ----------------------------

    private static final class Recoudre extends QteSoin {
        private final int n;
        private int point, temps3;
        private float tire;

        Recoudre(long graine, Reglage r, int n) {
            super(graine, r);
            this.n = n;
        }

        private float px(int i) {
            return n == 1 ? 0 : -0.62F + 1.24F * i / (n - 1);
        }

        /** La peau bouge avec la respiration du blessé. */
        private float souffle() {
            return 0.055F * vitesse * (float) Math.sin(temps * 2.1F * vitesse);
        }

        @Override
        protected void jouer(float dt) {
            if (point >= n) return;
            float s = souffle();
            if (temps3 < 2) {
                float cy = (temps3 == 0 ? 0.24F : -0.24F) + s;
                if (clic) {
                    if (dist(x - px(point), y - cy) < 0.1F * zone + 0.03F) {
                        temps3++;
                        etape();
                    } else faute("Piqué à côté");
                }
            } else {
                // Tirer le fil vers le haut, sans l'arracher.
                if (allure > 11 * zone / vitesse && y < -0.4F) faute("Fil tiré trop fort");
                tire = Math.max(tire, Math.min(1, (-0.24F + s - y) / 0.62F));
                if (tire >= 1) {
                    point++;
                    temps3 = 0;
                    tire = 0;
                    etape();
                }
            }
            avance = (point + (temps3 + tire) / 3F) / n;
        }

        @Override
        public void dessiner(Toile t) {
            float s = souffle();
            t.ligne(-0.8F, s, 0.8F, s, 0.09F, 0x906A1412);
            for (int i = 0; i < n; i++) {
                float cx = px(i);
                if (i < point) {
                    t.ligne(cx, 0.24F + s, cx, -0.24F + s, 0.06F, FIL);
                    t.disque(cx, -0.24F + s, 0.05F, FIL);
                    t.disque(cx, 0.24F + s, 0.035F, FIL);
                } else {
                    boolean ici = i == point;
                    for (int c = 0; c < 2; c++) {
                        float cy = (c == 0 ? 0.24F : -0.24F) + s;
                        boolean fait = ici && temps3 > c, suivant = ici && temps3 == c;
                        t.disque(cx, cy, suivant ? 0.045F : 0.03F, fait ? FIL : suivant ? VERT : GRIS);
                        if (suivant) t.anneau(cx, cy, 0.1F * zone + 0.02F * (float) Math.sin(temps * 6), 0.025F, 0, 1, VERT);
                    }
                    if (ici && temps3 > 0) t.ligne(cx, 0.24F + s, cx, temps3 == 2 ? -0.24F + s : s, 0.045F, FIL);
                }
            }
            if (point < n && temps3 > 0) {
                float oy = temps3 == 1 ? 0.24F : -0.24F;
                t.ligne(px(point), oy + s, x, y, 0.03F, FIL);
            }
            if (point < n && temps3 == 2) {
                float cx = px(point);
                t.ligne(cx, -0.4F, cx, -0.86F, 0.035F, 0x803DBA6F);
                t.ligne(cx, -0.9F, cx - 0.09F, -0.78F, 0.035F, VERT);
                t.ligne(cx, -0.9F, cx + 0.09F, -0.78F, 0.035F, VERT);
            }
            // Aiguille courbe : la pointe est la main.
            for (int i = 0; i < 6; i++) {
                double a = Math.PI * (0.98 - 0.13 * i), b = Math.PI * (0.98 - 0.13 * (i + 1));
                t.ligne(x + 0.17F + 0.17F * (float) Math.cos(a), y - 0.17F * (float) Math.sin(a), x + 0.17F + 0.17F * (float) Math.cos(b),
                        y - 0.17F * (float) Math.sin(b), 0.045F - 0.003F * i, 0xFFDCE1E8);
            }
        }

        @Override
        public String consigne() {
            return temps3 == 2 ? "Tire le fil vers le haut" : "Pique sur le point vert";
        }
    }

    // --- Panser avec une bande : tourner autour du membre à la bonne vitesse ----------------------

    private static final class Enrouler extends QteSoin {
        private final float tours;
        private float fait, elan, tour, trop;
        private double angle = Double.NaN;
        private int sens = 1;

        Enrouler(long graine, Reglage r, float tours) {
            super(graine, r);
            this.tours = tours;
        }

        private float bas() {
            return 3.4F - 1.2F * (zone - 1);
        }

        private float haut() {
            return (9.5F + 4 * (zone - 1)) / (0.6F + 0.4F * vitesse);
        }

        @Override
        protected void jouer(float dt) {
            float w = 0;
            if (dist(x, y) > 0.3F) {
                double a = Math.atan2(y, x);
                if (!Double.isNaN(angle)) {
                    double d = a - angle;
                    d -= Math.PI * 2 * Math.round(d / (Math.PI * 2));
                    w = (float) d / dt;
                }
                angle = a;
            } else {
                angle = Double.NaN;
            }
            // Un sens ou l'autre : seul compte de tourner régulièrement.
            elan += (w - elan) * Math.min(1, dt * 5);
            tour = Math.abs(elan);
            sens = elan < 0 ? -1 : 1;
            if (tour > haut()) {
                trop += dt;
                if (trop > 0.35F) {
                    faute("Bande trop serrée");
                    trop = 0;
                }
            } else {
                trop = 0;
                if (tour > bas()) {
                    int avant = (int) (fait / (Math.PI * 2));
                    fait += tour * dt;
                    if ((int) (fait / (Math.PI * 2)) > avant) etape();
                }
            }
            avance = fait / (tours * (float) Math.PI * 2);
        }

        @Override
        public void dessiner(Toile t) {
            // Chemin de la main, et la bande déjà posée.
            t.anneau(0, 0, 0.78F, 0.3F, 0, 1, 0x40FFFFFF);
            float plein = avance() * tours, reste = plein - (int) plein;
            int couches = (int) plein;
            if (couches > 0) t.anneau(0, 0, 0.78F, 0.26F, 0, 1, 0xC0D8CCB0);
            float depart = (float) (Math.atan2(y, x) / (Math.PI * 2) + 0.25);
            t.anneau(0, 0, 0.78F, 0.3F, sens > 0 ? depart - reste : depart, sens > 0 ? depart : depart + reste, 0xF0EFE6D2);
            // Le rouleau.
            t.disque(x + 0.03F, y + 0.04F, 0.2F, OMBRE);
            t.disque(x, y, 0.19F, 0xFFEFE6D2);
            t.anneau(x, y, 0.12F, 0.025F, 0, 1, 0xFFB9AC90);
            t.disque(x, y, 0.05F, 0xFF8E8468);
            // Vitesse : le vert est la bonne.
            float max = haut() * 1.35F;
            t.ligne(1.42F, 0.7F, 1.42F, -0.7F, 0.12F, 0xA0141619);
            t.ligne(1.42F, 0.7F - 1.4F * bas() / max, 1.42F, 0.7F - 1.4F * haut() / max, 0.1F, VERT);
            float vy = 0.7F - 1.4F * Math.max(0, Math.min(1, tour / max));
            t.ligne(1.32F, vy, 1.52F, vy, 0.05F, tour > haut() ? ROUGE : BLANC);
        }

        @Override
        public String consigne() {
            return tour < bas() ? "Tourne la souris en rond autour de la blessure" : tour > haut() ? "Moins vite !" : "Continue, c'est bien serré";
        }
    }

    // --- Coller un pansement : appuyer sur chaque bord assez longtemps ----------------------------

    private static final class Coller extends QteSoin {
        private final float[][] bords;
        private float appui;
        private int n, sur = -1;

        Coller(long graine, Reglage r, int nombre) {
            super(graine, r);
            bords = nombre == 2 ? new float[][] {{-0.62F, 0, 0}, {0.62F, 0, 0}} : new float[][] {{-0.55F, -0.5F, 0}, {0.55F, -0.5F, 0}, {0.55F, 0.5F, 0}, {-0.55F, 0.5F, 0}};
        }

        private float glisse(int i) {
            return 0.05F * vitesse * (float) Math.sin(temps * 2.3F * vitesse + i * 1.7F);
        }

        @Override
        protected void jouer(float dt) {
            if (clic) {
                sur = -1;
                for (int i = 0; i < bords.length; i++) {
                    if (bords[i][2] == 0 && dist(x - bords[i][0], y - bords[i][1] - glisse(i)) < 0.12F + 0.1F * zone) sur = i;
                }
                if (sur < 0) faute("Appuie sur un bord");
                appui = 0;
            }
            if (sur >= 0) {
                boolean dessus = dist(x - bords[sur][0], y - bords[sur][1] - glisse(sur)) < 0.17F + 0.1F * zone;
                if (!tenu || !dessus) {
                    faute(dessus ? "Relâché trop tôt" : "Le pansement a glissé");
                    sur = -1;
                    appui = 0;
                } else {
                    appui += dt / 0.85F;
                    if (appui >= 1) {
                        bords[sur][2] = 1;
                        n++;
                        etape();
                        sur = -1;
                        appui = 0;
                    }
                }
            }
            avance = (n + (sur >= 0 ? appui : 0)) / bords.length;
        }

        @Override
        public void dessiner(Toile t) {
            if (bords.length == 2) {
                t.ligne(-0.66F, 0, 0.66F, 0, 0.42F, 0xB0DDB083);
                t.disque(-0.66F, 0, 0.21F, 0xB0DDB083);
                t.disque(0.66F, 0, 0.21F, 0xB0DDB083);
                t.ligne(-0.22F, 0, 0.22F, 0, 0.34F, 0xC0F0D2AE);
            } else {
                t.ligne(-0.55F, 0, 0.55F, 0, 1.0F, 0xB0F1EFE9);
                t.ligne(-0.75F, -0.5F, 0.75F, -0.5F, 0.16F, 0xC0E2D7B8);
                t.ligne(-0.75F, 0.5F, 0.75F, 0.5F, 0.16F, 0xC0E2D7B8);
            }
            for (int i = 0; i < bords.length; i++) {
                float by = bords[i][1] + (bords[i][2] == 0 ? glisse(i) : 0);
                if (bords[i][2] > 0) {
                    t.disque(bords[i][0], by, 0.1F, 0xC03DBA6F);
                } else {
                    t.anneau(bords[i][0], by, 0.16F, 0.03F, 0, 1, sur < 0 || sur == i ? BLANC : GRIS);
                    if (sur == i) t.anneau(bords[i][0], by, 0.16F, 0.06F, 0, appui, VERT);
                }
            }
            t.disque(x + 0.02F, y + 0.03F, 0.09F, OMBRE);
            t.disque(x, y, tenu ? 0.075F : 0.09F, 0xFFE8B48E);
            t.disque(x, y - 0.02F, 0.045F, 0xFFF6D3B6);
        }

        @Override
        public String consigne() {
            return sur >= 0 ? "Ne lâche pas…" : "Appuie sur chaque bord et maintiens le clic";
        }
    }

    // --- Apaiser un bleu : masser lentement en rond -----------------------------------------------

    private static final class Masser extends QteSoin {
        private float fait, trop;

        Masser(long graine, Reglage r) {
            super(graine, r);
            y = 0.3F;
        }

        private float haut() {
            return 3.4F * zone / vitesse;
        }

        @Override
        protected void jouer(float dt) {
            boolean dessus = dist(x, y) < 0.85F;
            if (tenu && dessus) {
                if (allure > haut()) {
                    trop += dt;
                    if (trop > 0.25F) {
                        faute("Trop fort, ça fait mal");
                        trop = 0;
                    }
                } else {
                    trop = 0;
                    if (allure > 0.55F) {
                        int avant = (int) (fait * 4);
                        fait += dt / 5F;
                        if ((int) (fait * 4) > avant) etape();
                    }
                }
            }
            avance = fait;
        }

        @Override
        public void dessiner(Toile t) {
            t.disque(0, 0, 0.8F, alpha(0xFF7FC6E8, 0.12F + 0.2F * avance()));
            t.anneau(0, 0, 0.82F, 0.035F, 0, 1, GRIS);
            t.anneau(0, 0, 0.82F, 0.07F, 0, avance(), VERT);
            float a = temps * 1.6F;
            for (int i = 0; i < 3; i++) t.disque(0.5F * (float) Math.cos(a - i * 0.3F), 0.5F * (float) Math.sin(a - i * 0.3F), 0.05F - 0.012F * i, alpha(BLANC, 0.5F - 0.14F * i));
            float max = haut() * 1.5F, vy = 0.7F - 1.4F * Math.min(1, tenu ? allure / max : 0);
            t.ligne(1.2F, 0.7F, 1.2F, -0.7F, 0.12F, 0xA0141619);
            t.ligne(1.2F, 0.7F - 1.4F * 0.55F / max, 1.2F, 0.7F - 1.4F * haut() / max, 0.1F, VERT);
            t.ligne(1.1F, vy, 1.3F, vy, 0.05F, tenu && allure > haut() ? ROUGE : BLANC);
            t.disque(x, y, 0.13F, tenu ? 0xD0F6D3B6 : 0x90F6D3B6);
            t.outil(x + 0.1F, y - 0.1F, 0);
        }

        @Override
        public String consigne() {
            return "Maintiens le clic et masse lentement en rond";
        }
    }

    // --- Garrot : serrer par petits coups, puis tenir dans le vert ---------------------------------

    private static final class Serrer extends QteSoin {
        private final float but;
        private float tension = 0.15F, tenue, barre;

        Serrer(long graine, Reglage r) {
            super(graine, r);
            but = 0.66F + 0.08F * hasard.nextFloat();
        }

        private float demi() {
            return 0.11F * zone;
        }

        @Override
        protected void jouer(float dt) {
            if (clic) {
                tension += 0.095F;
                barre += 0.12F;
            }
            tension = Math.max(0, tension - dt * 0.24F * vitesse);
            if (tension > but + demi() + 0.09F) {
                faute("Trop serré");
                tension = but - demi() - 0.15F;
            }
            if (Math.abs(tension - but) < demi()) {
                int avant = (int) (tenue * 3);
                tenue += dt / 2.6F;
                if ((int) (tenue * 3) > avant) etape();
            }
            avance = tenue;
        }

        @Override
        public void dessiner(Toile t) {
            t.anneau(0, 0, 0.85F, 0.16F, 0, 1, 0xB0141619);
            t.anneau(0, 0, 0.85F, 0.14F, but - demi(), Math.min(1, but + demi()), VERT);
            boolean bon = Math.abs(tension - but) < demi();
            t.anneau(0, 0, 0.85F, 0.06F, 0, Math.min(1, tension), bon ? BLANC : tension > but ? ROUGE : 0xFFE8C46A);
            t.anneau(0, 0, 0.62F, 0.05F, 0, avance(), VERT);
            // La barre qui tord la sangle.
            float a = barre * 6.283F, c = (float) Math.cos(a) * 0.5F, s = (float) Math.sin(a) * 0.5F;
            t.ligne(-0.62F, 0, 0.62F, 0, 0.24F - 0.08F * tension, 0xE017181B);
            t.ligne(-c, -s, c, s, 0.11F, 0xFF7A3A18);
            t.ligne(-c, -s, c, s, 0.07F, 0xFFD06A30);
            t.disque(0, 0, 0.08F, 0xFF2A2D33);
        }

        @Override
        public String consigne() {
            return tension < but - demi() ? "Clique vite pour serrer" : "Garde la tension dans le vert";
        }
    }

    // --- Injecter : trouver la veine, puis pousser la dose ; avaler : seulement la dose ------------

    private static final class Piquer extends QteSoin {
        private final boolean veine;
        private final float vx, dose;
        private boolean plante;
        private float niveau, pousse;

        Piquer(long graine, Reglage r, boolean veine) {
            super(graine, r);
            this.veine = veine;
            plante = !veine;
            vx = -0.35F + 0.7F * hasard.nextFloat();
            dose = 0.76F + 0.1F * hasard.nextFloat();
        }

        private float balance() {
            return 0.72F * (float) Math.sin(temps * 1.7F * vitesse);
        }

        private float demi() {
            return 0.075F * zone;
        }

        @Override
        protected void jouer(float dt) {
            if (!plante) {
                if (clic) {
                    if (Math.abs(balance() - vx) < 0.11F * zone) {
                        plante = true;
                        x = vx;
                        etape();
                    } else faute("Veine manquée");
                }
            } else {
                // Le clic qui a piqué peut rester enfoncé : la dose part après un court instant.
                pousse = clic ? 1 : tenu ? pousse + dt * 2.5F : 0;
                if (pousse >= 1 && tenu) niveau += dt * 0.42F * vitesse;
                if (niveau > dose + demi()) {
                    faute("Trop de produit");
                    niveau = 0.25F;
                    pousse = -0.5F;
                } else if (lache && Math.abs(niveau - dose) <= demi()) {
                    avance = 1;
                    etape();
                    return;
                }
            }
            avance = Math.min(0.95F, (veine ? plante ? 0.4F : 0 : 0) + (veine ? 0.55F : 0.95F) * niveau);
        }

        @Override
        public void dessiner(Toile t) {
            if (veine) {
                float px = vx;
                t.ligne(px - 0.1F, 0.95F, px, 0.2F, 0.2F * zone, 0x704A78B8);
                t.ligne(px, 0.2F, px + 0.08F, -0.35F, 0.2F * zone, 0x704A78B8);
                t.ligne(px - 0.1F, 0.95F, px, 0.2F, 0.07F, 0xA06FA0E0);
                t.ligne(px, 0.2F, px + 0.08F, -0.35F, 0.07F, 0xA06FA0E0);
                float ax = plante ? vx : balance(), ay = plante ? 0.2F : 0.05F;
                t.ligne(ax, ay, ax + 0.16F, ay - 0.42F, 0.03F, 0xFFE4E8EE);
                t.ligne(ax + 0.16F, ay - 0.42F, ax + 0.42F, ay - 1.05F, 0.19F, 0xD0E8F2F8);
                float k = 0.42F + 0.63F * (1 - Math.min(1, niveau));
                t.ligne(ax + 0.16F, ay - 0.42F, ax + 0.16F + 0.26F * (k - 0.42F) / 0.63F, ay - k, 0.13F, 0xFFC03A3E);
                if (!plante) t.disque(ax, ay, 0.035F, Math.abs(ax - vx) < 0.11F * zone ? VERT : BLANC);
            } else {
                t.outil(0, 0, -50 * Math.min(1, niveau));
            }
            if (plante) {
                t.ligne(1.0F, 0.75F, 1.0F, -0.75F, 0.2F, 0xB0141619);
                t.ligne(1.0F, 0.75F, 1.0F, 0.75F - 1.5F * Math.min(1, niveau), 0.12F, 0xFFC03A3E);
                t.ligne(1.0F, 0.75F - 1.5F * (dose - demi()), 1.0F, 0.75F - 1.5F * (dose + demi()), 0.2F, 0xA03DBA6F);
            }
        }

        @Override
        public String consigne() {
            return !plante ? "Clique quand l'aiguille passe sur la veine" : "Maintiens le clic, relâche dans le vert";
        }
    }

    // --- Retirer un pansement : couper chaque fil au bon moment -----------------------------------

    private static final class Couper extends QteSoin {
        private final int n;
        private int coupes;
        private float depart, ferme;

        Couper(long graine, Reglage r, int n) {
            super(graine, r);
            this.n = n;
            depart = hasard.nextFloat();
        }

        private float fx(int i) {
            return -0.68F + 1.36F * i / Math.max(1, n - 1);
        }

        private float lame() {
            float t = (temps + depart) * 0.42F * vitesse * (1 + 0.08F * coupes);
            t -= (float) Math.floor(t);
            return -0.95F + 1.9F * (1 - Math.abs(2 * t - 1));
        }

        @Override
        protected void jouer(float dt) {
            ferme = Math.max(0, ferme - dt * 5);
            if (clic && coupes < n) {
                ferme = 1;
                if (Math.abs(lame() - fx(coupes)) < 0.14F * zone) {
                    coupes++;
                    etape();
                } else faute("Coup de ciseaux à côté");
            }
            avance = coupes / (float) n;
        }

        @Override
        public void dessiner(Toile t) {
            t.ligne(-0.95F, 0, 0.95F, 0, 0.05F, 0x907A3A34);
            for (int i = 0; i < n; i++) {
                float px = fx(i);
                if (i < coupes) {
                    t.ligne(px - 0.05F, -0.3F, px - 0.09F, -0.14F, 0.05F, 0x9020222C);
                    t.ligne(px + 0.05F, 0.3F, px + 0.09F, 0.14F, 0.05F, 0x9020222C);
                } else {
                    if (i == coupes) t.ligne(px, -0.34F, px, 0.34F, 0.28F * zone, VERT_CLAIR);
                    t.ligne(px, -0.27F, px, 0.27F, 0.06F, i == coupes ? 0xFF14161C : 0xB020222C);
                }
            }
            float lx = lame(), e = 0.14F * (1 - ferme);
            for (int s = -1; s <= 1; s += 2) {
                t.ligne(lx + s * e, 0, lx - s * 0.1F, 0.6F, 0.07F, 0xFF6F7682);
                t.ligne(lx + s * e, 0, lx - s * 0.1F, 0.6F, 0.04F, 0xFFDCE1E8);
                t.anneau(lx - s * 0.17F, 0.72F, 0.1F, 0.045F, 0, 1, 0xFF3A3F48);
            }
        }

        @Override
        public String consigne() {
            return "Clique quand les ciseaux passent sur le fil";
        }
    }

    // --- Trousse de soins : les gestes à la suite -------------------------------------------------

    private static final class Suite extends QteSoin {
        private final List<QteSoin> jeux;
        private int i;

        Suite(long graine, Reglage r, List<QteSoin> jeux) {
            super(graine, r);
            this.jeux = new ArrayList<>(jeux);
        }

        @Override
        public void pas(float dt, float mx, float my, boolean tenu) {
            QteSoin j = jeux.get(i);
            j.pas(dt, mx, my, tenu);
            if (j.fini() && i < jeux.size() - 1) {
                QteSoin suivant = jeux.get(++i);
                suivant.x = j.x;
                suivant.y = j.y;
                suivant.tenu = tenu;   // le clic en cours ne compte pas pour le geste suivant
            }
        }

        @Override
        protected void jouer(float dt) {}

        @Override
        public void dessiner(Toile t) {
            jeux.get(i).dessiner(t);
        }

        @Override
        public String consigne() {
            return jeux.get(i).consigne();
        }

        @Override
        public boolean fini() {
            return i == jeux.size() - 1 && jeux.get(i).fini();
        }

        @Override
        public float avance() {
            return (i + jeux.get(i).avance()) / jeux.size();
        }

        @Override
        public int erreurs() {
            return jeux.stream().mapToInt(QteSoin::erreurs).sum();
        }

        @Override
        public int etapes() {
            return jeux.stream().mapToInt(QteSoin::etapes).sum();
        }

        @Override
        public String raison() {
            return jeux.get(i).raison();
        }

        @Override
        public float mainX() {
            return jeux.get(i).mainX();
        }

        @Override
        public float mainY() {
            return jeux.get(i).mainY();
        }

        @Override
        public boolean appuie() {
            return jeux.get(i).appuie();
        }
    }

    // --- Défibriller : coller les deux électrodes, puis charger et choquer au bon moment ----------

    private static final class Defibriller extends QteSoin {
        private static final int JAUNE = 0xFFF2C230, PLAQUE = 0xFFE9ECEF, GEL = 0xFF5E93C4;
        /** Le tracé du cœur, à l'écran. */
        private static final float BAS = 0.62F, LARGE = 1.05F;
        private final int chocs;
        /** Où se collent les électrodes sur la poitrine, et où elles l'ont été. */
        private final float[][] places = {{-0.45F, -0.35F}, {0.45F, 0.35F}};
        private int collees, faits;
        private boolean charge;
        private float niveau, vert, eclair, ton, prochainBip;
        /** Battements qui traversent l'écran, de gauche (-1) à droite (1). */
        private final List<Float> battements = new ArrayList<>();
        private float attente = 0.3F;

        Defibriller(long graine, Reglage r, int chocs) {
            super(graine, r);
            this.chocs = chocs;
            choisir();
        }

        private void choisir() {
            vert = 0.58F + 0.22F * hasard.nextFloat();
        }

        private float largeurVert() {
            return 0.15F * zone;
        }

        private float milieu() {
            return 0.13F * zone;
        }

        @Override
        public void placer(float ax, float ay, float bx, float by) {
            places[0][0] = ax;
            places[0][1] = ay;
            places[1][0] = bx;
            places[1][1] = by;
        }

        @Override
        protected void jouer(float dt) {
            eclair = Math.max(0, eclair - dt * 2.2F);
            if (collees < 2) {
                if (clic) {
                    float[] p = places[collees];
                    if (dist(x - p[0], y - p[1]) < 0.14F + 0.1F * zone) {
                        collees++;
                        etape();
                    } else faute("Pas au bon endroit");
                }
            } else if (faits < chocs && !charge) charger(dt);
            else if (faits < chocs) choquer(dt);
            avance = (collees + 2 * faits + (charge ? 1 : 0) + (charge ? 0 : 0.8F * niveau)) / (2 + 2 * chocs);
        }

        private void charger(float dt) {
            if (tenu && eclair == 0) {
                niveau += dt * (0.3F + 0.45F * niveau) * vitesse;
                prochainBip -= dt;
                if (prochainBip <= 0) {
                    ton = 0.7F + 1.2F * niveau;
                    prochainBip = 0.09F;
                }
                if (niveau > 1) {
                    faute("Trop chargé");
                    niveau = 0;
                    choisir();
                    tenu = false;
                }
            } else if (niveau > 0) {
                if (lache && niveau >= vert && niveau <= vert + largeurVert()) {
                    charge = true;
                    niveau = 0;
                    battements.clear();
                    attente = 0.5F;
                    etape();
                } else {
                    // Un simple clic ne compte pas comme une erreur.
                    if (lache && niveau > 0.12F) faute(niveau < vert ? "Pas assez chargé" : "Trop chargé");
                    niveau = 0;
                }
            }
        }

        private void choquer(float dt) {
            attente -= dt;
            if (attente <= 0) {
                battements.add(-1F);
                // Un cœur qui s'arrête bat sans régularité.
                attente = (0.75F + 0.7F * hasard.nextFloat()) / vitesse;
            }
            float pas = dt * 0.95F * vitesse, proche = 9;
            for (int i = 0; i < battements.size(); i++) {
                float avant = battements.get(i), b = avant + pas;
                battements.set(i, b);
                if (avant < 0 && b >= 0) ton = 1.5F;
                if (Math.abs(b) < Math.abs(proche)) proche = b;
            }
            battements.removeIf(b -> b > 1.1F);
            if (!clic) return;
            if (Math.abs(proche) <= milieu()) {
                faits++;
                charge = false;
                eclair = 1;
                choisir();
                etape();
            } else faute(proche < 0 ? "Trop tôt" : "Trop tard");
        }

        @Override
        public void dessiner(Toile t) {
            for (int i = 0; i < 2; i++) {
                float[] p = places[i];
                if (i < collees) continue;   // collée : elle est dessinée sur le corps
                boolean ici = i == collees;
                float r = 0.24F + (ici ? 0.025F * (float) Math.sin(temps * 6) : 0);
                t.disque(p[0], p[1], r, ici ? VERT_CLAIR : 0x20FFFFFF);
                for (int k = 0; k < 8; k++) t.anneau(p[0], p[1], r, 0.03F, k / 8F, k / 8F + 0.075F, ici ? VERT : GRIS);
            }
            if (collees < 2) {
                // L'électrode au bout de la main.
                t.ligne(x + 0.05F, y - 0.1F, x + 0.07F, y + 0.16F, 0.33F, OMBRE);
                t.ligne(x - 0.02F, y - 0.13F, x + 0.02F, y + 0.13F, 0.3F, PLAQUE);
                t.ligne(x - 0.02F, y - 0.11F, x + 0.02F, y + 0.11F, 0.2F, alpha(GEL, 0.55F));
                t.disque(x, y, 0.06F, 0xFF3A3D44);
                return;
            }
            if (!charge) {
                // Jauge : le vert est la bonne charge.
                float v = Math.min(1, vert + largeurVert());
                t.anneau(0, 0, 1.12F, 0.17F, 0, 1, 0xB0141619);
                t.anneau(0, 0, 1.12F, 0.13F, 0.75F * vert - 0.375F, 0.75F * v - 0.375F, VERT);
                boolean bon = niveau >= vert && niveau <= v;
                t.anneau(0, 0, 1.12F, 0.06F, -0.375F, 0.75F * niveau - 0.375F, bon ? BLANC : niveau > v ? ROUGE : JAUNE);
                eclairs(t, 0.9F + 0.35F * niveau, bon ? VERT : JAUNE);
            } else {
                t.ligne(-LARGE, BAS - 0.12F, LARGE, BAS - 0.12F, 0.62F, 0xC0141619);
                t.ligne(0, BAS - 0.4F, 0, BAS + 0.16F, milieu() * 2, alpha(VERT, 0.38F));
                t.ligne(-LARGE, BAS, LARGE, BAS, 0.025F, 0x7080E8A8);
                for (float b : battements) {
                    float c = b * LARGE;
                    int couleur = Math.abs(b) <= milieu() ? BLANC : 0xFF80E8A8;
                    float[][] trait = {{-0.12F, 0}, {-0.05F, -0.05F}, {-0.02F, 0.08F}, {0.03F, -0.34F}, {0.07F, 0.13F}, {0.11F, 0}};
                    for (int i = 1; i < trait.length; i++) {
                        float x1 = c + trait[i - 1][0], x2 = c + trait[i][0];
                        if (x1 > -LARGE && x2 < LARGE) t.ligne(x1, BAS + trait[i - 1][1], x2, BAS + trait[i][1], 0.045F, couleur);
                    }
                }
                eclairs(t, 1.05F + 0.08F * (float) Math.sin(temps * 14), JAUNE);
            }
            if (eclair > 0) {
                t.disque(0, 0, 1.2F, alpha(0xFFFFFFFF, 0.7F * eclair * eclair));
                t.anneau(0, 0, 1.6F - 0.5F * eclair, 0.1F * eclair + 0.01F, 0, 1, alpha(JAUNE, eclair));
            }
        }

        /** Un petit éclair au-dessus de la poitrine, et les chocs restants. */
        private void eclairs(Toile t, float taille, int couleur) {
            for (int i = 0; i < chocs; i++) {
                float c = (i - (chocs - 1) / 2F) * 0.42F, h = -0.62F, s = i == faits ? taille : 0.8F;
                int k = i < faits ? VERT : i == faits ? couleur : 0x70FFFFFF;
                t.ligne(c + 0.07F * s, h - 0.17F * s, c - 0.06F * s, h + 0.02F * s, 0.07F * s, k);
                t.ligne(c - 0.06F * s, h + 0.02F * s, c + 0.06F * s, h - 0.01F * s, 0.07F * s, k);
                t.ligne(c + 0.06F * s, h - 0.01F * s, c - 0.07F * s, h + 0.19F * s, 0.06F * s, k);
            }
        }

        @Override
        public String consigne() {
            if (collees < 2) return collees == 0 ? "Colle une électrode : clic dans le rond vert" : "Colle la deuxième électrode";
            if (!charge) return "Maintiens le clic pour charger, lâche dans le vert";
            return "Clique quand le battement passe dans le vert";
        }

        @Override
        public float ton() {
            float s = ton;
            ton = 0;
            return s;
        }
    }

    // --- Outils -----------------------------------------------------------------------------------

    protected static float dist(float x, float y) {
        return (float) Math.sqrt(x * x + y * y);
    }

    protected static int alpha(int argb, float a) {
        return Math.round((argb >>> 24) * Math.max(0, Math.min(1, a))) << 24 | argb & 0xFFFFFF;
    }
}
