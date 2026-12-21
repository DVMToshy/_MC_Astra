package fr.pandoramc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.armes.CoupLent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;

/** Animation d'attaque plus longue pour les armes lourdes (hache d'incendie). */
@Mixin(LivingEntity.class)
public abstract class CoupLentMixin {
    @Inject(method = "getCurrentSwingDuration", at = @At("HEAD"), cancellable = true)
    private void pandoramc$duree(CallbackInfoReturnable<Integer> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.swingingArm != InteractionHand.MAIN_HAND) return;
        int duree = CoupLent.duree(self);
        if (duree > 0) cir.setReturnValue(duree);
    }

    @Inject(method = "swing(Lnet/minecraft/world/InteractionHand;Z)V", at = @At("HEAD"), cancellable = true)
    private void pandoramc$pasDeRelance(InteractionHand hand, boolean updateSelf, CallbackInfo ci) {
        if (CoupLent.enCours((LivingEntity) (Object) this, hand)) ci.cancel();
    }
}
