package fr.pandoramc.build

import groovy.transform.CompileStatic

/**
 * Hitbox sur mesure d'un bloc agrandi ("echelle") : le modèle agrandi est découpé case par case
 * (3 blocs de chaque côté, 3 au-dessus au plus). Même remplissage que {@link BbModel#hitboxes} (27 points par pixel,
 * testés dans le repère du cube tourné), mais en un seul passage sur toute la zone, puis regroupé par case.
 */
@CompileStatic
class GiantHitbox {
    static final int R = 3, H = 3
    static final int O = 16 * R, N = 16 * (2 * R + 1), NY = 16 * (H + 1)

    /** Boîtes de la case du bloc posé (0, 0, 0) et des autres cases : [o: [cx, cy, cz], boxes: [[x1, y1, z1, x2, y2, z2]...]]. */
    List<List<Double>> main = []
    List<Map> parties = []

    static double d(Object o) { ((Number) o).doubleValue() }

    GiantHitbox(List<Map> elements) {
        for (Map c : cases(elements, null)) {
            if (c.get('o') == [0, 0, 0]) main = (List<List<Double>>) c.get('boxes')
            else parties << c
        }
    }

    /**
     * Toutes les cases touchées par ces cubes : [[o: [cx, cy, cz], boxes: [...]]...].
     * ouvert : null, ou la rotation de la pièce entière une fois ouverte [axis, angle, origin], ajoutée à celle de chaque cube.
     */
    static List<Map> cases(List<Map> elements, Map ouvert) {
        boolean[][][] full = new boolean[N][NY][N]
        List<Map> solid = elements.findAll { Map it -> it.get('shade') != false }
        for (Map el : (solid ?: elements)) fill(full, el, ouvert)
        List<Map> out = []
        for (int cy = 0; cy <= H; cy++) for (int cx = -R; cx <= R; cx++) for (int cz = -R; cz <= R; cz++) {
            List<List<Double>> boxes = merge(full, (cx + R) * 16, cy * 16, (cz + R) * 16)
            if (boxes) out << ([o: [cx, cy, cz], boxes: boxes] as Map)
        }
        return out
    }

    private static void fill(boolean[][][] full, Map el, Map ouvert) {
        List from = (List) el.get('from'), to = (List) el.get('to')
        double[] f = new double[3], t = new double[3]
        for (int i = 0; i < 3; i++) {
            f[i] = Math.min(d(from[i]), d(to[i])); t[i] = Math.max(d(from[i]), d(to[i]))
            if (t[i] - f[i] < 0.5) { double m = (f[i] + t[i]) / 2; f[i] = m - 0.25; t[i] = m + 0.25 }
        }
        Map rot = (Map) el.get('rotation')
        int ax = -1
        double ca = 1, sa = 0
        double[] org = new double[3]
        // Boîte englobante du cube (tourné) dans la zone.
        double[][] corners = new double[8][3]
        for (int c = 0; c < 8; c++) {
            corners[c][0] = (c & 1) ? t[0] : f[0]; corners[c][1] = (c & 2) ? t[1] : f[1]; corners[c][2] = (c & 4) ? t[2] : f[2]
        }
        double[] m = null   // rotation libre (BbModel.libre) : matrice 3 x 3
        if (rot && rot.get('m')) {
            m = new double[9]
            List lm = (List) rot.get('m'), o = (List) rot.get('origin')
            for (int i = 0; i < 9; i++) m[i] = d(lm[i])
            for (int i = 0; i < 3; i++) org[i] = d(o[i])
            for (double[] p : corners) {
                double a = p[0] - org[0], b = p[1] - org[1], c = p[2] - org[2]
                for (int i = 0; i < 3; i++) p[i] = org[i] + m[3 * i] * a + m[3 * i + 1] * b + m[3 * i + 2] * c
            }
        } else if (rot) {
            ax = ['x', 'y', 'z'].indexOf(rot.get('axis'))
            double a = Math.toRadians(d(rot.get('angle')))
            ca = Math.cos(a); sa = Math.sin(a)
            List o = (List) rot.get('origin')
            for (int i = 0; i < 3; i++) org[i] = d(o[i])
            int u = (ax + 1) % 3, v = (ax + 2) % 3
            for (double[] p : corners) {
                double du = p[u] - org[u], dv = p[v] - org[v]
                p[u] = org[u] + du * ca - dv * sa
                p[v] = org[v] + du * sa + dv * ca
            }
        }
        // Pièce ouverte : seconde rotation, autour de la charnière.
        int bx = -1
        double cb = 1, sb = 0
        double[] piv = new double[3]
        if (ouvert) {
            bx = ['x', 'y', 'z'].indexOf(ouvert.get('axis'))
            double b = Math.toRadians(d(ouvert.get('angle')))
            cb = Math.cos(b); sb = Math.sin(b)
            List o = (List) ouvert.get('origin')
            for (int i = 0; i < 3; i++) piv[i] = d(o[i])
            int u = (bx + 1) % 3, v = (bx + 2) % 3
            for (double[] p : corners) {
                double du = p[u] - piv[u], dv = p[v] - piv[v]
                p[u] = piv[u] + du * cb - dv * sb
                p[v] = piv[v] + du * sb + dv * cb
            }
        }
        int[] lo = new int[3], hi = new int[3]
        int[] off = [O, 0, O] as int[], size = [N, NY, N] as int[]
        for (int i = 0; i < 3; i++) {
            double mn = Double.MAX_VALUE, mx = -Double.MAX_VALUE
            for (double[] p : corners) { mn = Math.min(mn, p[i]); mx = Math.max(mx, p[i]) }
            mn += off[i]; mx += off[i]
            if (mx <= 0 || mn >= size[i]) return
            lo[i] = Math.max(0, (int) Math.floor(mn + 0.01))
            hi[i] = Math.min(size[i] - 1, (int) Math.ceil(mx - 0.01) - 1)
            if (hi[i] < lo[i]) { hi[i] = lo[i] = Math.max(0, Math.min(size[i] - 1, (int) Math.floor(mn))) }
        }
        double[] S = [1 / 6d, 0.5d, 5 / 6d] as double[]
        double[] p = new double[3]
        int u = (ax + 1) % 3, v = (ax + 2) % 3, bu = (bx + 1) % 3, bv = (bx + 2) % 3
        for (int x = lo[0]; x <= hi[0]; x++) for (int y = lo[1]; y <= hi[1]; y++) for (int z = lo[2]; z <= hi[2]; z++) {
            if (full[x][y][z]) continue
            boolean hit = false
            for (int i = 0; i < 27 && !hit; i++) {
                p[0] = x - O + S[i % 3]; p[1] = y + S[i.intdiv(3) % 3]; p[2] = z - O + S[i.intdiv(9)]
                if (bx >= 0) {   // charnière d'abord
                    double du = p[bu] - piv[bu], dv = p[bv] - piv[bv]
                    p[bu] = piv[bu] + du * cb + dv * sb
                    p[bv] = piv[bv] - du * sb + dv * cb
                }
                if (m != null) {
                    double a = p[0] - org[0], b = p[1] - org[1], c = p[2] - org[2]
                    for (int k = 0; k < 3; k++) p[k] = org[k] + m[k] * a + m[3 + k] * b + m[6 + k] * c
                }
                if (ax >= 0) {   // rotation inverse autour de l'origine du cube
                    double du = p[u] - org[u], dv = p[v] - org[v]
                    p[u] = org[u] + du * ca + dv * sa
                    p[v] = org[v] - du * sa + dv * ca
                }
                hit = p[0] >= f[0] - 0.01 && p[0] <= t[0] + 0.01 && p[1] >= f[1] - 0.01 && p[1] <= t[1] + 0.01 && p[2] >= f[2] - 0.01 && p[2] <= t[2] + 0.01
            }
            if (hit) full[x][y][z] = true
        }
    }

    /** Regroupement glouton (x, puis z, puis y) des pixels d'une case de 16 px, coordonnées de la case. */
    private static List<List<Double>> merge(boolean[][][] all, int x0, int y0, int z0) {
        boolean[][][] g = new boolean[16][16][16]
        boolean any = false
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            g[x][y][z] = all[x0 + x][y0 + y][z0 + z]
            any = any || g[x][y][z]
        }
        List<List<Double>> boxes = []
        if (!any) return boxes
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (!g[x][y][z]) continue
            int x2 = x
            while (x2 + 1 < 16 && g[x2 + 1][y][z]) x2++
            int z2 = z
            while (z2 + 1 < 16 && row(g, x, x2, y, z2 + 1)) z2++
            int y2 = y
            while (y2 + 1 < 16 && layer(g, x, x2, y2 + 1, z, z2)) y2++
            for (int a = x; a <= x2; a++) for (int b = y; b <= y2; b++) for (int c = z; c <= z2; c++) g[a][b][c] = false
            boxes << ([(double) x, (double) y, (double) z, (double) (x2 + 1), (double) (y2 + 1), (double) (z2 + 1)] as List<Double>)
        }
        return boxes
    }

    private static boolean row(boolean[][][] g, int x, int x2, int y, int z) {
        for (int a = x; a <= x2; a++) if (!g[a][y][z]) return false
        return true
    }

    private static boolean layer(boolean[][][] g, int x, int x2, int y, int z, int z2) {
        for (int a = x; a <= x2; a++) for (int c = z; c <= z2; c++) if (!g[a][y][c]) return false
        return true
    }
}
