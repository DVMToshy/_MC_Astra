package fr.pandoramc.trappe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Trappe de bunker encastrée dans le sol, sur 2 x 2 blocs. Cases 0 à 3 : le sol ; cases 4 à 7 : le couvercle levé, présentes
 * seulement quand elle est ouverte. La case 0 porte le {@link TrappeBlockEntity} et dessine tout. Le reste est dans {@link Trappes}.
 */
public class TrappeBlock extends Block implements EntityBlock {
    /** Là où regardait celui qui l'a posée : le côté des charnières. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    public static final IntegerProperty PARTIE = IntegerProperty.create("partie", 0, 7);
    /** La case de l'échelle. */
    private static final int ECHELLE = 2;
    private static final VoxelShape[] FORMES = new VoxelShape[4 * 2 * 8];

    public TrappeBlock(float durete) {
        super(BlockBehaviour.Properties.of().strength(durete, 1200F).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(OPEN, false).setValue(PARTIE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, PARTIE);
    }

    // ---------------------------------------------------------------- cases

    /** Où est cette case, depuis la case 0. */
    static BlockPos decalage(Direction facing, int partie) {
        int droite = partie & 1, arriere = partie < 4 ? partie >> 1 : 0, haut = partie < 4 ? 0 : 1 + (partie - 4 >> 1);
        return BlockPos.ZERO.relative(facing.getClockWise(), droite).relative(facing.getOpposite(), arriere).above(haut);
    }

    static BlockPos principale(BlockState state, BlockPos pos) {
        return pos.subtract(decalage(state.getValue(FACING), state.getValue(PARTIE)));
    }

    /** Boîte du modèle (pixels, charnières au nord) → boîte du monde depuis le coin de la case 0, en blocs. */
    static AABB tourne(Direction f, double x0, double y0, double z0, double x1, double y1, double z1) {
        double[] a = tourne(f, x0, z0), b = tourne(f, x1, z1);
        return new AABB(a[0], y0 / 16, a[1], b[0], y1 / 16, b[1]);
    }

    public static double[] tourne(Direction f, double x, double z) {
        Direction d = f.getClockWise(), r = f.getOpposite();
        return new double[] {(8 + (x - 8) * d.getStepX() + (z - 8) * r.getStepX()) / 16, (8 + (x - 8) * d.getStepZ() + (z - 8) * r.getStepZ()) / 16};
    }

    // ---------------------------------------------------------------- formes

    private static VoxelShape forme(BlockState s) {
        Direction f = s.getValue(FACING);
        int p = s.getValue(PARTIE), i = f.get2DDataValue() * 16 + (s.getValue(OPEN) ? 8 : 0) + p;
        VoxelShape v = FORMES[i];
        if (v != null) return v;
        double[][] boites = p >= 4 ? new double[][] {{2, 16, 0.5, 30, 42.5, 5}}
                : s.getValue(OPEN) ? new double[][] {{0, 0, 0, 32, 16, 3}, {0, 0, 29, 32, 16, 32}, {0, 0, 0, 3, 16, 32}, {29, 0, 0, 32, 16, 32}}
                : new double[][] {{0, 0, 0, 32, 16, 3}, {0, 0, 29, 32, 16, 32}, {0, 0, 0, 3, 16, 32}, {29, 0, 0, 32, 16, 32}, {0, 12, 0, 32, 16, 32}};
        AABB ici = new AABB(decalage(f, p));
        v = Shapes.empty();
        for (double[] b : boites) {
            AABB a = tourne(f, b[0], b[1], b[2], b[3], b[4], b[5]);
            if (a.intersects(ici)) v = Shapes.or(v, Shapes.create(a.intersect(ici).move(-ici.minX, -ici.minY, -ici.minZ)));
        }
        return FORMES[i] = v.optimize();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return forme(state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    /** Fermée, aucune lumière n'entre dans le bunker. */
    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(OPEN) ? 0 : 15;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(OPEN);
    }

    @Override
    public boolean isLadder(BlockState state, LevelReader level, BlockPos pos, LivingEntity entity) {
        return state.getValue(PARTIE) == ECHELLE;
    }

    // ---------------------------------------------------------------- clic, casse

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level.getBlockEntity(principale(state, pos)) instanceof TrappeBlockEntity be) Trappes.clic(sp, sp.serverLevel(), be);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Une case enlevée : toute la trappe s'en va. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState neuf, boolean pousse) {
        if (!state.is(neuf.getBlock()) && !level.isClientSide) {
            BlockPos p0 = principale(state, pos);
            BlockState sol = level.getBlockState(p0);
            // Le couvercle qui se referme rend ses cases : le sol est déjà passé à fermé.
            boolean referme = state.getValue(PARTIE) >= 4 && sol.is(this) && !sol.getValue(OPEN);
            if (!referme) for (int p = 0; p < 8; p++) {
                BlockPos q = p0.offset(decalage(state.getValue(FACING), p));
                BlockState s = level.getBlockState(q);
                if (!q.equals(pos) && s.is(this) && s.getValue(PARTIE) == p && s.getValue(FACING) == state.getValue(FACING)) level.setBlock(q, Blocks.AIR.defaultBlockState(), UPDATE_ALL);
            }
        }
        super.onRemove(state, level, pos, neuf, pousse);
    }

    // ---------------------------------------------------------------- bloc-entité

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PARTIE) == 0 ? new TrappeBlockEntity(pos, state) : null;
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return !level.isClientSide && type == Trappes.TYPE.get() ? (l, p, s, e) -> Trappes.tick((net.minecraft.server.level.ServerLevel) l, (TrappeBlockEntity) e) : null;
    }
}
