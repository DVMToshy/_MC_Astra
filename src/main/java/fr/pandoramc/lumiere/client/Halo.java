package fr.pandoramc.lumiere.client;

import java.util.Arrays;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Une boule de lumière. La lumière se propage de bloc en bloc depuis la source, comme celle des torches de Minecraft :
 * elle contourne les murs et ne les traverse pas. L'intensité suit la vraie distance, elle glisse donc sans à-coups quand on marche.
 * Ne change plus une fois créée : lue par les fils qui dessinent les morceaux de monde.
 */
final class Halo {
    final double x, y, z;
    final float force, rayon;
    final int ox, oy, oz, cote;
    /** Pour chaque bloc autour : détour fait par la lumière pour l'atteindre, en blocs ; -1 = pas éclairé. */
    private final byte[] detour;

    Halo(Level level, Vec3 source, float force, float rayon) {
        this.x = source.x;
        this.y = source.y;
        this.z = source.z;
        this.force = force;
        this.rayon = rayon;
        int r = Mth.ceil(rayon);
        int cx = Mth.floor(x), cy = Mth.floor(y), cz = Mth.floor(z);
        cote = 2 * r + 1;
        ox = cx - r;
        oy = cy - r;
        oz = cz - r;
        detour = new byte[cote * cote * cote];
        Arrays.fill(detour, (byte) -1);
        propager(level, r);
    }

    private void propager(Level level, int r) {
        int[] file = new int[detour.length];
        boolean[] vu = new boolean[detour.length];
        int debut = 0, fin = 0, centre = index(r, r, r);
        file[fin++] = centre;
        vu[centre] = true;
        detour[centre] = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int trajet = 1; debut < fin; trajet++) {
            for (int palier = fin; debut < palier; ) {
                int i = file[debut++], a = i / (cote * cote), b = i / cote % cote, c = i % cote;
                for (int d = 0; d < 6; d++) {
                    int na = a + (d == 0 ? 1 : d == 1 ? -1 : 0), nb = b + (d == 2 ? 1 : d == 3 ? -1 : 0), nc = c + (d == 4 ? 1 : d == 5 ? -1 : 0);
                    if (na < 0 || nb < 0 || nc < 0 || na >= cote || nb >= cote || nc >= cote) continue;
                    int n = index(na, nb, nc);
                    if (vu[n]) continue;
                    int plus = trajet - Math.abs(na - r) - Math.abs(nb - r) - Math.abs(nc - r);
                    if (distance(ox + na, oy + nb, oz + nc) + plus >= rayon) continue;
                    vu[n] = true;
                    pos.set(ox + na, oy + nb, oz + nc);
                    if (level.getBlockState(pos).getLightBlock(level, pos) >= 15) continue;   // mur
                    detour[n] = (byte) plus;
                    file[fin++] = n;
                }
            }
        }
    }

    private int index(int a, int b, int c) {
        return (a * cote + b) * cote + c;
    }

    private double distance(int bx, int by, int bz) {
        return distance(bx + 0.5, by + 0.5, bz + 0.5);
    }

    private double distance(double px, double py, double pz) {
        double dx = px - x, dy = py - y, dz = pz - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Lumière reçue par ce bloc, de 0 à 15. */
    float en(int bx, int by, int bz) {
        int a = bx - ox, b = by - oy, c = bz - oz;
        if (a < 0 || b < 0 || c < 0 || a >= cote || b >= cote || c >= cote) return 0;
        int plus = detour[index(a, b, c)];
        if (plus < 0) return 0;
        double t = (distance(bx, by, bz) + plus) / rayon;
        return t >= 1 ? 0 : (float) (force * Math.min(1, 1.12 * (1 - t * (0.35 + 0.65 * t))));
    }

    /** Éclaire-t-elle un bloc de ce morceau de monde (16×16×16), ou juste à côté ? Les coins de son cube n'en reçoivent rien. */
    boolean touche(int sx, int sy, int sz) {
        double dx = ecart(x, sx), dy = ecart(y, sy), dz = ecart(z, sz);
        return dx * dx + dy * dy + dz * dz < rayon * rayon;
    }

    /** Distance jusqu'au milieu du bloc le plus proche du morceau, agrandi d'un bloc. */
    private static double ecart(double v, int s) {
        double bas = s * 16 - 0.5, haut = s * 16 + 16.5;
        return v < bas ? bas - v : v > haut ? v - haut : 0;
    }

    boolean pareil(Halo h) {
        return x == h.x && y == h.y && z == h.z && force == h.force && rayon == h.rayon && Arrays.equals(detour, h.detour);
    }
}
