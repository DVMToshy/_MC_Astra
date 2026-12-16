package fr.pandoramc.loot.client;

import fr.pandoramc.loot.LootNetwork;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Bloc déjà vidé : trois petits points « … » apparaissent un instant au-dessus de la hotbar, puis s'effacent. */
public final class EmptyHint {
    private static final long SHOW_MS = 1400;

    private EmptyHint() {}

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        long age = System.currentTimeMillis() - LootNetwork.emptyAt;
        if (age < 0 || age >= SHOW_MS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        float a = age < 120 ? age / 120F : age > SHOW_MS - 400 ? (SHOW_MS - age) / 400F : 1F;
        if (a < 0.05F) return;
        GuiGraphics g = event.getGuiGraphics();
        // Juste au-dessus de la hotbar (et des cœurs / de la faim) : trois petits points, sans fond.
        int cx = g.guiWidth() / 2, y = g.guiHeight() - 44;
        int dot = Ui.alpha(0xF2F3F5, a), shadow = Ui.alpha(0x000000, 0.45F * a);
        for (int i = -1; i <= 1; i++) {
            int x = cx + i * 5 - 1;
            g.fill(x + 1, y + 1, x + 3, y + 3, shadow);
            g.fill(x, y, x + 2, y + 2, dot);
        }
    }
}
