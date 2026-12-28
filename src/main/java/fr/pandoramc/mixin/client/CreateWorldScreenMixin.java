package fr.pandoramc.mixin.client;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.serialization.Lifecycle;

import fr.pandoramc.carte.Carte;
import fr.pandoramc.carte.client.CarteScreen;
import fr.pandoramc.carte.client.ChoixCarte;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.server.RegistryLayer;
import net.minecraft.world.level.storage.PrimaryLevelData;

/** Un nouveau monde en survie est la carte du comté de Harlan : elle est installée juste avant la création du monde. */
@Mixin(CreateWorldScreen.class)
public abstract class CreateWorldScreenMixin {
    @Shadow
    @Final
    WorldCreationUiState uiState;

    @Unique
    private boolean pandoramc$installee;

    @Shadow
    private void createNewWorld(PrimaryLevelData.SpecialWorldProperty sorte, LayeredRegistryAccess<RegistryLayer> registres, Lifecycle stabilite) {
        throw new AssertionError();
    }

    @ModifyArg(method = "openFresh", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setScreen(Lnet/minecraft/client/gui/screens/Screen;)V"))
    private static Screen pandoramc$choisirCarte(Screen ecran) {
        if (ecran instanceof CreateWorldScreen creation) ChoixCarte.preparer(creation);
        return ecran;
    }

    @Inject(method = "createNewWorld", at = @At("HEAD"), cancellable = true)
    private void pandoramc$installerCarte(PrimaryLevelData.SpecialWorldProperty sorte, LayeredRegistryAccess<RegistryLayer> registres, Lifecycle stabilite, CallbackInfo ci) {
        if (pandoramc$installee || !Carte.estHarlan(uiState.getSettings().selectedDimensions().overworld())) return;
        ci.cancel();
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new CarteScreen((Screen) (Object) this, mc.getLevelSource().getBaseDir().resolve(uiState.getTargetFolder()), () -> {
            pandoramc$installee = true;
            createNewWorld(sorte, registres, stabilite);
        }));
    }
}
