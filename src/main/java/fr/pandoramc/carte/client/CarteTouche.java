package fr.pandoramc.carte.client;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.carte.Carte;
import fr.pandoramc.carte.Teleportation;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/** Touche M : carte du monde en plein écran, en créatif. Modifiable dans Options › Commandes. */
public final class CarteTouche {
    static final KeyMapping CARTE = new KeyMapping("key.pandoramc.carte", GLFW.GLFW_KEY_M, "key.categories.pandoramc");

    /** Zones explorées de la dimension où se trouve le joueur, ou null. */
    private static FondExplore explore;

    private CarteTouche() {}

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(CARTE);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (explore != null && !explore.estPour(mc.level)) oublier();
        boolean permise = Teleportation.permise(mc.player);
        if (permise && !harlan(mc.level) && !mc.level.dimensionType().hasCeiling()) {
            explore(mc).explorer(mc.player.chunkPosition(), mc.options.getEffectiveRenderDistance(), mc.screen instanceof MondeScreen ? 12 : 2);
        }
        while (CARTE.consumeClick()) {
            if (mc.screen != null) continue;
            if (!permise) mc.player.displayClientMessage(Component.translatable("pandoramc.carte_monde.creatif"), true);
            else if (mc.level.dimensionType().hasCeiling()) mc.player.displayClientMessage(Component.translatable("pandoramc.carte_monde.dimension"), true);
            else mc.setScreen(harlan(mc.level) ? new MondeScreen(new FondHarlan(Carte.estAncienne(mc.level))) : new MondeScreen(explore(mc)));
        }
    }

    private static boolean harlan(ClientLevel monde) {
        return PackHarlanClient.surHarlan() && monde.dimension() == Level.OVERWORLD;
    }

    private static FondExplore explore(Minecraft mc) {
        if (explore == null) {
            var serveur = mc.getSingleplayerServer();
            // en solo la carte reste dans le dossier du monde : elle part avec lui
            var dossier = serveur != null ? serveur.getWorldPath(LevelResource.ROOT).normalize().resolve("pandoramc_carte")
                    : FMLPaths.GAMEDIR.get().resolve("cartes").resolve("serveurs").resolve(nom(mc.getCurrentServer() == null ? "serveur" : mc.getCurrentServer().ip));
            explore = new FondExplore(mc.level, dossier.resolve(nom(mc.level.dimension().location().toString())));
        }
        return explore;
    }

    static boolean estActuel(Fond fond) {
        return fond == explore;
    }

    private static String nom(String s) {
        return s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9.-]", "_");
    }

    private static void oublier() {
        explore.fermer();
        explore = null;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (explore != null) oublier();
    }
}
