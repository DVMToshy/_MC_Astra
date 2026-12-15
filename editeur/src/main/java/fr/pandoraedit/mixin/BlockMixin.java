package fr.pandoraedit.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoraedit.Offsets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Minecraft ne dessine pas les faces collées à un bloc plein. Un bloc décalé (ou son voisin) n'est plus
 * vraiment collé : on dessine toutes ses faces pour éviter les trous.
 */
@Mixin(Block.class)
public abstract class BlockMixin {
    @Inject(method = "shouldRenderFace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/core/BlockPos;)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private static void pandoraedit$renderFace(BlockState state, BlockGetter level, BlockPos self, Direction face, BlockPos neighbor,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (Offsets.offset(level, self, state) != null || Offsets.isMoved(level, neighbor)) cir.setReturnValue(true);
    }
}
