package fr.pandoramc.content;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Un bloc décoratif créé sur la plateforme à partir d'un modèle Blockbench.
 * Il se tourne vers le joueur qui le pose ; sa forme (collisions, contour) suit le modèle, limitée à un bloc.
 *
 * Plus tard : certains de ces blocs deviendront interactifs (coffre de loot, établi...). Le type
 * d'interaction viendra de content/blocks/<id>.json ; ce bloc reste la base commune.
 */
public class ContentBlock extends HorizontalDirectionalBlock {
    private final VoxelShape[] shapes = new VoxelShape[4];   // nord, est, sud, ouest
    private final MapCodec<ContentBlock> codec;

    /** shape = x1, y1, z1, x2, y2, z2 en pixels (0 à 16), modèle tourné vers le nord. */
    public ContentBlock(Properties properties, double[] shape) {
        super(properties);
        this.codec = simpleCodec(p -> new ContentBlock(p, shape));
        double x1 = shape[0], y1 = shape[1], z1 = shape[2], x2 = shape[3], y2 = shape[4], z2 = shape[5];
        shapes[0] = Block.box(x1, y1, z1, x2, y2, z2);
        shapes[1] = Block.box(16 - z2, y1, x1, 16 - z1, y2, x2);
        shapes[2] = Block.box(16 - x2, y1, 16 - z2, 16 - x1, y2, 16 - z1);
        shapes[3] = Block.box(z1, y1, 16 - x2, z2, y2, 16 - x1);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case EAST -> shapes[1];
            case SOUTH -> shapes[2];
            case WEST -> shapes[3];
            default -> shapes[0];
        };
    }
}
