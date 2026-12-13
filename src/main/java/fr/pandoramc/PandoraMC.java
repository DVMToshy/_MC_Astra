package fr.pandoramc;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import fr.pandoramc.content.ContentItems;
import fr.pandoramc.station.StationRegistry;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Classe principale du mod PandoraMC.
 * C'est le premier code exécuté quand Minecraft charge le mod (côté client ET serveur).
 */
@Mod(PandoraMC.MODID)
public class PandoraMC {
    /** Identifiant unique du mod. Doit correspondre à mod_id dans gradle.properties. */
    public static final String MODID = "pandoramc";
    public static final Logger LOGGER = LogUtils.getLogger();

    // Registres vides, prêts à recevoir les futurs blocs, objets et onglets créatifs du serveur RP.
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    private final ModContainer modContainer;

    public PandoraMC(IEventBus modEventBus, ModContainer modContainer) {
        this.modContainer = modContainer;
        modEventBus.addListener(this::commonSetup);

        // Objets créés depuis la plateforme (dossier content/).
        ContentItems.register();

        // Stations configurables en jeu (échanges, machines).
        StationRegistry.register(modEventBus);
        modEventBus.addListener(this::addCreative);

        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        CREATIVE_MODE_TABS.register(modEventBus);

        // Écoute les événements du jeu (ex. démarrage du serveur) définis dans cette classe.
        NeoForge.EVENT_BUS.register(this);

        // Fichier de configuration : config/pandoramc-common.toml
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("PandoraMC chargé (version {})", modContainer.getModInfo().getVersion());
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(StationRegistry.STATION_ITEM.get());
        }
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("PandoraMC : démarrage du serveur. {}", Config.WELCOME_MESSAGE.get());
    }
}
