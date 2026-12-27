package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.renderer.other.HumanoidOffhandRender;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** TaCZ dessine déjà certaines armes sur le corps, mais seulement chez leur porteur : pour les joueurs, PortClient s'en charge. Sans TaCZ, ce fichier ne sert pas. */
@Pseudo
@Mixin(value = HumanoidOffhandRender.class, remap = false)
public abstract class TaczPortMixin {
    @Inject(method = "renderGun", at = @At("HEAD"), cancellable = true, remap = false)
    private static void pandoramc$port(LivingEntity entity, PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (entity instanceof Player) ci.cancel();
    }
}
