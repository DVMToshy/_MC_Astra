package fr.pandoramc.mob;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carte.Carte;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec2;
import org.jetbrains.annotations.Nullable;

/**
 * Où sont les forêts, et par où passer de l'une à l'autre, même là où aucun joueur n'est. La carte de Harlan n'a qu'un
 * biome : ses forêts, ses villes et ses eaux sont dans une grille (data/pandoramc/migration, une lettre par case de
 * 64 blocs, à refaire quand la carte change). Dans un autre monde, on regarde les biomes.
 */
final class Terrain {
    private static final int CASE = 64;
    /** Cases regardées au plus pour un trajet. */
    private static final int RECHERCHE = 6000;

    /** La grille ({@code null} = on regarde les biomes), son côté en cases, et la dernière case où l'on peut aller. */
    private final char @Nullable [] cases;
    private final int cote;

    private Terrain(char @Nullable [] cases, int cote) {
        this.cases = cases;
        this.cote = cote;
    }

    static Terrain de(ServerLevel level) {
        if (!Carte.estHarlan(level.getChunkSource().getGenerator())) return new Terrain(null, 0);
        String nom = "/data/pandoramc/migration/" + (Carte.estAncienne(level) ? "harlan1" : "harlan") + ".txt";
        try (InputStream in = Terrain.class.getResourceAsStream(nom)) {
            if (in == null) throw new IOException("absent");
            List<String> lignes = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII)).lines().filter(l -> !l.isBlank()).toList();
            int n = lignes.size();
            char[] cases = new char[n * n];
            for (int j = 0; j < n; j++) lignes.get(j).getChars(0, n, cases, j * n);
            return new Terrain(cases, n);
        } catch (IOException | RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : grille de migration {} illisible", nom, e);
            return new Terrain(null, 0);
        }
    }

    private int indice(double bloc) {
        return (int) Math.floor(bloc / CASE) + cote / 2;
    }

    private double centre(int indice) {
        return (indice - cote / 2 + 0.5) * CASE;
    }

    private char lire(int i, int j) {
        return i < 0 || j < 0 || i >= cote || j >= cote ? 'x' : cases[j * cote + i];
    }

    boolean foret(ServerLevel level, double x, double z) {
        if (!level.getWorldBorder().isWithinBounds(x, z)) return false;
        if (cases != null) return lire(indice(x), indice(z)) == 'f';
        Holder<Biome> b = biome(level, x, z);
        return b.is(BiomeTags.IS_FOREST) || b.is(BiomeTags.IS_TAIGA) || b.is(BiomeTags.IS_JUNGLE);
    }

    /** Ne charge aucun morceau de monde : là où rien n'est chargé, Minecraft recalcule le biome. */
    private static Holder<Biome> biome(ServerLevel level, double x, double z) {
        return level.getBiome(BlockPos.containing(x, level.getSeaLevel() + 4, z));
    }

    /** Les étapes d'un endroit à l'autre, par les bois de préférence, en évitant villes et eaux ; null si on ne peut pas y aller. */
    @Nullable List<Vec2> trajet(ServerLevel level, double x0, double z0, double x1, double z1) {
        Vec2 fin = new Vec2((float) x1, (float) z1);
        if (cases == null) return toutDroit(level, x0, z0, fin);
        int i0 = indice(x0), j0 = indice(z0), i1 = indice(x1), j1 = indice(z1);
        if (lire(i1, j1) == 'x' || i0 < 0 || j0 < 0 || i0 >= cote || j0 >= cote) return null;
        float[] cout = new float[cote * cote];
        int[] avant = new int[cote * cote];
        Arrays.fill(cout, Float.MAX_VALUE);
        PriorityQueue<float[]> file = new PriorityQueue<>((a, b) -> Float.compare(a[0], b[0]));
        int depart = j0 * cote + i0, but = j1 * cote + i1;
        cout[depart] = 0;
        avant[depart] = -1;
        file.add(new float[]{0, depart});
        for (int vus = 0; !file.isEmpty() && vus < RECHERCHE; vus++) {
            int c = (int) file.poll()[1];
            if (c == but) break;
            int i = c % cote, j = c / cote;
            for (int di = -1; di <= 1; di++) for (int dj = -1; dj <= 1; dj++) {
                if (di == 0 && dj == 0) continue;
                float pas = prix(lire(i + di, j + dj));
                // En diagonale, il ne coupe pas le coin d'un lac ou d'une ville.
                if (pas == 0 || di != 0 && dj != 0 && (prix(lire(i + di, j)) == 0 || prix(lire(i, j + dj)) == 0)) continue;
                int v = (j + dj) * cote + i + di;
                float total = cout[c] + pas * (di != 0 && dj != 0 ? 1.414F : 1F);
                if (total >= cout[v]) continue;
                cout[v] = total;
                avant[v] = c;
                file.add(new float[]{total + (float) Math.hypot(i + di - i1, j + dj - j1), v});
            }
        }
        if (cout[but] == Float.MAX_VALUE) return null;
        List<Vec2> etapes = new ArrayList<>();
        etapes.add(fin);
        for (int c = avant[but]; c >= 0 && c != depart; c = avant[c]) etapes.add(0, new Vec2((float) centre(c % cote), (float) centre(c / cote)));
        return etapes;
    }

    private static float prix(char c) {
        return switch (c) {
            case 'f' -> 1F;
            case 'p' -> 2F;
            case 'm' -> 4F;
            default -> 0F;
        };
    }

    private @Nullable List<Vec2> toutDroit(ServerLevel level, double x0, double z0, Vec2 fin) {
        List<Vec2> etapes = new ArrayList<>();
        int n = Math.max(1, (int) Math.round(Math.hypot(fin.x - x0, fin.y - z0) / CASE));
        for (int k = 1; k <= n; k++) {
            double x = x0 + (fin.x - x0) * k / n, z = z0 + (fin.y - z0) * k / n;
            if (biome(level, x, z).is(BiomeTags.IS_OCEAN)) return null;
            etapes.add(new Vec2((float) x, (float) z));
        }
        return etapes;
    }
}
