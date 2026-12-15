package fr.pandoramc.loot.client;

import fr.pandoramc.loot.SearchState;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Barre de fouille sous le viseur : temps restant et rappel « ne bouge pas ». */
public final class SearchHud {
    private SearchHud() {}

    @SubscribeEvent
    public static void onRender(RenderGuiEvent.Post event) {
        int total = SearchState.total;
        Minecraft mc = Minecraft.getInstance();
        if (total <= 0 || mc.screen != null || mc.options.hideGui) return;
        GuiGraphics g = event.getGuiGraphics();
        float secs = total / 20F;
        float done = Math.min(secs, (System.currentTimeMillis() - SearchState.startedAt) / 1000F);
        float p = done / secs;
        int cx = g.guiWidth() / 2, y = g.guiHeight() / 2 + 14;
        int w = 92, h = 30, x = cx - w / 2;
        Ui.smoothRound(g, x, y, w, h, 7, 0x8C000000);
        String left = String.format("%.1f", Math.max(0F, secs - done)).replace('.', ',');
        Component title = Ui.modernBold("Fouille… " + left + " s");
        g.drawString(mc.font, title, cx - mc.font.width(title) / 2, y + 5, 0xFFFFFFFF, false);
        int bx = x + 8, bw = w - 16, by = y + 16;
        Ui.smoothRound(g, bx, by, bw, 3, 1, 0x40FFFFFF);
        int fill = Math.max(3, Math.round(bw * p));
        Ui.smoothRound(g, bx, by, fill, 3, 1, 0xFFFFFFFF);
        Component hint = Ui.modern("Ne bouge pas");
        g.drawString(mc.font, hint, cx - mc.font.width(hint) / 2, y + 21, 0xFFB8BBC0, false);
    }
}
