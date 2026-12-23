package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.blessures.client.Fievre;
import fr.pandoramc.mob.Corps;
import fr.pandoramc.mob.Morts;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;

/** Le voile rouge de la mort ne dure qu'un instant sur les mobs du mod (leur cadavre reste au sol) ; un joueur malade frissonne. */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
    @Inject(method = "getOverlayCoords", at = @At("HEAD"), cancellable = true)
    private static void pandoramc$corps(LivingEntity entity, float u, CallbackInfoReturnable<Integer> cir) {
        if (entity.deathTime > 10 && entity.hurtTime <= 0 && (Corps.handles(entity) || entity instanceof Morts.Cadavre)) {
            cir.setReturnValue(OverlayTexture.pack(OverlayTexture.u(u), OverlayTexture.v(false)));
        }
    }

    @Inject(method = "isShaking", at = @At("HEAD"), cancellable = true)
    private void pandoramc$fievre(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (Fievre.frissonne(entity)) cir.setReturnValue(true);
    }
}
