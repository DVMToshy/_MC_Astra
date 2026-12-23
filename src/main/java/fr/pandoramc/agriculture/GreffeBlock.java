package fr.pandoramc.agriculture;

import com.mojang.serialization.MapCodec;
import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Table de greffe : on y pose des semences et un morceau de plante, on opère au scalpel, elle finit seule sur le générateur. */
public class GreffeBlock extends ContentBlock implements EntityBlock {
    private final MapCodec<GreffeBlock> codec;

    public GreffeBlock(Properties properties, double[][] boxes) {
        super(properties, boxes);
        this.codec = simpleCodec(p -> new GreffeBlock(p, boxes));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GreffeBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != Agriculture.GREFFE.get()) return null;
        BlockEntityTicker<GreffeBlockEntity> t = GreffeBlockEntity::serverTick;
        return (BlockEntityTicker<T>) t;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        boolean utile = stack.isEmpty() || GreffeBlockEntity.outil(stack) || Plante.deSemence(stack) != null || Trait.deDonneur(stack) != null;
        if (hand != InteractionHand.MAIN_HAND || !utile || !(level.getBlockEntity(pos) instanceof GreffeBlockEntity be)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (player instanceof ServerPlayer p) be.clic(p, stack);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!state.is(now.getBlock()) && !level.isClientSide && level.getBlockEntity(pos) instanceof GreffeBlockEntity be) be.vider();
        super.onRemove(state, level, pos, now, moving);
    }
}
