package fr.pandoramc.carte.client;

import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carte.Carte;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.WorldTypeEntry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Dans l'écran « Créer un monde » : la carte du comté de Harlan en survie, le monde habituel en créatif. */
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT)
public final class ChoixCarte {
    private ChoixCarte() {}

    /** Appelé une fois, à l'ouverture de l'écran pour un monde neuf. Le joueur peut toujours changer dans l'onglet Monde. */
    public static void preparer(CreateWorldScreen ecran) {
        WorldCreationUiState choix = ecran.getUiState();
        boolean[] creatif = { choix.getGameMode() == SelectedGameMode.CREATIVE };
        if (!creatif[0]) remplacer(choix, WorldPresets.NORMAL, Carte.TYPE);
        choix.addListener(c -> {
            boolean maintenant = c.getGameMode() == SelectedGameMode.CREATIVE;
            if (maintenant == creatif[0] || c.isDebug()) return;
            creatif[0] = maintenant;
            if (maintenant) remplacer(c, Carte.TYPE, WorldPresets.NORMAL);
            else remplacer(c, WorldPresets.NORMAL, Carte.TYPE);
        });
    }

    private static void remplacer(WorldCreationUiState choix, ResourceKey<WorldPreset> de, ResourceKey<WorldPreset> vers) {
        if (!est(choix.getWorldType(), de)) return;
        List<WorldTypeEntry> types = choix.getNormalPresetList();
        types.stream().filter(t -> est(t, vers)).findFirst().ifPresent(choix::setWorldType);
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
