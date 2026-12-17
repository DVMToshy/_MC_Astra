package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.personnage.client.PlayerSkins;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;

/** Le skin créé avec /creer personnage remplace celui du compte. */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void pandoramc$personnage(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin custom = PlayerSkins.apply(((AbstractClientPlayer) (Object) this).getUUID(), cir.getReturnValue());
        if (custom != null) cir.setReturnValue(custom);
    }
}
