package fr.pandoramc.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Bloc de contenu plus haut qu'un bloc (casier...) : il occupe deux blocs, comme une porte.
 * Le bloc du haut (haut=true) dessine tout le modèle ; celui du bas ne dessine rien et redonne l'item quand on le casse.
 */
public class ContentTallBlock extends ContentBlock {
    public static final BooleanProperty HAUT = BooleanProperty.create("haut");

    private final VoxelShape[] shapesHaut;
    private final MapCodec<ContentTallBlock> codec;

    /** boxes = hitbox du bloc du bas, boxesHaut = celle du bloc du haut. */
    public ContentTallBlock(Properties properties, double[][] boxes, double[][] boxesHaut) {
        super(properties, boxes);
        this.shapesHaut = rotatedShapes(boxesHaut);
        this.codec = simpleCodec(p -> new ContentTallBlock(p, boxes, boxesHaut));
        registerDefaultState(defaultBlockState().setValue(HAUT, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(HAUT);
    }

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        if (pos.getY() >= level.getMaxBuildHeight() - 1 || !level.getBlockState(pos.above()).canBeReplaced(context)) return null;
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : state.setValue(HAUT, false);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        level.setBlock(pos.above(), state.setValue(HAUT, true), Block.UPDATE_ALL);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level,
                                     BlockPos pos, BlockPos neighborPos) {
        boolean haut = state.getValue(HAUT);
        // L'autre moitié a disparu : celle-ci disparaît aussi.
        if (direction == (haut ? Direction.DOWN : Direction.UP)
                && !(neighbor.is(this) && neighbor.getValue(HAUT) != haut)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        // En créatif, casser le haut ne doit pas faire tomber l'item du bas.
        if (!level.isClientSide && player.isCreative() && state.getValue(HAUT)) {
            BlockPos below = pos.below();
            BlockState other = level.getBlockState(below);
            if (other.is(this) && !other.getValue(HAUT)) {
                level.setBlock(below, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                level.levelEvent(player, 2001, below, Block.getId(other));
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(HAUT) ? shapesHaut[shapeIndex(state)] : super.getShape(state, level, pos, context);
    }
}
