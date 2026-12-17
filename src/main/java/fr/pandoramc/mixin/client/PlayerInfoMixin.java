package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.personnage.client.PlayerSkins;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.PlayerSkin;

/** Tête du personnage créé dans la liste des joueurs (Tab). */
@Mixin(PlayerInfo.class)
public abstract class PlayerInfoMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void pandoramc$personnage(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin custom = PlayerSkins.apply(((PlayerInfo) (Object) this).getProfile().getId(), cir.getReturnValue());
        if (custom != null) cir.setReturnValue(custom);
    }
}
