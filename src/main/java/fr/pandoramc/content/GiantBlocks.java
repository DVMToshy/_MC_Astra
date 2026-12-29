package fr.pandoramc.content;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.registries.DeferredBlock;

/**
 * Blocs de contenu plus grands que ce qu'un modèle Minecraft permet (champ "echelle" du JSON, ex. 2 = deux fois plus grand).
 * Le modèle Blockbench garde sa taille normale ; le client l'agrandit à l'affichage (voir client.GiantModel).
 * Hitbox sur mesure : le bloc posé ne garde que la partie du modèle qui est dans sa case ; le reste est porté par des
 * blocs invisibles (partie_geante) posés autour, chacun avec la forme du modèle dans sa case (calculée à la génération,
 * champ "parties" de blocks.json).
 */
public final class GiantBlocks {
    /** Bloc → échelle, rempli par {@link ContentItems}. */
    public static final Map<DeferredBlock<? extends Block>, Float> SCALES = new LinkedHashMap<>();

    /** Bloc invisible qui porte un morceau de la hitbox d'un bloc agrandi. */
    public static final DeferredBlock<GiantPartBlock> PART = PandoraMC.BLOCKS.register("partie_geante",
            () -> new GiantPartBlock(BlockBehaviour.Properties.of().strength(4f).sound(SoundType.METAL).noOcclusion()
                    .dynamicShape().noLootTable().pushReaction(PushReaction.BLOCK).isSuffocating((s, l, p) -> false)
                    .isViewBlocking((s, l, p) -> false)));

    private GiantBlocks() {}

    /** Charge la classe (et enregistre le bloc invisible) avant la fin des enregistrements. */
    static void init() {}

    static void add(DeferredBlock<? extends Block> block, float scale) {
        SCALES.put(block, scale);
    }

    /**
     * Les morceaux de hitbox d'un bloc agrandi, modèle tourné vers le nord : décalage de la case (en blocs) → formes
     * de cette case pour chaque direction (nord, est, sud, ouest), tournées autour du milieu de la case.
     */
    public static final class Parts {
        final List<int[]> offsets = new ArrayList<>();
        private final Map<Long, VoxelShape[]> shapes = new HashMap<>();

        static Parts fromJson(JsonArray list) {
            Parts p = new Parts();
            for (JsonElement e : list) {
                JsonObject o = e.getAsJsonObject();
                JsonArray off = o.getAsJsonArray("o");
                int[] d = {off.get(0).getAsInt(), off.get(1).getAsInt(), off.get(2).getAsInt()};
                if (Math.abs(d[0]) > GiantPartBlock.R || Math.abs(d[2]) > GiantPartBlock.R || d[1] < 0 || d[1] > GiantPartBlock.H) continue;
                JsonArray boxes = o.getAsJsonArray("boxes");
                double[][] b = new double[boxes.size()][6];
                for (int i = 0; i < boxes.size(); i++) {
                    JsonArray box = boxes.get(i).getAsJsonArray();
                    for (int k = 0; k < 6; k++) b[i][k] = box.get(k).getAsDouble();
                }
                p.offsets.add(d);
                p.shapes.put(key(d[0], d[1], d[2]), ContentBlock.rotatedShapes(b));
            }
            return p;
        }

        private static long key(int x, int y, int z) {
            return BlockPos.asLong(x, y, z);
        }

        /** Décalage (dx, dz) du modèle tourné vers le nord → dans le monde, pour la direction index (nord, est, sud, ouest). */
        public static int[] turn(int index, int x, int z) {
            return switch (index) {
                case 1 -> new int[] {-z, x};
                case 2 -> new int[] {-x, -z};
                case 3 -> new int[] {z, -x};
                default -> new int[] {x, z};
            };
        }

        /** Les cases occupées dans le monde (décalages depuis le bloc posé) pour la direction index. */
        public List<BlockPos> cells(int index) {
            List<BlockPos> out = new ArrayList<>();
            for (int[] d : offsets) {
                int[] t = turn(index, d[0], d[2]);
                out.add(new BlockPos(t[0], d[1], t[1]));
            }
            return out;
        }

        /** Forme de la case au décalage monde (dx, dy, dz) pour la direction index. */
        VoxelShape shape(int index, int dx, int dy, int dz) {
            int[] local = turn((4 - index) % 4, dx, dz);
            VoxelShape[] s = shapes.get(key(local[0], dy, local[1]));
            return s == null ? Shapes.empty() : s[index];
        }
    }
}
