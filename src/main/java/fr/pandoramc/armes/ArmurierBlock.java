package fr.pandoramc.armes;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Établi d'armes : clic droit = atelier d'armurier (voir {@link Armurerie}). */
public class ArmurierBlock extends ContentBlock {
    private final MapCodec<ArmurierBlock> codec;

    public ArmurierBlock(Properties properties, double[][] boxes, boolean flames, double steam) {
        super(properties, boxes, flames, steam);
        this.codec = simpleCodec(p -> new ArmurierBlock(p, boxes, flames, steam));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) Armurerie.open(sp, pos.immutable());
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
