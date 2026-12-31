package fr.pandoramc.casino;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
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
import org.jetbrains.annotations.Nullable;

/** Table de casino (champ "casino" des blocs) : clic droit pour jouer, ou pour tenir la table depuis l'arrière ; avec la clé, ses réglages. */
public class CasinoBlock extends ContentBlock implements EntityBlock {
    private final MapCodec<CasinoBlock> codec;
    public final Jeu jeu;

    public CasinoBlock(Properties properties, double[][] boxes, Jeu jeu) {
        super(properties, boxes);
        this.jeu = jeu;
        this.codec = simpleCodec(p -> new CasinoBlock(p, boxes, jeu));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!Casino.estCle(stack)) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof CasinoBlockEntity be) {
            if (be.ouvreAvec(sp, stack)) Casino.reglages(sp, be);
            else be.avis(sp, "Cette table s'ouvre avec une autre clé");
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown()) return super.useWithoutItem(state, level, pos, player, hit);
        if (player instanceof ServerPlayer sp && !sp.isSpectator() && level.getBlockEntity(pos) instanceof CasinoBlockEntity be) {
            be.approcher(sp);
            Casino.ouvrir(sp, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!level.isClientSide && !state.is(now.getBlock()) && level.getBlockEntity(pos) instanceof CasinoBlockEntity be) be.casser();
        super.onRemove(state, level, pos, now, moving);
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CasinoBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || type != Casino.TYPE.get() ? null : (l, p, s, be) -> ((CasinoBlockEntity) be).tick();
    }
}
