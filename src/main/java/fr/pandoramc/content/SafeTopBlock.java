package fr.pandoramc.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Moitié du haut, invisible, d'un coffre qui fait deux blocs de haut (armoire forte).
 * Le coffre (bloc du bas) dessine tout ; ce bloc donne seulement la hitbox du haut et renvoie les clics au coffre.
 */
public class SafeTopBlock extends Block {
    public SafeTopBlock(Properties properties) {
        super(properties);
    }

    private static BlockState below(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos.below());
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        BlockState under = below(level, pos);
        if (under.getBlock() instanceof ContentDoorBlock door && door.hasTop()) return door.topShape(under);
        return Shapes.empty();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level,
                                     BlockPos pos, BlockPos neighborPos) {
        // Le coffre du dessous a disparu (cassé) : ce bloc disparaît aussi.
        if (direction == Direction.DOWN && !(neighbor.getBlock() instanceof ContentDoorBlock door && door.hasTop())) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockPos down = pos.below();
        BlockState under = level.getBlockState(down);
        if (!(under.getBlock() instanceof ContentDoorBlock)) return InteractionResult.PASS;
        return under.useWithoutItem(level, player, hit.withPosition(down));
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        // Casser le haut casse le coffre (c'est lui qui redonne l'item et son contenu).
        BlockPos down = pos.below();
        if (!level.isClientSide && level.getBlockState(down).getBlock() instanceof ContentDoorBlock) {
            level.destroyBlock(down, !player.isCreative(), player);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        BlockState under = level.getBlockState(pos.below());
        return under.getBlock() instanceof ContentDoorBlock ? under.getBlock().getCloneItemStack(level, pos.below(), under) : ItemStack.EMPTY;
    }
}
