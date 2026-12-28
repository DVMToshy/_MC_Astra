package fr.pandoramc.carte.client;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carte.Carte;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.WorldTypeEntry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Dans l'écran « Créer un monde » : la carte du comté de Harlan est choisie d'avance, quel que soit le mode de jeu. */
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT)
public final class ChoixCarte {
    private ChoixCarte() {}

    /** Appelé une fois, à l'ouverture de l'écran pour un monde neuf. Le joueur peut toujours changer dans l'onglet Monde. */
    public static void preparer(CreateWorldScreen ecran) {
        WorldCreationUiState choix = ecran.getUiState();
        if (!est(choix.getWorldType(), WorldPresets.NORMAL)) return;
        choix.getNormalPresetList().stream().filter(t -> est(t, Carte.TYPE)).findFirst().ifPresent(choix::setWorldType);
    }

    private static boolean est(WorldTypeEntry type, ResourceKey<WorldPreset> cle) {
        return type.preset() != null && type.preset().is(cle);
    }

    @SubscribeEvent
    static void rappel(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof CreateWorldScreen ecran) || !est(ecran.getUiState().getWorldType(), Carte.TYPE)) return;
        event.getGuiGraphics().drawCenteredString(Minecraft.getInstance().font,
                Component.translatable("pandoramc.carte.rappel"), ecran.width / 2, ecran.height - 48, 0xFFE0A060);
    }
}
