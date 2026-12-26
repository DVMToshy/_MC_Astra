package fr.pandoramc.defibrillateur.client;

import java.util.List;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Un fil souple entre l'appareil et une électrode : il pend, traîne au sol, et passe par-dessus les corps sans les traverser. */
final class Fil {
    static final double RAYON = 0.016;
    private static final int NOEUDS = 44, TOURS = 14, COURBE = 3;
    /** Bout de câble raide à la sortie de l'électrode, en blocs. */
    private static final double PAS = 1 / 90.0, SORTIE = 0.045;

    /** Une partie d'un corps, en pixels de son modèle ; le dos (+z) d'un joueur couché touche le sol, rien ne sort par là. */
    static final class Boite {
        final Vec3 pieds;
        final Matrix4f place, inverse;
        final float x1, y1, z1, x2, y2, z2;
        final boolean couche;

        Boite(Vec3 pieds, Matrix4f place, boolean couche, float x1, float y1, float z1, float x2, float y2, float z2) {
            this.pieds = pieds;
            this.place = place;
            this.couche = couche;
            inverse = new Matrix4f(place).invert();
            float m = 0.35F;
            this.x1 = x1 - m;
            this.y1 = y1 - m;
            this.z1 = z1 - m;
            this.x2 = x2 + m;
            this.y2 = y2 + m;
            this.z2 = z2 + m;
        }

        /** Sort un point de la boîte par la face la plus proche. */
        boolean sortir(double[] p) {
            Vector3f v = inverse.transformPosition(new Vector3f((float) (p[0] - pieds.x), (float) (p[1] - pieds.y), (float) (p[2] - pieds.z)));
            if (v.x <= x1 || v.x >= x2 || v.y <= y1 || v.y >= y2 || v.z <= z1 || v.z >= z2) return false;
            float[] d = {v.x - x1, x2 - v.x, v.y - y1, y2 - v.y, v.z - z1, couche ? 99 : z2 - v.z};
            int k = 0;
            for (int i = 1; i < 6; i++) if (d[i] < d[k]) k = i;
            switch (k) {
                case 0 -> v.x = x1;
                case 1 -> v.x = x2;
                case 2 -> v.y = y1;
                case 3 -> v.y = y2;
                case 4 -> v.z = z1;
                default -> v.z = z2;
            }
            place.transformPosition(v);
            p[0] = pieds.x + v.x;
            p[1] = pieds.y + v.y;
            p[2] = pieds.z + v.z;
            return true;
        }
    }

    private final double[][] p = new double[NOEUDS][3], v = new double[NOEUDS][3];
    private double longueur;
    private long image;

    /** Le fil va de {@code a} (l'appareil) à {@code b} (l'électrode), d'où il sort dans la direction {@code sens}. */
    Vec3[] avancer(Level level, Vec3 a, Vec3 b, Vec3 sens, List<Boite> boites) {
        long now = Util.getMillis();
        double loin = a.distanceTo(b), voulue = loin * 1.12 + 0.35;
        if (image == 0 || now - image > 1000) {
            longueur = voulue;
            for (int i = 0; i < NOEUDS; i++) {
                double t = i / (NOEUDS - 1.0);
                mettre(p[i], a.lerp(b, t).subtract(0, 1.2 * t * (1 - t), 0));
                v[i][0] = v[i][1] = v[i][2] = 0;
                blocs(level, p[i]);
            }
            image = now - 16;
        }
        double dt = Math.min(0.1, (now - image) / 1000.0);
        image = now;
        longueur = Math.max(loin * 1.03, longueur + (voulue - longueur) * (1 - Math.exp(-5 * dt)));
        int n = Mth.ceil(dt / PAS);
        double[] a0 = p[0].clone(), b0 = p[NOEUDS - 1].clone();
        for (int k = 1; k <= n; k++) {
            double t = (double) k / n;
            pas(level, new Vec3(Mth.lerp(t, a0[0], a.x), Mth.lerp(t, a0[1], a.y), Mth.lerp(t, a0[2], a.z)),
                    new Vec3(Mth.lerp(t, b0[0], b.x), Mth.lerp(t, b0[1], b.y), Mth.lerp(t, b0[2], b.z)), sens, boites, dt / n);
        }
        return arrondi();
    }

    /** Les nœuds, reliés par une courbe douce. */
    private Vec3[] arrondi() {
        Vec3[] r = new Vec3[(NOEUDS - 1) * COURBE + 1];
        for (int i = 0; i < r.length; i++) {
            int a = Math.min(i / COURBE, NOEUDS - 2);
            float t = (float) (i - a * COURBE) / COURBE;
            double[] w = p[Math.max(0, a - 1)], x = p[a], y = p[a + 1], z = p[Math.min(NOEUDS - 1, a + 2)];
            double[] q = new double[3];
            for (int c = 0; c < 3; c++) q[c] = Mth.catmullrom(t, 0, (float) (x[c] - w[c]), (float) (y[c] - w[c]), (float) (z[c] - w[c])) + w[c];
            r[i] = new Vec3(q[0], q[1], q[2]);
        }
        return r;
    }

    private void pas(Level level, Vec3 a, Vec3 b, Vec3 sens, List<Boite> boites, double h) {
        double maille = longueur / (NOEUDS - 1), frein = Math.exp(-3.5 * h);
        double[][] avant = new double[NOEUDS][];
        for (int i = 0; i < NOEUDS; i++) {
            avant[i] = p[i].clone();
            v[i][1] -= 9.8 * h;
            for (int c = 0; c < 3; c++) p[i][c] += Mth.clamp(v[i][c] * frein, -7, 7) * h;
        }
        boolean[] touche = new boolean[NOEUDS];
        for (int tour = 0; tour < TOURS; tour++) {
            mettre(p[0], a);
            mettre(p[NOEUDS - 1], b);
            mettre(p[NOEUDS - 2], b.add(sens.scale(SORTIE)));
            for (int i = 0; i < NOEUDS - 1; i++) ecarter(i, i + 1, maille, true, 1);
            for (int i = NOEUDS - 2; i >= 0; i--) ecarter(i, i + 1, maille, true, 1);
            // Un peu raide : il fait des courbes, pas des plis.
            for (int i = 0; i < NOEUDS - 2; i++) ecarter(i, i + 2, maille * 1.75, false, 0.25);
            boolean sol = tour == TOURS / 2 || tour == TOURS - 1;
            for (int i = 1; i < NOEUDS - 2; i++) {
                for (Boite o : boites) touche[i] |= o.sortir(p[i]);
                if (sol) touche[i] |= blocs(level, p[i]);
            }
        }
        for (int i = 0; i < NOEUDS; i++) for (int c = 0; c < 3; c++) v[i][c] = (p[i][c] - avant[i][c]) / h * (touche[i] ? Math.exp(-14 * h) : 1);
    }

    /** Rapproche deux nœuds trop loin, ou éloigne deux nœuds trop près. */
    private void ecarter(int i, int j, double d, boolean max, double force) {
        double x = p[j][0] - p[i][0], y = p[j][1] - p[i][1], z = p[j][2] - p[i][2], l = Math.sqrt(x * x + y * y + z * z);
        if (l < 1.0E-6 || (max ? l <= d : l >= d)) return;
        boolean fixeI = i == 0, fixeJ = j >= NOEUDS - 2;
        if (fixeI && fixeJ) return;
        double k = (l - d) / l * force, ki = fixeI ? 0 : fixeJ ? k : k / 2, kj = fixeJ ? 0 : fixeI ? k : k / 2;
        p[i][0] += x * ki;
        p[i][1] += y * ki;
        p[i][2] += z * ki;
        p[j][0] -= x * kj;
        p[j][1] -= y * kj;
        p[j][2] -= z * kj;
    }

    /** Un point entré dans un bloc remonte dessus, ou ressort par le côté s'il est profond. */
    private static boolean blocs(Level level, double[] q) {
        boolean touche = false;
        for (int k = 0; k < 2; k++) {
            BlockPos b = BlockPos.containing(q[0], q[1] - RAYON, q[2]);
            double x = q[0] - b.getX(), y = q[1] - RAYON - b.getY(), z = q[2] - b.getZ();
            boolean dedans = false;
            for (AABB o : level.getBlockState(b).getCollisionShape(level, b).toAabbs()) {
                if (x <= o.minX || x >= o.maxX || z <= o.minZ || z >= o.maxZ || y < o.minY || y >= o.maxY) continue;
                double haut = o.maxY - y, ouest = x - o.minX, est = o.maxX - x, nord = z - o.minZ, sud = o.maxZ - z, cote = Math.min(Math.min(ouest, est), Math.min(nord, sud));
                if (haut < 0.12 || haut <= cote) q[1] += haut + 1.0E-4;
                else if (cote == ouest) q[0] -= ouest + RAYON;
                else if (cote == est) q[0] += est + RAYON;
                else if (cote == nord) q[2] -= nord + RAYON;
                else q[2] += sud + RAYON;
                dedans = touche = true;
                break;
            }
            if (!dedans) return touche;
        }
        return touche;
    }

    private static void mettre(double[] q, Vec3 d) {
        q[0] = d.x;
        q[1] = d.y;
        q[2] = d.z;
    }
}
