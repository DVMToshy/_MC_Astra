package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import fr.pandoramc.rendu.client.Flocons;
import fr.pandoramc.rendu.client.RenduClient;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.Level;

/** Neige choisie dans F6 › Ambiance : nos flocons à la place de la pluie, partout, et sans le bruit de la pluie. */
@Mixin(LevelRenderer.class)
public abstract class MeteoMixin {
    @Inject(method = "renderSnowAndRain", at = @At("HEAD"), cancellable = true)
    private void pandoramc$flocons(LightTexture lightTexture, float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        if (!pandoramc$neige()) return;
        Flocons.dessiner(lightTexture, partialTick, camX, camY, camZ);
        ci.cancel();
    }

    @Inject(method = "tickRain", at = @At("HEAD"), cancellable = true)
    private void pandoramc$silence(Camera camera, CallbackInfo ci) {
        if (pandoramc$neige()) ci.cancel();
    }

    private static boolean pandoramc$neige() {
        Level level = Minecraft.getInstance().level;
        return level != null && level.dimension() == Level.OVERWORLD && RenduClient.neige();
    }
}
