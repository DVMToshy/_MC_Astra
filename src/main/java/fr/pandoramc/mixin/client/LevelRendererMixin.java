package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.lumiere.client.LumiereClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Les blocs du monde reçoivent la lumière des lampes et torches portées. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I",
            at = @At("RETURN"), cancellable = true)
    private static void pandoramc$lumieres(BlockAndTintGetter level, BlockState state, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        // Sodium a sa propre copie du morceau de monde ; le reste, ce sont les décors dessinés dans un écran.
        if (!(level instanceof RenderChunkRegion) && !(level instanceof ClientLevel) && !level.getClass().getName().startsWith("net.caffeinemc.")) return;
        int avant = cir.getReturnValueI(), apres = LumiereClient.ajouter(avant, pos.getX(), pos.getY(), pos.getZ());
        if (apres != avant) cir.setReturnValue(apres);
    }
}
