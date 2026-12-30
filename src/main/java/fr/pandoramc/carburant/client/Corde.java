package fr.pandoramc.carburant.client;

/**
 * Un tuyau souple : des points reliés, avec du poids, de la raideur (il fait des courbes, pas des plis), un peu de mémoire de son enroulement,
 * et du frottement quand il traîne par terre. Calcul pur, sans rien du jeu : le décor passe par {@link Decor}.
 */
final class Corde {
    static final int N = 60;
    /** Points tenus par l'embout à chaque bout. */
    private static final int TENUS = 2;
    /** Longueur qui ignore le décor à chaque bout, en blocs : l'embout entre dans la carrosserie ou dans le jerrican. */
    private static final double LIBRE = 0.4;
    private static final int PAS = 5, TOURS = 14;
    private static final double POIDS = 0.034, AIR = 0.985, FROTTE = 0.55, RAIDE = 0.42, COURBE = 0.9;
    /** Rayon de la courbe la plus serrée, en blocs. */
    private static final double PLI = 0.17;

    /** Le décor : repousse le point (x, y, z) de p s'il est dans un bloc ou contre un joueur. Rend vrai s'il touche. */
    interface Decor {
        boolean repousser(double[] p, double rayon);
    }

    final double[][] p = new double[N][3], avant = new double[N][3];
    private final double[][] vieux = new double[N][3];
    final double rayon;
    double longueur;
    /** Ticks sans bouger. */
    int calme;
    /** Les deux bouts : ce qu'on y a accroché. */
    Object debut, fin;
    /** L'essence dans le tuyau, de 0 (jerrican) à 1 (épave) : le front qui avance, et la fin quand le réservoir est vide. */
    double front = 1, queue = 1;
    /** Chemin parcouru par l'essence, en blocs, pour les bulles. */
    double coule, couleAvant;
    long heure;

    Corde(double[] a, double[] b, double longueur, double rayon) {
        this.longueur = longueur;
        this.rayon = rayon;
        for (int i = 0; i < N; i++) for (int k = 0; k < 3; k++) p[i][k] = avant[i][k] = vieux[i][k] = a[k] + (b[k] - a[k]) * i / (N - 1);
    }

    /** Les mêmes points, dans l'autre sens. */
    void retourner() {
        for (double[][] t : new double[][][] {p, avant, vieux}) for (int i = 0; i < N / 2; i++) {
            double[] x = t[i];
            t[i] = t[N - 1 - i];
            t[N - 1 - i] = x;
        }
    }

    /** Un tick : a et b sont les bouts, sa et sb le sens où le tuyau en sort. */
    void avancer(double[] a, double[] sa, double[] b, double[] sb, double voulue, Decor decor) {
        double ecart = voulue - longueur;
        longueur += Math.clamp(ecart, -0.06, 0.25);
        double d = Math.sqrt(dist2(a, b));
        longueur = Math.max(longueur, d * 1.03 + 0.1);
        double bouge = Math.max(dist2(a, p[0]), dist2(b, p[N - 1]));
        if (bouge > 1.0E-8 || Math.abs(ecart) > 1.0E-3) calme = 0;
        for (int i = 0; i < N; i++) System.arraycopy(p[i], 0, avant[i], 0, 3);
        if (calme > 30) return;
        double pas = longueur / (N - 1), h2 = 1.0 / (PAS * PAS);
        int saut = Math.clamp((int) Math.round(PLI * 1.7 / pas), 2, 12);
        double corde = 2 * PLI * Math.sin(Math.min(Math.PI / 2, saut * pas / PLI / 2));
        int libres = Math.clamp((int) Math.ceil(LIBRE / pas), TENUS, N / 3);
        double[] a0 = p[0].clone(), b0 = p[N - 1].clone(), q = new double[3];
        for (int n = 1; n <= PAS; n++) {
            double u = (double) n / PAS;
            for (int i = 0; i < N; i++) for (int k = 0; k < 3; k++) {
                double v = Math.clamp((p[i][k] - vieux[i][k]) * AIR, -0.25, 0.25);
                vieux[i][k] = p[i][k];
                p[i][k] += v - (k == 1 ? POIDS * h2 : 0);
            }
            for (int t = 0; t < TOURS; t++) {
                tenir(a0, a, sa, b0, b, sb, u, pas);
                // Raideur : chaque point revient entre ses voisins, un peu décalé de côté (le tuyau a été enroulé).
                for (int j = 0; j < 2; j++) for (int i = 1 + ((t + j) & 1); i < N - 1; i += 2) {
                    double tx = p[i + 1][0] - p[i - 1][0], tz = p[i + 1][2] - p[i - 1][2], c = COURBE * pas / 4 * Math.sin(i * 0.21 + 0.6);
                    double ex = (p[i - 1][0] + p[i + 1][0]) / 2 - tz * c - p[i][0], ey = (p[i - 1][1] + p[i + 1][1]) / 2 - p[i][1],
                            ez = (p[i - 1][2] + p[i + 1][2]) / 2 + tx * c - p[i][2];
                    plier(i, ex * RAIDE, ey * RAIDE, ez * RAIDE);
                }
                // Il ne se plie pas plus serré que PLI : deux points éloignés gardent un écart minimum.
                for (int i = saut; i < N; i++) ouvrir(p[i - saut], p[i], corde);
                // Longueur : il ne s'étire pas.
                if ((t & 1) == 0) for (int i = 1; i < N; i++) tirer(i, pas);
                else for (int i = N - 1; i > 0; i--) tirer(i, pas);
                if (t % 4 == 3 || t == TOURS - 1) for (int i = libres; i < N - libres; i++) {
                    System.arraycopy(p[i], 0, q, 0, 3);
                    if (!decor.repousser(p[i], rayon)) continue;
                    // Frottement : il glisse mal sur ce qu'il touche.
                    double nx = p[i][0] - q[0], ny = p[i][1] - q[1], nz = p[i][2] - q[2], l = Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (l < 1.0E-9) continue;
                    nx /= l;
                    ny /= l;
                    nz /= l;
                    double gx = p[i][0] - vieux[i][0], gy = p[i][1] - vieux[i][1], gz = p[i][2] - vieux[i][2], s = gx * nx + gy * ny + gz * nz;
                    gx -= s * nx;
                    gy -= s * ny;
                    gz -= s * nz;
                    double g = Math.sqrt(gx * gx + gy * gy + gz * gz), f = g < 0.0012 ? 1 : FROTTE;
                    p[i][0] -= gx * f;
                    p[i][1] -= gy * f;
                    p[i][2] -= gz * f;
                }
            }
            tenir(a0, a, sa, b0, b, sb, u, pas);
        }
        double m = 0;
        for (int i = 0; i < N; i++) m = Math.max(m, dist2(p[i], avant[i]));
        calme = m < 4.0E-6 ? calme + 1 : 0;
    }

    private void tenir(double[] a0, double[] a, double[] sa, double[] b0, double[] b, double[] sb, double u, double pas) {
        for (int i = 0; i < TENUS; i++) for (int k = 0; k < 3; k++) {
            p[i][k] = a0[k] + (a[k] - a0[k]) * u + sa[k] * pas * i;
            p[N - 1 - i][k] = b0[k] + (b[k] - b0[k]) * u + sb[k] * pas * i;
        }
    }

    private void plier(int i, double x, double y, double z) {
        double[] a = p[i - 1], b = p[i], c = p[i + 1];
        b[0] += x / 2;
        b[1] += y / 2;
        b[2] += z / 2;
        a[0] -= x / 4;
        a[1] -= y / 4;
        a[2] -= z / 4;
        c[0] -= x / 4;
        c[1] -= y / 4;
        c[2] -= z / 4;
    }

    private static void ouvrir(double[] a, double[] b, double corde) {
        double x = b[0] - a[0], y = b[1] - a[1], z = b[2] - a[2], l = Math.sqrt(x * x + y * y + z * z);
        if (l >= corde || l < 1.0E-7) return;
        double e = (l - corde) / l * 0.25;
        a[0] += x * e;
        a[1] += y * e;
        a[2] += z * e;
        b[0] -= x * e;
        b[1] -= y * e;
        b[2] -= z * e;
    }

    private void tirer(int i, double pas) {
        double[] a = p[i - 1], b = p[i];
        double x = b[0] - a[0], y = b[1] - a[1], z = b[2] - a[2], l = Math.sqrt(x * x + y * y + z * z);
        if (l < 1.0E-7) return;
        double e = (l - pas) / l * 0.5;
        a[0] += x * e;
        a[1] += y * e;
        a[2] += z * e;
        b[0] -= x * e;
        b[1] -= y * e;
        b[2] -= z * e;
    }

    static double dist2(double[] a, double[] b) {
        double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
        return x * x + y * y + z * z;
    }
}
