package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.blessures.client.BlessuresClient;
import fr.pandoramc.personnage.client.PlayerSkins;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;

/** Le skin créé avec /creer personnage remplace celui du compte ; les blessures sont peintes dessus. */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void pandoramc$personnage(CallbackInfoReturnable<PlayerSkin> cir) {
        java.util.UUID id = ((AbstractClientPlayer) (Object) this).getUUID();
        PlayerSkin custom = PlayerSkins.apply(id, cir.getReturnValue());
        PlayerSkin marked = BlessuresClient.apply(id, custom != null ? custom : cir.getReturnValue());
        if (marked != null) cir.setReturnValue(marked);
        else if (custom != null) cir.setReturnValue(custom);
    }
}
