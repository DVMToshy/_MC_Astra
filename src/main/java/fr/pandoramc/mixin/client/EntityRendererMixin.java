package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.lumiere.client.LumiereClient;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;

/** Joueurs, mobs et objets au sol reçoivent la lumière des lampes et torches portées. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @Inject(method = "getPackedLightCoords", at = @At("RETURN"), cancellable = true)
    private void pandoramc$lumieres(Entity entity, float partialTick, CallbackInfoReturnable<Integer> cir) {
        int avant = cir.getReturnValueI(), apres = LumiereClient.entite(avant, entity, partialTick);
        if (apres != avant) cir.setReturnValue(apres);
    }
}
