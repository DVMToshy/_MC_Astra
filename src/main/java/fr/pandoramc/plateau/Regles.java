package fr.pandoramc.plateau;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Règles des échecs et des dames internationales (10×10, prise maximale obligatoire, dames volantes). Aucune dépendance à Minecraft :
 * le serveur s'en sert pour accepter un coup, le client pour montrer les cases possibles.
 * Une case = {@code rang * taille + colonne}, vue du joueur blanc : rang 0 devant lui, colonne 0 à sa gauche.
 */
public final class Regles {
    public static final int VIDE = 0, NOIR = 8;
    /** Échecs. */
    public static final int PION = 1, CAVALIER = 2, FOU = 3, TOUR = 4, DAME = 5, ROI = 6;
    /** Dames. */
    public static final int JETON = 1, REINE = 2;

    private static final int[][] DROITES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}, DIAGONALES = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] PARTOUT = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] SAUTS = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
    private static final int[] PROMOTIONS = {DAME, TOUR, FOU, CAVALIER};

    private Regles() {}

    public enum Jeu {
        ECHECS("echecs", 8), DAMES("dames", 10);

        public final String id;
        public final int taille;

        Jeu(String id, int taille) {
            this.id = id;
            this.taille = taille;
        }

        public static Jeu de(String id) {
            return DAMES.id.equals(id) ? DAMES : ECHECS;
        }
    }

    public enum Etat {
        EN_COURS, MAT, PAT, BLOQUE, REPETITION, SANS_PROGRES, MATERIEL;

        public boolean fini() {
            return this != EN_COURS;
        }

        /** Celui dont c'est le tour a perdu ; sinon, une partie finie est nulle. */
        public boolean perdu() {
            return this == MAT || this == BLOQUE;
        }
    }

    /**
     * @param droits  roques encore permis : 1 et 2 = petit et grand des blancs, 4 et 8 = ceux des noirs
     * @param passant case où un pion peut prendre en passant, -1 sinon
     * @param calme   coups joués depuis la dernière prise ou le dernier pion (jeton) avancé
     */
    public record Position(byte[] cases, boolean noirs, int droits, int passant, int calme) {
        public long empreinte() {
            long h = noirs ? 7 : 3;
            for (byte b : cases) h = h * 1_000_003L + b;
            return (h * 31 + droits) * 131 + passant;
        }
    }

    /**
     * @param chemin cases traversées par la pièce, départ et arrivée compris (plusieurs sauts aux dames)
     * @param pris   cases des pièces prises, dans l'ordre
     * @param promo  pièce choisie au bout de l'échiquier, 0 sinon
     * @param tour   roque : départ et arrivée de la tour, vide sinon
     */
    public record Coup(int[] chemin, int[] pris, int promo, int[] tour) {
        private static final int[] RIEN = {};

        Coup(int de, int vers, int... pris) {
            this(new int[] {de, vers}, pris, 0, RIEN);
        }

        public int de() {
            return chemin[0];
        }

        public int vers() {
            return chemin[chemin.length - 1];
        }

        public boolean meme(int[] chemin, int promo) {
            return this.promo == promo && Arrays.equals(this.chemin, chemin);
        }
    }

    public static boolean noir(int piece) {
        return piece >= NOIR;
    }

    public static int sorte(int piece) {
        return piece & 7;
    }

    public static Position depart(Jeu jeu) {
        int n = jeu.taille;
        byte[] c = new byte[n * n];
        if (jeu == Jeu.DAMES) {
            for (int i = 0; i < c.length; i++) {
                int l = i / n;
                if ((l + i % n) % 2 == 0 && (l < 4 || l > 5)) c[i] = (byte) (l < 4 ? JETON : JETON | NOIR);
            }
            return new Position(c, false, 0, -1, 0);
        }
        int[] rang = {TOUR, CAVALIER, FOU, DAME, ROI, FOU, CAVALIER, TOUR};
        for (int k = 0; k < 8; k++) {
            c[k] = (byte) rang[k];
            c[8 + k] = PION;
            c[48 + k] = PION | NOIR;
            c[56 + k] = (byte) (rang[k] | NOIR);
        }
        return new Position(c, false, 15, -1, 0);
    }

    /** Tous les coups permis au joueur dont c'est le tour. */
    public static List<Coup> coups(Jeu jeu, Position p) {
        if (jeu == Jeu.DAMES) return coupsDames(p);
        List<Coup> out = new ArrayList<>();
        for (Coup c : coupsEchecs(p)) if (!echec(jouer(jeu, p, c).cases, p.noirs)) out.add(c);
        return out;
    }

    public static Position jouer(Jeu jeu, Position p, Coup c) {
        byte[] t = p.cases.clone();
        int de = c.de(), vers = c.vers(), piece = t[de], n = jeu.taille;
        t[de] = VIDE;
        for (int x : c.pris) t[x] = VIDE;
        t[vers] = (byte) (c.promo > 0 ? c.promo | piece & NOIR : piece);
        boolean avance = sorte(piece) == PION || c.pris.length > 0;   // PION et JETON : même numéro
        int calme = avance ? 0 : p.calme + 1;
        if (jeu == Jeu.DAMES) {
            if (sorte(piece) == JETON && vers / n == (noir(piece) ? 0 : n - 1)) t[vers] = (byte) (REINE | piece & NOIR);
            return new Position(t, !p.noirs, 0, -1, calme);
        }
        if (c.tour.length > 0) {
            t[c.tour[1]] = t[c.tour[0]];
            t[c.tour[0]] = VIDE;
        }
        int droits = p.droits;
        for (int x : new int[] {de, vers}) droits &= ~switch (x) {
            case 0 -> 2;
            case 4 -> 3;
            case 7 -> 1;
            case 56 -> 8;
            case 60 -> 12;
            case 63 -> 4;
            default -> 0;
        };
        int passant = -1;
        if (sorte(piece) == PION && Math.abs(vers - de) == 16) {
            // notée seulement si un pion adverse peut s'en servir : sinon deux positions pareilles paraîtraient différentes
            int autre = PION | ~piece & NOIR;
            if (vers % 8 > 0 && t[vers - 1] == autre || vers % 8 < 7 && t[vers + 1] == autre) passant = (de + vers) / 2;
        }
        return new Position(t, !p.noirs, droits, passant, calme);
    }

    /** @param avant empreintes des positions déjà vues, celle de {@code p} comprise */
    public static Etat etat(Jeu jeu, Position p, long[] avant) {
        if (coups(jeu, p).isEmpty()) return jeu == Jeu.DAMES ? Etat.BLOQUE : echec(p.cases, p.noirs) ? Etat.MAT : Etat.PAT;
        long moi = p.empreinte();
        if (Arrays.stream(avant).filter(h -> h == moi).count() >= 3) return Etat.REPETITION;
        // 50 coups chacun aux échecs, 25 aux dames
        if (p.calme >= (jeu == Jeu.DAMES ? 50 : 100)) return Etat.SANS_PROGRES;
        return jeu == Jeu.ECHECS && matInfaisable(p.cases) ? Etat.MATERIEL : Etat.EN_COURS;
    }

    /** Roi contre roi, avec au plus un cavalier, ou des fous tous sur la même couleur. */
    private static boolean matInfaisable(byte[] t) {
        int cavaliers = 0, fous = 0, couleurs = 0;
        for (int i = 0; i < 64; i++) switch (sorte(t[i])) {
            case VIDE, ROI -> {}
            case CAVALIER -> cavaliers++;
            case FOU -> {
                fous++;
                couleurs |= 1 << (i / 8 + i % 8) % 2;
            }
            default -> {
                return false;
            }
        }
        return cavaliers == 0 ? couleurs != 3 : cavaliers == 1 && fous == 0;
    }

    // ---- échecs ----

    /** Case du roi. */
    public static int roi(byte[] t, boolean noirs) {
        int r = noirs ? ROI | NOIR : ROI;
        for (int i = 0; i < t.length; i++) if (t[i] == r) return i;
        return -1;
    }

    /** Le roi de cette couleur est attaqué. */
    public static boolean echec(byte[] t, boolean noirs) {
        int r = roi(t, noirs);
        return r >= 0 && attaquee(t, r, !noirs);
    }

    private static boolean attaquee(byte[] t, int x, boolean parNoirs) {
        int l = x / 8, k = x % 8, c = parNoirs ? NOIR : 0, sens = parNoirs ? 1 : -1;
        for (int d = -1; d <= 1; d += 2) if (lire(t, l + sens, k + d) == (PION | c)) return true;
        for (int[] s : SAUTS) if (lire(t, l + s[0], k + s[1]) == (CAVALIER | c)) return true;
        for (int[] s : PARTOUT) {
            if (lire(t, l + s[0], k + s[1]) == (ROI | c)) return true;
            int glisse = s[0] != 0 && s[1] != 0 ? FOU : TOUR;
            for (int i = 1; ; i++) {
                int q = lire(t, l + s[0] * i, k + s[1] * i);
                if (q == VIDE) continue;
                if (q == (glisse | c) || q == (DAME | c)) return true;
                break;
            }
        }
        return false;
    }

    /** -1 hors de l'échiquier. */
    private static int lire(byte[] t, int l, int k) {
        return l < 0 || k < 0 || l > 7 || k > 7 ? -1 : t[l * 8 + k];
    }

    /** Sans regarder si le roi reste en échec. */
    private static List<Coup> coupsEchecs(Position p) {
        List<Coup> out = new ArrayList<>();
        byte[] t = p.cases;
        for (int x = 0; x < 64; x++) {
            int piece = t[x], l = x / 8, k = x % 8;
            if (piece == VIDE || noir(piece) != p.noirs) continue;
            switch (sorte(piece)) {
                case PION -> {
                    int s = p.noirs ? -1 : 1;
                    if (lire(t, l + s, k) == VIDE) {
                        pion(out, x, x + 8 * s);
                        if (l == (p.noirs ? 6 : 1) && t[x + 16 * s] == VIDE) out.add(new Coup(x, x + 16 * s));
                    }
                    for (int d = -1; d <= 1; d += 2) {
                        int q = lire(t, l + s, k + d), y = x + 8 * s + d;
                        if (q > VIDE && noir(q) != p.noirs) pion(out, x, y, y);
                        else if (q == VIDE && y == p.passant) out.add(new Coup(x, y, x + d));
                    }
                }
                case CAVALIER -> pas(out, p, x, SAUTS, false);
                case FOU -> pas(out, p, x, DIAGONALES, true);
                case TOUR -> pas(out, p, x, DROITES, true);
                case DAME -> pas(out, p, x, PARTOUT, true);
                default -> {
                    pas(out, p, x, PARTOUT, false);
                    int droits = p.noirs ? p.droits >> 2 : p.droits;
                    if ((droits & 3) == 0 || attaquee(t, x, !p.noirs)) continue;
                    if ((droits & 1) != 0 && t[x + 1] == VIDE && t[x + 2] == VIDE && !attaquee(t, x + 1, !p.noirs))
                        out.add(new Coup(new int[] {x, x + 2}, Coup.RIEN, 0, new int[] {x + 3, x + 1}));
                    if ((droits & 2) != 0 && t[x - 1] == VIDE && t[x - 2] == VIDE && t[x - 3] == VIDE && !attaquee(t, x - 1, !p.noirs))
                        out.add(new Coup(new int[] {x, x - 2}, Coup.RIEN, 0, new int[] {x - 4, x - 1}));
                }
            }
        }
        return out;
    }

    private static void pion(List<Coup> out, int de, int vers, int... pris) {
        if (vers >= 8 && vers < 56) out.add(new Coup(de, vers, pris));
        else for (int promo : PROMOTIONS) out.add(new Coup(new int[] {de, vers}, pris, promo, Coup.RIEN));
    }

    private static void pas(List<Coup> out, Position p, int x, int[][] sens, boolean loin) {
        for (int[] s : sens) for (int i = 1; i == 1 || loin; i++) {
            int l = x / 8 + s[0] * i, k = x % 8 + s[1] * i, q = lire(p.cases, l, k), y = l * 8 + k;
            if (q == VIDE) {
                out.add(new Coup(x, y));
                continue;
            }
            if (q > VIDE && noir(q) != p.noirs) out.add(new Coup(x, y, y));
            break;
        }
    }

    // ---- dames ----

    private static List<Coup> coupsDames(Position p) {
        List<Coup> prises = new ArrayList<>(), calmes = new ArrayList<>();
        byte[] t = p.cases.clone();
        int n = 10;
        for (int x = 0; x < t.length; x++) {
            int piece = t[x];
            if (piece == VIDE || noir(piece) != p.noirs) continue;
            // la pièce quitte sa case : elle peut y repasser pendant la rafle
            t[x] = VIDE;
            rafle(prises, t, new int[] {x}, Coup.RIEN, p.noirs, sorte(piece) == REINE);
            t[x] = (byte) piece;
            for (int[] s : DIAGONALES) {
                if (sorte(piece) == JETON && s[0] != (p.noirs ? -1 : 1)) continue;
                for (int i = 1; i == 1 || sorte(piece) == REINE; i++) {
                    int l = x / n + s[0] * i, k = x % n + s[1] * i;
                    if (l < 0 || k < 0 || l >= n || k >= n || t[l * n + k] != VIDE) break;
                    calmes.add(new Coup(x, l * n + k));
                }
            }
        }
        if (prises.isEmpty()) return calmes;
        // il faut prendre le plus de pièces possible ; deux chemins qui font la même chose ne comptent qu'une fois
        int max = prises.stream().mapToInt(c -> c.pris.length).max().getAsInt();
        Set<String> vus = new HashSet<>();
        prises.removeIf(c -> {
            if (c.pris.length < max) return true;
            int[] tri = c.pris.clone();
            Arrays.sort(tri);
            return !vus.add(c.de() + ">" + c.vers() + Arrays.toString(tri));
        });
        return prises;
    }

    /** Continue une prise depuis la dernière case du chemin. Les pièces prises restent en place jusqu'à la fin et ne se sautent qu'une fois. */
    private static void rafle(List<Coup> out, byte[] t, int[] chemin, int[] pris, boolean noirs, boolean reine) {
        int n = 10, x = chemin[chemin.length - 1];
        boolean suite = false;
        for (int[] s : DIAGONALES) {
            int l = x / n + s[0], k = x % n + s[1];
            while (reine && l >= 0 && k >= 0 && l < n && k < n && t[l * n + k] == VIDE) {
                l += s[0];
                k += s[1];
            }
            if (l < 0 || k < 0 || l >= n || k >= n) continue;
            int proie = l * n + k;
            if (t[proie] == VIDE || noir(t[proie]) == noirs || contient(pris, proie)) continue;
            for (int i = 1; i == 1 || reine; i++) {
                int a = l + s[0] * i, b = k + s[1] * i;
                if (a < 0 || b < 0 || a >= n || b >= n || t[a * n + b] != VIDE) break;
                suite = true;
                rafle(out, t, plus(chemin, a * n + b), plus(pris, proie), noirs, reine);
            }
        }
        if (!suite && pris.length > 0) out.add(new Coup(chemin, pris, 0, Coup.RIEN));
    }

    private static int[] plus(int[] a, int x) {
        int[] b = Arrays.copyOf(a, a.length + 1);
        b[a.length] = x;
        return b;
    }

    private static boolean contient(int[] a, int x) {
        for (int y : a) if (y == x) return true;
        return false;
    }
}
