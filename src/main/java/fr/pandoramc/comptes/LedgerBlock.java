package fr.pandoramc.comptes;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Livre de comptes ouvert : bloc décoratif dont l'écrit (les ventes du marchand, la page qui tourne) est dessiné à part. */
public class LedgerBlock extends ContentBlock implements EntityBlock {
    private final MapCodec<LedgerBlock> codec;

    public LedgerBlock(Properties properties, double[][] boxes, boolean flames, double steam) {
        super(properties, boxes, flames, steam);
        this.codec = simpleCodec(p -> new LedgerBlock(p, boxes, flames, steam));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    /** Clic droit : on lit le livre en grand (shift garde le comportement des autres blocs). */
    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, net.minecraft.world.level.Level level,
            BlockPos pos, net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (player.isShiftKeyDown()) return super.useWithoutItem(state, level, pos, player, hit);
        if (player instanceof net.minecraft.server.level.ServerPlayer sp && level.getBlockEntity(pos) instanceof LedgerBlockEntity ledger) {
            Ledgers.open(sp, ledger);
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LedgerBlockEntity(pos, state);
    }
}
