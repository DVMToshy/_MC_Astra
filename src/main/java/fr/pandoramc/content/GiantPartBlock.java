package fr.pandoramc.content;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Morceau invisible d'un bloc agrandi (draisine, cuve...) : il a la forme du modèle dans sa case,
 * renvoie les clics vers le bloc posé, et casser un morceau casse tout le bloc.
 * Son état garde où est le bloc posé : décalage monde DX - R, DY, DZ - R.
 */
public class GiantPartBlock extends Block {
    /** Portée sur les côtés (en blocs) et hauteur max (en blocs au-dessus du bloc posé). */
    public static final int R = 3, H = 3;
    public static final IntegerProperty DX = IntegerProperty.create("dx", 0, 2 * R);
    public static final IntegerProperty DY = IntegerProperty.create("dy", 0, H);
    public static final IntegerProperty DZ = IntegerProperty.create("dz", 0, 2 * R);
    public static final MapCodec<GiantPartBlock> CODEC = simpleCodec(GiantPartBlock::new);

    public GiantPartBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(DX, R).setValue(DY, 1).setValue(DZ, R));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(DX, DY, DZ);
    }

    /** L'état d'un morceau au décalage monde (dx, dy, dz) depuis le bloc posé. */
    public static BlockState at(int dx, int dy, int dz) {
        return GiantBlocks.PART.get().defaultBlockState().setValue(DX, dx + R).setValue(DY, dy).setValue(DZ, dz + R);
    }

    static int dx(BlockState s) { return s.getValue(DX) - R; }

    static int dz(BlockState s) { return s.getValue(DZ) - R; }

    public static BlockPos main(BlockState state, BlockPos pos) {
        return pos.offset(-dx(state), -state.getValue(DY), -dz(state));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        BlockState main = level.getBlockState(main(state, pos));
        if (main.getBlock() instanceof ContentBlock block && block.parts() != null) {
            return block.partShape(level, main(state, pos), main, dx(state), state.getValue(DY), dz(state), false);
        }
        // Morceau orphelin (bloc posé disparu) : un cube, pour pouvoir le casser.
        return Shapes.block();
    }

    /** Le bloc posé n'existe plus (modèle retiré du mod) : le morceau ne doit pas laisser un mur invisible. */
    private static boolean orphan(BlockState state, BlockGetter level, BlockPos pos) {
        return !(level.getBlockState(main(state, pos)).getBlock() instanceof ContentBlock block) || block.parts() == null;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        BlockPos m = main(state, pos);
        BlockState main = level.getBlockState(m);
        if (!(main.getBlock() instanceof ContentBlock block) || block.parts() == null) return Shapes.empty();
        return block.partShape(level, m, main, dx(state), state.getValue(DY), dz(state), true);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    /** Un morceau orphelin disparaît tout seul. */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.isLoaded(main(state, pos)) && orphan(state, level, pos)) level.removeBlock(pos, false);
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        BlockPos m = main(state, pos);
        BlockState main = level.getBlockState(m);
        if (!(main.getBlock() instanceof ContentBlock)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        return main.useItemOn(stack, level, player, hand, hit.withPosition(m));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockPos m = main(state, pos);
        BlockState main = level.getBlockState(m);
        if (!(main.getBlock() instanceof ContentBlock)) return InteractionResult.PASS;
        return main.useWithoutItem(level, player, hit.withPosition(m));
    }

    /** Barricade à pieux : ses morceaux piquent aussi. */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.Entity entity) {
        BlockPos m = main(state, pos);
        BlockState main = level.getBlockState(m);
        if (main.getBlock() instanceof ContentBlock block && block.parts() != null) {
            block.prick(main, level, m, pos, getShape(state, level, pos, CollisionContext.empty()), entity);
        }
        super.entityInside(state, level, pos, entity);
    }

    /** Générateur : aussi long à casser par un morceau que par son bloc (châssis renforcé). */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        BlockPos m = main(state, pos);
        BlockState main = level.getBlockState(m);
        return main.getBlock() instanceof fr.pandoramc.generateur.GeneratorBlock ? main.getDestroyProgress(player, level, m) : super.getDestroyProgress(state, player, level, pos);
    }

    /** Casser un morceau casse le bloc posé (qui enlève ensuite tous ses morceaux). */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        BlockPos m = main(state, pos);
        if (!level.isClientSide && level.getBlockState(m).getBlock() instanceof ContentBlock) {
            level.destroyBlock(m, !player.isCreative(), player);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    /** Pioche / bloc du milieu (clic molette) : l'item du bloc posé. */
    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        BlockPos m = main(state, pos);
        BlockState main = level.getBlockState(m);
        return main.getBlock() instanceof ContentBlock ? main.getCloneItemStack(target, level, m, player) : ItemStack.EMPTY;
    }
}
