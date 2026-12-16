package fr.pandoramc.loot.client;

import fr.pandoramc.loot.LootNetwork;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Bloc déjà vidé : une petite case vide avec « … » apparaît un instant sous le viseur, puis s'efface. */
public final class EmptyHint {
    private static final long SHOW_MS = 1400;
    private static final int BOX = 20;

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
        int x = (g.guiWidth() - BOX) / 2, y = g.guiHeight() / 2 + 12;
        Ui.smoothRound(g, x, y, BOX, BOX, 5, Ui.alpha(0x1E2126, 0.85F * a));
        // Case vide : trois petits points au centre.
        int dot = Ui.alpha(0xE6E8EB, a);
        for (int i = -1; i <= 1; i++) g.fill(x + BOX / 2 + i * 4 - 1, y + BOX / 2, x + BOX / 2 + i * 4 + 1, y + BOX / 2 + 2, dot);
    }
}
