package fr.pandoramc.epave;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.content.GiantBlocks;
import fr.pandoramc.content.GiantPartBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Épave de véhicule : clic droit sur le capot, le coffre ou une portière = cette pièce s'ouvre ou se ferme.
 * L'état de chaque pièce est dans {@link EpaveBlockEntity} (un bit par pièce) ; une épave sans bloc-entité (posée avant
 * cette version) est toute fermée. Une pièce ouverte se clique mais ne gêne pas le passage.
 */
public class EpaveBlock extends ContentBlock implements EntityBlock {
    /** Une pièce qui s'ouvre. pivot : charnière, en pixels du modèle (pas agrandi). main : s'ouvre au clic. */
    public record Ouvrant(int bit, String nom, ResourceLocation modele, char axe, float angle, float[] pivot, boolean porte, boolean main,
                          Map<Long, double[][]> ferme, Map<Long, double[][]> ouvert) {
        Map<Long, double[][]> boites(boolean estOuvert) {
            return estOuvert ? ouvert : ferme;
        }
    }

    private record Cle(int index, int masque, long cas, boolean collision) {}

    /** Durée de l'animation, en ticks. */
    public static final int DUREE = 10;
    /** Un clic sur la caisse compte pour la pièce fermée la plus proche, jusqu'à cette distance (pixels). */
    private static final double PROCHE = 5.6;

    private final List<Ouvrant> ouvrants;
    private final Map<Long, double[][]> caisse;
    /** Pièces qui touchent chaque case, ouvertes ou fermées. */
    private final Map<Long, Integer> pieces = new HashMap<>();
    private final Map<Cle, VoxelShape> formes = new ConcurrentHashMap<>();

    private EpaveBlock(Properties props, double[][] boxes, Map<Long, double[][]> caisse, List<Ouvrant> ouvrants) {
        super(props.dynamicShape(), boxes);
        this.caisse = caisse;
        this.ouvrants = List.copyOf(ouvrants);
        for (Ouvrant o : ouvrants) {
            for (long c : o.ferme.keySet()) pieces.merge(c, 1 << o.bit, (a, b) -> a | b);
            for (long c : o.ouvert.keySet()) pieces.merge(c, 1 << o.bit, (a, b) -> a | b);
        }
    }

    public static EpaveBlock fromJson(Properties props, double[][] boxes, JsonObject json) {
        String id = json.get("id").getAsString();
        List<Ouvrant> liste = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("ouvrants").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            JsonArray p = o.getAsJsonArray("pivot");
            liste.add(new Ouvrant(liste.size(), e.getKey(), ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/mobile/" + id + "_" + e.getKey()),
                    o.get("axe").getAsString().charAt(0), o.get("angle").getAsFloat(),
                    new float[] {p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()},
                    o.get("son").getAsString().equals("porte"), o.get("main").getAsBoolean(),
                    cases(o.getAsJsonArray("ferme")), cases(o.getAsJsonArray("ouvert"))));
        }
        return new EpaveBlock(props, boxes, cases(json.getAsJsonArray("caisse")), liste);
    }

    /** Case du modèle tourné vers le nord → boîtes en pixels de cette case. */
    private static Map<Long, double[][]> cases(JsonArray liste) {
        Map<Long, double[][]> out = new HashMap<>();
        for (JsonElement e : liste) {
            JsonArray o = e.getAsJsonObject().getAsJsonArray("o"), l = e.getAsJsonObject().getAsJsonArray("boxes");
            double[][] b = new double[l.size()][6];
            for (int i = 0; i < b.length; i++) for (int k = 0; k < 6; k++) b[i][k] = l.get(i).getAsJsonArray().get(k).getAsDouble();
            out.put(BlockPos.asLong(o.get(0).getAsInt(), o.get(1).getAsInt(), o.get(2).getAsInt()), b);
        }
        return out;
    }

    public List<Ouvrant> ouvrants() {
        return ouvrants;
    }

    /** Quarts de tour du modèle (nord 0, est 1, sud 2, ouest 3). */
    public static int quarts(BlockState state) {
        return shapeIndex(state);
    }

    private static int masque(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof EpaveBlockEntity e ? e.masque() : 0;
    }

    // ---------------------------------------------------------------- formes

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return partShape(level, pos, state, 0, 0, 0, false);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return partShape(level, pos, state, 0, 0, 0, true);
    }

    @Override
    protected VoxelShape partShape(BlockGetter level, BlockPos pos, BlockState state, int dx, int dy, int dz, boolean collision) {
        int index = shapeIndex(state);
        int[] l = GiantBlocks.Parts.turn((4 - index) % 4, dx, dz);
        long cas = BlockPos.asLong(l[0], dy, l[1]);
        int masque = masque(level, pos) & pieces.getOrDefault(cas, 0);
        return formes.computeIfAbsent(new Cle(index, masque, cas, collision && masque != 0), this::forme);
    }

    private VoxelShape forme(Cle c) {
        List<double[]> b = new ArrayList<>(List.of(caisse.getOrDefault(c.cas, new double[0][])));
        for (Ouvrant o : ouvrants) {
            boolean ouvert = (c.masque >> o.bit & 1) != 0;
            if (!ouvert || !c.collision) b.addAll(List.of(o.boites(ouvert).getOrDefault(c.cas, new double[0][])));
        }
        return b.isEmpty() ? Shapes.empty() : union(b, 0, b.size(), c.index).optimize();
    }

    /** Assemble les boîtes deux par deux : bien plus rapide que de les ajouter une à une. */
    private static VoxelShape union(List<double[]> l, int de, int a, int index) {
        if (a - de > 1) {
            int m = (de + a) / 2;
            return Shapes.joinUnoptimized(union(l, de, m, index), union(l, m, a, index), BooleanOp.OR);
        }
        double[] b = l.get(de);
        return Shapes.create(new AABB(turned(index, b[0], b[1], b[2]), turned(index, b[3], b[4], b[5])));
    }

    /** Cases (décalages monde) que peuvent toucher la caisse et les pièces, ouvertes ou fermées. */
    @Override
    protected List<BlockPos> partCells(BlockState state) {
        Set<BlockPos> out = new HashSet<>(super.partCells(state));
        for (long c : pieces.keySet()) out.add(monde(state, c));
        out.remove(BlockPos.ZERO);
        return List.copyOf(out);
    }

    private static BlockPos monde(BlockState state, long cas) {
        int[] t = GiantBlocks.Parts.turn(shapeIndex(state), BlockPos.getX(cas), BlockPos.getZ(cas));
        return new BlockPos(t[0], BlockPos.getY(cas), t[1]);
    }

    /** Pose les morceaux dont les pièces ouvertes ont besoin (cases vides seulement), enlève ceux qui ne servent plus. */
    private void morceaux(Level level, BlockPos pos, BlockState state, int masque) {
        Set<BlockPos> fixes = new HashSet<>(super.partCells(state));
        fixes.add(BlockPos.ZERO);
        Set<BlockPos> utiles = new HashSet<>();
        for (Ouvrant o : ouvrants) if ((masque >> o.bit & 1) != 0) for (long c : o.ouvert.keySet()) utiles.add(monde(state, c));
        for (BlockPos d : partCells(state)) {
            if (fixes.contains(d)) continue;
            BlockPos p = pos.offset(d);
            if (!level.isLoaded(p) || level.isOutsideBuildHeight(p)) continue;
            BlockState s = level.getBlockState(p);
            if (utiles.contains(d)) {
                if (s.isAir()) level.setBlock(p, GiantPartBlock.at(d.getX(), d.getY(), d.getZ()), Block.UPDATE_ALL);
            } else if (s.getBlock() instanceof GiantPartBlock && GiantPartBlock.main(s, p).equals(pos)) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    // ---------------------------------------------------------------- clic droit

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        Ouvrant o = visee(state, pos, masque(level, pos), player.getEyePosition(), hit.getLocation());
        if (o == null) return super.useWithoutItem(state, level, pos, player, hit);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof EpaveBlockEntity e && !e.bouge(o)) {
            changer(level, pos, state, e, o, !e.ouvert(o));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /**
     * Ouvre ou ferme une pièce par son nom ("trappe" : trappe à essence, que le clic n'ouvre pas), côté serveur.
     * pos : le bloc posé (voir {@link GiantPartBlock#main}). false si ce n'est pas une épave qui a cette pièce.
     */
    public static boolean ouvrir(Level level, BlockPos pos, String nom, boolean ouvrir) {
        BlockState state = level.getBlockState(pos);
        if (level.isClientSide || !(state.getBlock() instanceof EpaveBlock b) || !(level.getBlockEntity(pos) instanceof EpaveBlockEntity e)) return false;
        for (Ouvrant o : b.ouvrants) {
            if (!o.nom.equals(nom)) continue;
            if (e.ouvert(o) != ouvrir) b.changer(level, pos, state, e, o, ouvrir);
            return true;
        }
        return false;
    }

    private void changer(Level level, BlockPos pos, BlockState state, EpaveBlockEntity e, Ouvrant o, boolean ouvrir) {
        e.changer(o, ouvrir);
        morceaux(level, pos, state, e.masque());
        SoundEvent son = o.porte ? ouvrir ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE
                : ouvrir ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE;
        Vec3 c = turned(shapeIndex(state), 8, 0, 8);
        double[] p = centre(o);
        if (p != null) c = turned(shapeIndex(state), p[0], p[1], p[2]);
        float ton = (o.main ? o.porte ? 0.8F : 0.65F : 1.7F) + level.random.nextFloat() * 0.1F;
        level.playSound(null, pos.getX() + c.x, pos.getY() + c.y, pos.getZ() + c.z, son, SoundSource.BLOCKS, o.main ? 1F : 0.4F, ton);
    }

    /** Milieu de la pièce fermée (pixels). */
    @Nullable
    private static double[] centre(Ouvrant o) {
        double[] a = null;
        for (AABB b : boites(o.ferme)) {
            if (a == null) a = new double[] {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ};
            a[0] = Math.min(a[0], b.minX); a[1] = Math.min(a[1], b.minY); a[2] = Math.min(a[2], b.minZ);
            a[3] = Math.max(a[3], b.maxX); a[4] = Math.max(a[4], b.maxY); a[5] = Math.max(a[5], b.maxZ);
        }
        return a == null ? null : new double[] {(a[0] + a[3]) / 2, (a[1] + a[4]) / 2, (a[2] + a[5]) / 2};
    }

    /** Toutes les boîtes d'une pièce, en pixels depuis le coin du bloc posé (modèle tourné vers le nord). */
    private static List<AABB> boites(Map<Long, double[][]> cases) {
        List<AABB> out = new ArrayList<>();
        cases.forEach((c, l) -> {
            int x = BlockPos.getX(c) * 16, y = BlockPos.getY(c) * 16, z = BlockPos.getZ(c) * 16;
            for (double[] b : l) out.add(new AABB(b[0] + x, b[1] + y, b[2] + z, b[3] + x, b[4] + y, b[5] + z));
        });
        return out;
    }

    /** Point du monde → pixels du modèle tourné vers le nord (inverse de {@link #turned}). */
    private static Vec3 modele(BlockState state, BlockPos pos, Vec3 p) {
        double x = (p.x - pos.getX()) * 16, y = (p.y - pos.getY()) * 16, z = (p.z - pos.getZ()) * 16;
        return switch (shapeIndex(state)) {
            case 1 -> new Vec3(z, y, 16 - x);
            case 2 -> new Vec3(16 - x, y, 16 - z);
            case 3 -> new Vec3(16 - z, y, x);
            default -> new Vec3(x, y, z);
        };
    }

    /** La pièce visée : celle qu'on touche, sinon la pièce ouverte dont on vise l'ouverture, sinon la pièce fermée juste à côté. */
    @Nullable
    private Ouvrant visee(BlockState state, BlockPos pos, int masque, Vec3 oeil, Vec3 touche) {
        Vec3 a = modele(state, pos, oeil), b = modele(state, pos, touche);
        Ouvrant touchee = null, traversee = null, voisine = null;
        double dt = 0.6, dr = Double.MAX_VALUE, dv = PROCHE;
        for (Ouvrant o : ouvrants) {
            if (!o.main) continue;
            boolean ouvert = (masque >> o.bit & 1) != 0;
            for (AABB c : boites(o.boites(ouvert))) {
                double d = Math.sqrt(c.distanceToSqr(b));
                if (d < dt) { dt = d; touchee = o; }
                if (!ouvert && d < dv) { dv = d; voisine = o; }
            }
            if (ouvert) for (AABB c : boites(o.ferme)) {
                Vec3 q = c.clip(a, b).orElse(null);
                if (q != null && q.distanceTo(a) < dr) { dr = q.distanceTo(a); traversee = o; }
            }
        }
        return touchee != null ? touchee : traversee != null ? traversee : voisine;
    }

    // ---------------------------------------------------------------- bloc-entité

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EpaveBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide && type == Epaves.TYPE.get() ? (l, p, s, e) -> ((EpaveBlockEntity) e).tickClient() : null;
    }
}
