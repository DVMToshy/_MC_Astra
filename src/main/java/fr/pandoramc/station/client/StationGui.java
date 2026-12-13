package fr.pandoramc.station.client;

import net.minecraft.client.gui.GuiGraphics;

/** Dessine les fonds façon Minecraft (panneau gris, emplacements) sans fichier de texture. */
final class StationGui {
    private StationGui() {}

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 3, y + h - 2, 0xFFFFFFFF);
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 1, 0xFF555555);
    }

    /** Emplacement de 18×18 dont l'item est dessiné en (x, y). */
    static void slot(GuiGraphics g, int x, int y) {
        g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF8B8B8B);
        g.fill(x - 1, y - 1, x + 16, y, 0xFF373737);
        g.fill(x - 1, y - 1, x, y + 16, 0xFF373737);
        g.fill(x, y + 16, x + 17, y + 17, 0xFFFFFFFF);
        g.fill(x + 16, y, x + 17, y + 17, 0xFFFFFFFF);
    }

    /** Flèche « → » entre les entrées et la sortie, remplie selon {@code percent}. */
    static void arrow(GuiGraphics g, int x, int y, int percent) {
        int length = 22;
        g.fill(x, y + 6, x + length, y + 10, 0xFF8B8B8B);
        for (int i = 0; i < 7; i++) {
            g.fill(x + length + i, y + 1 + i, x + length + i + 1, y + 15 - i, 0xFF8B8B8B);
        }
        int filled = (length + 7) * Math.clamp(percent, 0, 100) / 100;
        if (filled > 0) {
            g.fill(x, y + 6, x + Math.min(filled, length), y + 10, 0xFFFFFFFF);
            for (int i = 0; i < 7 && length + i < filled; i++) {
                g.fill(x + length + i, y + 1 + i, x + length + i + 1, y + 15 - i, 0xFFFFFFFF);
            }
        }
    }
}
