package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.mob.client.TraineClient;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;

/** Un joueur dans le coma s'écroule, reste couché, puis se relève ; un joueur traîné par un fossoyeur est couché sur le dos ; sous une marée de rats, il est renversé sur le dos. */
@Mixin(PlayerRenderer.class)
public abstract class PlayerRendererMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void pandoramc$coma(AbstractClientPlayer player, PoseStack stack, float bob, float yBodyRot, float partial, float scale, CallbackInfo ci) {
        if (ComaClient.placer(player, stack, partial) || TraineClient.placer(player, stack, partial)
                || fr.pandoramc.mob.client.MareeClient.placer(player, stack, yBodyRot, partial)) ci.cancel();
    }
}
