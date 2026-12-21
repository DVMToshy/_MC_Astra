package fr.pandoramc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import fr.pandoramc.mob.Corps;
import net.minecraft.world.entity.LivingEntity;

/**
 * Mobs du système Mob qui gardent la mort de Minecraft (ils basculent sur le côté en 1 s) :
 * leur cadavre reste ensuite au sol le temps réglé, pour pouvoir le dépecer.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "tickDeath", at = @At("HEAD"), cancellable = true)
    private void pandoramc$corps(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (Corps.handles(self)) {
            Corps.tickDeath(self, 20);
            ci.cancel();
        }
    }
}
