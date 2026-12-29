package fr.pandoramc.agriculture;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import fr.pandoramc.content.GiantPartBlock;
import fr.pandoramc.carburant.FuelSourceBlock;
import fr.pandoramc.eau.EauBlock;
import fr.pandoramc.generateur.GeneratorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Tuyau d'arrosage posé par les joueurs ({@code "tuyau": true} dans content/blocks). Il longe le sol, un mur ou un plafond et relie
 * les cuves à pompe aux rampes et aux asperseurs : l'eau ne passe que par là. Un tuyau n'a que deux bouts ; pour partager l'eau, il
 * faut un raccord ({@link Raccord}), qui s'ouvre de tous les côtés.
 * Le tuyau de carburant se pose pareil, mais relie les cuves de gazole aux générateurs ; il ne se branche jamais sur l'eau.
 */
public class TuyauBlock extends ContentBlock implements SimpleWaterloggedBlock, EntityBlock {
    /** Ses réglages, dans la page « arrosage » du F6. */
    public static final String FICHE = "tuyau_d_arrosage";
    /** Boulons desserrés : l'eau goutte (voir {@link FuiteBlockEntity} et {@link Serrage}). */
    public static final BooleanProperty FUITE = BooleanProperty.create("fuite");
    /** Côté du bloc contre lequel le tuyau est fixé. */
    public static final DirectionProperty SUPPORT = DirectionProperty.create("support");
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    /** Les deux bouts branchés, au plus : numéro dans {@link #BOUTS}. */
    public static final IntegerProperty LIENS = IntegerProperty.create("liens", 0, 21);
    /** Côtés branchés, un bit par direction : aucun, un seul, ou deux. */
    private static final int[] BOUTS = java.util.stream.IntStream.range(0, 64).filter(m -> Integer.bitCount(m) <= 2).toArray();
    /** Du support au milieu du tuyau, en pixels, et demi-épaisseur pour viser. */
    public static final double ECART = 2.25;
    private static final double RAYON = 1.8;
    /** Change à chaque tuyau ou matériel d'arrosage posé ou retiré : les machines refont alors leur branchement. */
    private static int version;

    /** Change à chaque fois que les branchements sont à refaire. */
    public static int version() {
        return version;
    }

    public static void change() {
        version++;
    }

    private final MapCodec<TuyauBlock> codec;
    /** Tuyau de carburant, et non d'eau. */
    private final boolean carburant;

    /** Un morceau droit, en pixels depuis le coin du bloc. */
    public record Segment(Vec3 de, Direction vers, double longueur) {
        public Vec3 fin() {
            return de.relative(vers, longueur);
        }
    }

    /** Plusieurs tuyaux s'y rejoignent. */
    public static final class Raccord extends TuyauBlock {
        private Raccord(Properties properties, double[][] boxes, boolean carburant) {
            super(properties, boxes, carburant);
        }
    }

    public static TuyauBlock creer(Properties properties, double[][] boxes, String id) {
        boolean carburant = id.endsWith("_de_carburant");
        return id.startsWith("raccord_") ? new Raccord(properties, boxes, carburant) : new TuyauBlock(properties, boxes, carburant);
    }

    private TuyauBlock(Properties properties, double[][] boxes, boolean carburant) {
        super(properties.noCollission().dynamicShape(), boxes);
        this.carburant = carburant;
        this.codec = simpleCodec(p -> new TuyauBlock(p, boxes, carburant));
        registerDefaultState(defaultBlockState().setValue(SUPPORT, Direction.DOWN).setValue(LIENS, 0).setValue(FUITE, false).setValue(WATERLOGGED, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SUPPORT, LIENS, FUITE, WATERLOGGED);
    }

    // ---- la pose ----

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext c) {
        Level level = c.getLevel();
        BlockPos p = c.getClickedPos();
        BlockState clique = level.getBlockState(p.relative(c.getClickedFace().getOpposite()));
        List<Direction> choix = new ArrayList<>();
        // Au bout d'un tuyau, on continue du même côté ; sinon contre la face cliquée.
        choix.add(clique.getBlock() instanceof TuyauBlock ? clique.getValue(SUPPORT) : c.getClickedFace().getOpposite());
        choix.addAll(List.of(Direction.DOWN, Direction.UP));
        for (Direction d : Direction.Plane.HORIZONTAL) choix.add(d);
        Direction support = choix.stream().filter(d -> porte(level, p.relative(d), d.getOpposite())).findFirst()
                .orElse(clique.getBlock() instanceof TuyauBlock ? clique.getValue(SUPPORT) : Direction.DOWN);
        BlockState s = defaultBlockState().setValue(FACING, c.getHorizontalDirection().getOpposite()).setValue(SUPPORT, support)
                .setValue(WATERLOGGED, level.getFluidState(p).getType() == Fluids.WATER);
        // Les bouts : d'abord ce qu'on a cliqué, puis tout droit, puis les autres côtés. Accroupi, seulement ce qu'on a cliqué.
        Direction d = c.getClickedFace().getOpposite();
        List<Direction> bouts = new ArrayList<>(List.of(d));
        if (!c.isSecondaryUseActive()) {
            bouts.add(d.getOpposite());
            for (Direction e : Direction.values()) if (!bouts.contains(e)) bouts.add(e);
        }
        for (Direction e : bouts) {
            BlockPos q = p.relative(e);
            BlockState v = level.getBlockState(q);
            if (libre(s) && (libre(v) && meme(s, v) || machine(level, q, carburant) != null)) s = lier(s, e, true);
        }
        if (meme(s, clique) && !libre(clique) && level.isClientSide && c.getPlayer() != null) {
            c.getPlayer().displayClientMessage(Component.literal("Ce tuyau a déjà ses deux bouts : mets un raccord dessus pour partager l’eau"), true);
        }
        return s;
    }

    /** Un raccord sur un tuyau dont les deux bouts sont pris : il prend sa place, et le tuyau revient au joueur. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (ArrosoirItem.est(stack, Serrage.CLE) && hand == InteractionHand.MAIN_HAND) {
            if (level.isClientSide) return ItemInteractionResult.CONSUME;
            if (fuit(state)) Serrage.commencer((ServerPlayer) player, pos);
            else player.displayClientMessage(Component.literal("Les boulons sont bien serrés"), true);
            return ItemInteractionResult.CONSUME;
        }
        if (libre(state) || !(stack.getItem() instanceof BlockItem b) || !(b.getBlock() instanceof Raccord r) || ((TuyauBlock) r).carburant != carburant) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (!player.mayBuild()) return ItemInteractionResult.FAIL;
        if (!level.isClientSide) {
            level.setBlock(pos, r.withPropertiesOf(state).setValue(LIENS, 0).setValue(FUITE, false), Block.UPDATE_ALL);
            level.playSound(null, pos, getSoundType(state, level, pos, player).getPlaceSound(), SoundSource.BLOCKS, 1, 0.9F);
            if (!player.hasInfiniteMaterials()) {
                stack.shrink(1);
                ItemStack rendu = new ItemStack(this);
                if (!player.addItem(rendu)) player.drop(rendu, false);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Un tuyau de carburant ? */
    public static boolean carburant(BlockState s) {
        return s.getBlock() instanceof TuyauBlock t && t.carburant;
    }

    /** Deux tuyaux qui transportent la même chose ? */
    private static boolean meme(BlockState a, BlockState b) {
        return a.getBlock() instanceof TuyauBlock t && b.getBlock() instanceof TuyauBlock u && t.carburant == u.carburant;
    }

    /** Ouvert de ce côté ? */
    private static boolean ouvert(BlockState s, Direction d) {
        return s.getBlock() instanceof Raccord || s.getBlock() instanceof TuyauBlock && (BOUTS[s.getValue(LIENS)] >> d.get3DDataValue() & 1) != 0;
    }

    /** Peut-on encore y brancher un tuyau ? */
    private static boolean libre(BlockState s) {
        return s.getBlock() instanceof Raccord || s.getBlock() instanceof TuyauBlock && Integer.bitCount(BOUTS[s.getValue(LIENS)]) < 2;
    }

    private static BlockState lier(BlockState s, Direction d, boolean oui) {
        if (s.getBlock() instanceof Raccord) return s;
        int bit = 1 << d.get3DDataValue(), m = BOUTS[s.getValue(LIENS)];
        return s.setValue(LIENS, java.util.Arrays.binarySearch(BOUTS, oui ? m | bit : m & ~bit));
    }

    /** Une machine vient d'être posée : les tuyaux voisins qui ont un bout libre s'y branchent. */
    public static void brancher(Level level, BlockPos machine) {
        for (BlockPos c : cases(level, machine)) for (Direction d : Direction.values()) {
            BlockPos q = c.relative(d);
            BlockState s = level.getBlockState(q);
            if (libre(s) && !ouvert(s, d.getOpposite()) && machine(level, c, carburant(s)) != null) level.setBlock(q, lier(s, d.getOpposite(), true), Block.UPDATE_ALL);
        }
    }

    private static boolean porte(Level level, BlockPos p, Direction face) {
        BlockState s = level.getBlockState(p);
        return !(s.getBlock() instanceof ContentBlock) && !(s.getBlock() instanceof GiantPartBlock) && s.isFaceSturdy(level, p, face);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState avant, boolean moving) {
        super.onPlace(state, level, pos, avant, moving);
        version++;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        super.onRemove(state, level, pos, now, moving);
        version++;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction d, BlockState voisin, LevelAccessor level, BlockPos pos, BlockPos autre) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        // Le voisin s'ouvre vers nous : on s'y branche s'il reste un bout ; il n'est plus là : ce bout se libère.
        boolean tuyau = meme(state, voisin) && ouvert(voisin, d.getOpposite());
        if (tuyau && !ouvert(state, d) && libre(state)) state = lier(state, d, true);
        else if (!tuyau && ouvert(state, d) && machine(level, autre, carburant) == null) state = lier(state, d, false);
        return super.updateShape(state, d, voisin, level, pos, autre);
    }

    // ---- les raccords ----

    /**
     * La cuve, la rampe, l'asperseur ou la machine à eau qui occupe cette case, ou null ;
     * pour le carburant, le générateur ou la cuve de gazole.
     */
    @Nullable
    private static BlockPos machine(BlockGetter level, BlockPos p, boolean carburant) {
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof GiantPartBlock) s = level.getBlockState(p = GiantPartBlock.main(s, p));
        if (carburant) return s.getBlock() instanceof GeneratorBlock || s.getBlock() instanceof FuelSourceBlock f && f.raccordable() ? p : null;
        return s.getBlock() instanceof EauBlock || s.getBlock() instanceof MaterielBlock m && m.materiel().prise() ? p : null;
    }

    /** Ce tuyau se raccorde-t-il de ce côté ? */
    public static boolean relie(BlockGetter level, BlockPos p, Direction d) {
        BlockState s = level.getBlockState(p);
        if (!ouvert(s, d)) return false;
        BlockPos q = p.relative(d);
        BlockState v = level.getBlockState(q);
        return meme(s, v) && ouvert(v, d.getOpposite()) || machine(level, q, carburant(s)) != null;
    }

    /** Le milieu du tuyau, en pixels. */
    public static Vec3 noeud(BlockState s) {
        return new Vec3(8, 8, 8).relative(s.getValue(SUPPORT), 8 - ECART);
    }

    /** {@code a} déplacé pour s'aligner sur {@code b}, sans bouger le long de {@code d}. */
    private static Vec3 aligne(Vec3 a, Vec3 b, Direction d) {
        return switch (d.getAxis()) {
            case X -> new Vec3(a.x, b.y, b.z);
            case Y -> new Vec3(b.x, a.y, b.z);
            case Z -> new Vec3(b.x, b.y, a.z);
        };
    }

    /** Ajoute les morceaux droits de {@code a} à {@code b}, un axe après l'autre. */
    static Vec3 trait(List<Segment> l, Vec3 a, Vec3 b) {
        for (Direction.Axis x : Direction.Axis.values()) {
            double n = b.get(x) - a.get(x);
            if (Math.abs(n) < 1.0E-3) continue;
            Segment s = new Segment(a, Direction.get(n > 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE, x), Math.abs(n));
            l.add(s);
            a = s.fin();
        }
        return a;
    }

    /** Les morceaux droits d'un côté, du milieu au bord ; le virage se fait du côté qui reste contre son support. */
    public static List<Segment> branche(BlockGetter level, BlockPos p, BlockState s, Direction d) {
        List<Segment> l = new ArrayList<>();
        Vec3 n = noeud(s), bord = n;
        BlockState v = level.getBlockState(p.relative(d));
        boolean tuyau = v.getBlock() instanceof TuyauBlock, ici = tuyau && s.getValue(SUPPORT).getAxis() == d.getAxis(),
                la = tuyau && v.getValue(SUPPORT).getAxis() == d.getAxis();
        if (ici) bord = trait(l, n, aligne(n, noeud(v), d));
        double reste = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 16 - bord.get(d.getAxis()) : bord.get(d.getAxis());
        bord = trait(l, bord, bord.relative(d, reste));
        if (tuyau && !ici && !la && d.getAxisDirection() == Direction.AxisDirection.POSITIVE) trait(l, bord, aligne(bord, noeud(v), d));
        return l;
    }

    /** Tous les morceaux droits du tuyau. Seul, c'est un bout droit devant le joueur. */
    public static List<Segment> segments(BlockGetter level, BlockPos p, BlockState s) {
        List<Segment> l = new ArrayList<>();
        for (Direction d : Direction.values()) if (relie(level, p, d)) l.addAll(branche(level, p, s, d));
        if (l.isEmpty()) for (Direction d : seul(s)) l.add(new Segment(noeud(s), d, 8));
        return l;
    }

    /** Les deux côtés d'un tuyau que rien ne prolonge. */
    public static Direction[] seul(BlockState s) {
        Direction d = s.getValue(FACING);
        if (d.getAxis() == s.getValue(SUPPORT).getAxis()) d = Direction.UP;
        return new Direction[] {d, d.getOpposite()};
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape f = Shapes.empty();
        for (Segment s : segments(level, pos, state)) {
            AABB b = new AABB(s.de, s.fin()).inflate(RAYON).intersect(new AABB(0, 0, 0, 16, 16, 16));
            f = Shapes.or(f, Block.box(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ));
        }
        return f;
    }

    // ---- les fuites ----

    public static boolean fuit(BlockState s) {
        return s.getBlock() instanceof TuyauBlock && s.getValue(FUITE);
    }

    /** Le collier d'un tuyau qui fuit : le sens du tuyau, et le côté dégagé où sort la vis. */
    public static Direction[] collier(BlockGetter level, BlockPos pos, BlockState s) {
        Direction libre = s.getValue(SUPPORT).getOpposite();
        List<Direction> departs = new ArrayList<>();
        for (Direction d : Direction.values()) if (relie(level, pos, d)) departs.add(branche(level, pos, s, d).get(0).vers());
        if (departs.isEmpty()) departs.addAll(List.of(seul(s)));
        // Le long d'un tuyau qui ne part pas du support si possible : la vis est alors à l'opposé du support.
        Direction x = departs.stream().filter(d -> d.getAxis() != libre.getAxis()).findFirst().orElse(departs.get(0)), haut = null;
        List<Direction> choix = new ArrayList<>(List.of(libre));
        choix.addAll(List.of(Direction.values()));
        for (Direction d : choix) {
            if (d.getAxis() == x.getAxis() || departs.contains(d)) continue;
            BlockPos q = pos.relative(d);
            if (haut == null) haut = d;
            if (d == libre.getOpposite() || level.getBlockState(q).isFaceSturdy(level, q, d.getOpposite())) continue;
            haut = d;
            break;
        }
        return new Direction[] {x, haut != null ? haut : x.getAxis() == libre.getAxis() ? Direction.NORTH : libre};
    }

    /** Desserre ou resserre ce tuyau. */
    static void fuite(ServerLevel level, BlockPos pos, boolean oui) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof TuyauBlock) || s.getValue(FUITE) == oui) return;
        level.setBlock(pos, s.setValue(FUITE, oui), Block.UPDATE_ALL);
        if (!(level.getBlockEntity(pos) instanceof FuiteBlockEntity f)) return;
        if (oui) f.couler();
        else f.secher();
    }

    /** Seul un tuyau qui fuit a une flaque ; elle reste le temps de sécher. */
    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(FUITE) ? new FuiteBlockEntity(pos, state) : null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != Agriculture.FUITE.get()) return null;
        BlockEntityTicker<FuiteBlockEntity> t = FuiteBlockEntity::serverTick;
        return (BlockEntityTicker<T>) t;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        super.animateTick(state, level, pos, random);
        if (!fuit(state)) return;
        // L'eau sort au pied de la vis et coule le long du tuyau, de moins en moins quand on la resserre.
        int serre = level.getBlockEntity(pos) instanceof FuiteBlockEntity f ? f.serre() : 0;
        if (random.nextInt(100) < serre) return;
        Vec3 n = noeud(state).relative(collier(level, pos, state)[1], 2.6).scale(1 / 16.0).add(Vec3.atLowerCornerOf(pos));
        for (int i = 0; i < 3; i++) {
            level.addParticle(ParticleTypes.FALLING_WATER, n.x + (random.nextDouble() - 0.5) * 0.36, n.y, n.z + (random.nextDouble() - 0.5) * 0.36, 0, 0, 0);
        }
        if (random.nextInt(3) == 0) level.playLocalSound(n.x, n.y, n.z, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, SoundSource.BLOCKS, 0.7F, 0.9F + random.nextFloat() * 0.3F, false);
    }

    // ---- l'eau ----

    /** Les cases d'une machine : son bloc, et le morceau du dessus si elle est haute ; toutes ses cases pour une machine à eau. */
    public static List<BlockPos> cases(BlockGetter level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof EauBlock || s.getBlock() instanceof FuelSourceBlock || s.getBlock() instanceof GeneratorBlock) return ((ContentBlock) s.getBlock()).cases(s, p);
        BlockState h = level.getBlockState(p.above());
        return h.getBlock() instanceof GiantPartBlock && GiantPartBlock.main(h, p.above()).equals(p) ? List.of(p, p.above()) : List.of(p);
    }

    /** Ce qui est au bout des tuyaux d'une machine : les cuves et les machines à eau, de la plus proche à la plus loin, et les tuyaux traversés. */
    record Reseau(List<BlockPos> cuves, List<BlockPos> eaux, List<BlockPos> tuyaux) {}

    /** Les machines à eau au bout des tuyaux de celle-ci. */
    public static List<BlockPos> eaux(Level level, BlockPos depart) {
        return reseau(level, depart, Materiel.CUVE_A_POMPE.v("longueur")).eaux();
    }

    /**
     * Suit les tuyaux depuis cette machine. L'eau traverse aussi les rampes et les
     * asperseurs, et passe d'une rampe à celle posée bout à bout. Les cases non chargées ne sont pas visitées.
     */
    static Reseau reseau(Level level, BlockPos depart, int max) {
        record Etape(BlockPos p, int loin) {}
        List<BlockPos> cuves = new ArrayList<>(), eaux = new ArrayList<>(), tuyaux = new ArrayList<>();
        Set<BlockPos> vus = new LinkedHashSet<>();
        ArrayDeque<Etape> file = new ArrayDeque<>();
        file.add(new Etape(depart, 0));
        vus.add(depart);
        while (!file.isEmpty()) {
            Etape e = file.poll();
            BlockState s = level.getBlockState(e.p);
            boolean tuyau = s.getBlock() instanceof TuyauBlock;
            if (tuyau) tuyaux.add(e.p);
            for (BlockPos c : tuyau ? List.of(e.p) : cases(level, e.p)) for (Direction d : Direction.values()) {
                BlockPos q = c.relative(d);
                if (!level.isLoaded(q) || tuyau && !relie(level, c, d)) continue;
                if (level.getBlockState(q).getBlock() instanceof TuyauBlock) {
                    if (!relie(level, q, d.getOpposite())) continue;
                    if (e.loin < max && vus.add(q)) file.add(new Etape(q, e.loin + 1));
                    continue;
                }
                BlockPos m = machine(level, q, false);
                if (m == null || vus.contains(m)) continue;
                BlockState t = level.getBlockState(m);
                if (t.getBlock() instanceof EauBlock) {
                    if (tuyau && vus.add(m)) eaux.add(m);
                    continue;
                }
                boolean boutABout = !tuyau && t.is(s.getBlock()) && t.getValue(FACING) == s.getValue(FACING) && d.getAxis() == s.getValue(FACING).getClockWise().getAxis()
                        && ((MaterielBlock) t.getBlock()).materiel() == Materiel.RAMPE_GOUTTEURS;
                if (!tuyau && !boutABout) continue;
                vus.add(m);
                if (((MaterielBlock) t.getBlock()).materiel() == Materiel.CUVE_A_POMPE) cuves.add(m);
                else file.add(new Etape(m, e.loin));
            }
        }
        return new Reseau(cuves, eaux, tuyaux);
    }

    // ---- le carburant ----

    /** Longueur maximale entre un générateur et une cuve de gazole, en tuyaux. */
    private static final int LONGUEUR_CARBURANT = 64;

    /** Les cuves de gazole reliées à ce générateur, de la plus proche à la plus loin. Le gazole passe aussi d'une cuve à la suivante. */
    public static List<BlockPos> cuvesDeGazole(Level level, BlockPos generateur) {
        record Etape(BlockPos p, int loin) {}
        List<BlockPos> cuves = new ArrayList<>();
        Set<BlockPos> vus = new LinkedHashSet<>(List.of(generateur));
        ArrayDeque<Etape> file = new ArrayDeque<>(List.of(new Etape(generateur, 0)));
        while (!file.isEmpty()) {
            Etape e = file.poll();
            boolean tuyau = level.getBlockState(e.p).getBlock() instanceof TuyauBlock;
            for (BlockPos c : tuyau ? List.of(e.p) : cases(level, e.p)) for (Direction d : Direction.values()) {
                BlockPos q = c.relative(d);
                if (!level.isLoaded(q)) continue;
                if (carburant(level.getBlockState(q))) {
                    if (relie(level, q, d.getOpposite()) && e.loin < LONGUEUR_CARBURANT && vus.add(q)) file.add(new Etape(q, e.loin + 1));
                } else if (tuyau && relie(level, c, d)) {
                    BlockPos m = machine(level, q, true);
                    if (m == null || !level.isLoaded(m) || !(level.getBlockState(m).getBlock() instanceof FuelSourceBlock) || !vus.add(m)) continue;
                    cuves.add(m);
                    file.add(new Etape(m, e.loin));
                }
            }
        }
        return cuves;
    }
}
