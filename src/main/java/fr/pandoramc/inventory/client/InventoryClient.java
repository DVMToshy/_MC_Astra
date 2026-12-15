package fr.pandoramc.inventory.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Remplace l'inventaire de Minecraft (touche E, hors créatif) par l'inventaire RP. */
public final class InventoryClient {
    private InventoryClient() {}

    @SubscribeEvent
    public static void onOpen(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        Minecraft mc = Minecraft.getInstance();
        if (next != null && next.getClass() == InventoryScreen.class && mc.player != null) {
            event.setNewScreen(new PandoraInventoryScreen(mc.player));
        }
    }
}
