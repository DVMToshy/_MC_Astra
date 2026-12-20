package fr.pandoramc.carburant;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentTallBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Cuve du dépôt de deux blocs de haut : même vanne et même réserve qu'une {@link FuelSourceBlock} sans trappe,
 * mais le bloc occupe aussi la case au-dessus (voir {@link ContentTallBlock}). La réserve est rangée sur le bloc du bas.
 */
public class TallFuelSourceBlock extends ContentTallBlock implements FuelSource {
    private final ResourceLocation outil;
    private final int reserve;
    private final double recharge;
    private final MapCodec<TallFuelSourceBlock> codec;

    public TallFuelSourceBlock(Properties properties, double[][] boxes, double[][] boxesHaut, ResourceLocation outil, int reserve, double recharge) {
        super(properties, boxes, boxesHaut);
        this.outil = outil;
        this.reserve = reserve;
        this.recharge = recharge;
        this.codec = simpleCodec(p -> new TallFuelSourceBlock(p, boxes, boxesHaut, outil, reserve, recharge));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public int reserveMax() {
        return reserve;
    }

    @Override
    public double recharge() {
        return recharge;
    }

    @Override
    public boolean hasHatch() {
        return false;
    }

    private static BlockPos base(BlockState state, BlockPos pos) {
        return state.getValue(HAUT) ? pos.below() : pos;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (outil == null || !outil.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) Pompage.start(sp, sl, base(state, pos), this);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            int l = Pompage.liters(sl, base(state, pos), this);
            sp.displayClientMessage(Component.literal("Réserve : " + l + "/" + reserve + " L"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof ServerLevel sl && !state.getValue(HAUT) && !now.is(this)) Pompage.forget(sl, pos);
        super.onRemove(state, level, pos, now, moving);
    }
}
