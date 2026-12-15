package fr.pandoramc.inventory.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import fr.pandoramc.inventory.EquipSlot;

/**
 * Remplace l'inventaire de Minecraft (touche E, aussi en créatif) par l'inventaire RP.
 * En créatif, un bouton de l'inventaire RP ouvre les onglets d'items de Minecraft.
 */
public final class InventoryClient {
    private InventoryClient() {}

    public static void init() {
        EquipSlot.creativeScreenOpen = () -> Minecraft.getInstance().screen instanceof CreativeModeInventoryScreen;
    }

    @SubscribeEvent
    public static void onOpen(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        Minecraft mc = Minecraft.getInstance();
        if (next != null && next.getClass() == InventoryScreen.class && mc.player != null) {
            event.setNewScreen(new PandoraInventoryScreen(mc.player));
        }
    }

    /**
     * Inventaire ouvert : on cache le HUD (barre rapide, cœurs, nourriture…). Notre inventaire montre déjà
     * la barre rapide, et celle du HUD passait sous le bas du panneau.
     */
    @SubscribeEvent
    public static void onGuiLayer(RenderGuiLayerEvent.Pre event) {
        Screen screen = Minecraft.getInstance().screen;
        if (screen instanceof PandoraInventoryScreen || screen instanceof fr.pandoramc.content.client.SafeScreen) event.setCanceled(true);
    }
}
