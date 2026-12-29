package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.tacz.guns.client.particle.BulletHoleParticle;

import fr.pandoramc.armes.Impacts;
import net.minecraft.client.multiplayer.ClientLevel;

/** Le trou de TaCZ ne garde que sa braise (2 secondes) : ImpactsClient dessine la suite. Sans TaCZ, ce fichier ne sert pas. */
@Pseudo
@Mixin(value = BulletHoleParticle.class, remap = false)
public abstract class TaczImpactMixin {
    @Inject(method = "getLifetimeFromConfig", at = @At("RETURN"), cancellable = true, remap = false)
    private void pandoramc$braise(ClientLevel level, CallbackInfoReturnable<Integer> ci) {
        if (Impacts.actif() && ci.getReturnValue() > 40) ci.setReturnValue(40);
    }
}
