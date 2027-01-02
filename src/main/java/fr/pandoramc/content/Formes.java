package fr.pandoramc.content;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import java.util.Arrays;
import java.util.Collection;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Assemble des boîtes en une seule forme (hitbox). Les ajouter une à une avec {@link Shapes#or} recalcule toute la forme
 * à chaque boîte : avec des centaines de boîtes par bloc, cela prenait plus d'une minute à chaque démarrage du jeu.
 * Ici on note d'abord tous les plans de coupe, puis on remplit une seule grille.
 */
public final class Formes {
    /** En dessous, deux plans de coupe sont le même (comme dans {@link Shapes}). */
    private static final double EPS = 1.0E-7;

    private Formes() {}

    /** Réunion de ces boîtes : x1, y1, z1, x2, y2, z2 en blocs. */
    public static VoxelShape union(Collection<double[]> boites) {
        double[][] b = boites.stream().filter(q -> q[3] - q[0] >= EPS && q[4] - q[1] >= EPS && q[5] - q[2] >= EPS).toArray(double[][]::new);
        if (b.length == 0) return Shapes.empty();
        if (b.length == 1) return Shapes.create(b[0][0], b[0][1], b[0][2], b[0][3], b[0][4], b[0][5]);
        double[] xs = plans(b, 0), ys = plans(b, 1), zs = plans(b, 2);
        BitSetDiscreteVoxelShape grille = new BitSetDiscreteVoxelShape(xs.length - 1, ys.length - 1, zs.length - 1);
        for (double[] q : b) {
            int x1 = rang(xs, q[0]), x2 = rang(xs, q[3]), y1 = rang(ys, q[1]), y2 = rang(ys, q[4]), z1 = rang(zs, q[2]), z2 = rang(zs, q[5]);
            for (int x = x1; x < x2; x++) for (int y = y1; y < y2; y++) for (int z = z1; z < z2; z++) grille.fill(x, y, z);
        }
        // Regroupe les cases en grandes boîtes, et laisse de côté les plans de coupe devenus inutiles.
        java.util.List<double[]> grandes = new java.util.ArrayList<>();
        grille.forAllBoxes((x1, y1, z1, x2, y2, z2) -> grandes.add(new double[] {xs[x1], ys[y1], zs[z1], xs[x2], ys[y2], zs[z2]}), true);
        if (grandes.size() < b.length) return union(grandes);
        return new ArrayVoxelShape(grille, liste(xs), liste(ys), liste(zs));
    }

    private static DoubleList liste(double[] plans) {
        return DoubleArrayList.wrap(plans);
    }

    /** Les bords des boîtes sur cet axe, dans l'ordre et sans doublon. */
    private static double[] plans(double[][] b, int axe) {
        double[] v = new double[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            v[2 * i] = b[i][axe];
            v[2 * i + 1] = b[i][axe + 3];
        }
        Arrays.sort(v);
        int n = 0;
        for (double d : v) if (n == 0 || d - v[n - 1] >= EPS) v[n++] = d;
        return Arrays.copyOf(v, n);
    }

    private static int rang(double[] plans, double v) {
        int i = Arrays.binarySearch(plans, v);
        if (i >= 0) return i;
        i = -i - 1;
        return i > 0 && v - plans[i - 1] < EPS ? i - 1 : i;
    }
}
