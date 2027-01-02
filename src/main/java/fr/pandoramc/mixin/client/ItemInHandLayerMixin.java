package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.armes.client.MontageClient;
import fr.pandoramc.armes.client.PortClient;
import fr.pandoramc.armes.client.UsinageClient;
import fr.pandoramc.atelier.client.AtelierClient;
import fr.pandoramc.blessures.client.SoinsAnimations;
import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.mob.Morts;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** L'objet tenu n'est pas dessiné pendant le montage d'une arme, à la machine à composants, à une table de craft, l'œil dans l'appareil photo, ni quand on soigne le bras qui le tient, ni par un PNJ mort ou un joueur dans le coma. */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandLayerMixin {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void pandoramc$montage(PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity, float limbSwing,
                                   float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (MontageClient.active(entity) || UsinageClient.active(entity) || AtelierClient.active(entity) || SoinsAnimations.changeMain(entity)
                || fr.pandoramc.mob.client.DepeceurClient.active(entity) || fr.pandoramc.flore.client.CueilleurClient.active(entity) || fr.pandoramc.trappe.client.TrappeGeste.active(entity) || fr.pandoramc.mob.client.PortageClient.porte(entity)
                || fr.pandoramc.polaroid.client.PolaroidRendu.vise(entity)
                || entity instanceof Morts.Cadavre && entity.deathTime > 0 || ComaClient.couche(entity)) ci.cancel();
    }

    /** L'arme qu'on sort ou qu'on range est dessinée par PortClient, entre la main et son étui. */
    @ModifyExpressionValue(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getMainHandItem()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack pandoramc$geste(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, LivingEntity entity) {
        return PortClient.mainOccupee(entity) || fr.pandoramc.armes.Arc.deuxMains(entity)
                || fr.pandoramc.armes.Arbalete.deuxMains(entity)
                || fr.pandoramc.armes.client.JavelotRendu.tient(entity) || fr.pandoramc.peche.client.PecheRendu.tient(entity) || fr.pandoramc.peche.client.NasseRendu.hisse(entity)
                || fr.pandoramc.armes.client.MeleeRendu.tient(entity) ? ItemStack.EMPTY : stack;
    }
}
