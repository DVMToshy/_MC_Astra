package fr.pandoramc.comptes;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Livre de comptes ouvert : bloc décoratif dont l'encre (lignes écrites, page qui tourne) est dessinée à part. */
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

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LedgerBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        // Un livre déjà commencé : quelques lignes au hasard sur la double page.
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof LedgerBlockEntity ledger) {
            ledger.setInitialLines(6 + level.random.nextInt(14));
        }
    }
}
