package fr.pandoramc;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

import fr.pandoramc.station.StationRegistry;
import fr.pandoramc.station.client.StationEditScreen;
import fr.pandoramc.station.client.StationScreen;

/**
 * Code uniquement côté client (affichage, menus...). Cette classe n'est jamais chargée sur un serveur dédié.
 */
@Mod(value = PandoraMC.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT)
public class PandoraMCClient {
    public PandoraMCClient(ModContainer container, IEventBus modEventBus) {
        // Ajoute un bouton "Config" dans le menu Mods du jeu.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        modEventBus.addListener(PandoraMCClient::registerScreens);
    }

    /** Relie chaque menu de station à son écran. */
    private static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(StationRegistry.STATION_MENU.get(), StationScreen::new);
        event.register(StationRegistry.STATION_EDIT_MENU.get(), StationEditScreen::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        PandoraMC.LOGGER.info("PandoraMC : client prêt");
    }
}
