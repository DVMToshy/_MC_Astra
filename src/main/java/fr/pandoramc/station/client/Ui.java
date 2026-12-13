package fr.pandoramc.station.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Style épuré des menus PandoraMC : fonds gris transparents, sans texture. */
final class Ui {
    static final int TEXT = 0xFFEDEDED;
    static final int MUTED = 0xFF9A9A9A;

    private Ui() {}

    /** Fond principal : gris foncé transparent avec un fin liseré clair. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xB81E1F22);
        outline(g, x, y, w, h, 0x40FFFFFF);
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** Emplacement 18×18 dont l'item est dessiné en (x, y). */
    static void slot(GuiGraphics g, int x, int y) {
        g.fill(x - 1, y - 1, x + 17, y + 17, 0x55000000);
        outline(g, x - 1, y - 1, 18, 18, 0x30FFFFFF);
    }

    /** Flèche → de 29 pixels de large, remplie selon {@code percent}. */
    static void arrow(GuiGraphics g, int x, int y, int percent) {
        int length = 22;
        int base = 0x50FFFFFF;
        int fill = 0xFFFFFFFF;
        int filled = (length + 7) * Math.clamp(percent, 0, 100) / 100;
        for (int i = 0; i < length; i++) {
            g.fill(x + i, y + 7, x + i + 1, y + 9, i < filled ? fill : base);
        }
        for (int i = 0; i < 7; i++) {
            g.fill(x + length + i, y + 1 + i, x + length + i + 1, y + 15 - i, length + i < filled ? fill : base);
        }
    }

    /** Bouton plat et transparent. */
    static class FlatButton extends Button {
        FlatButton(int x, int y, int w, int h, Component message, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int background = !active ? 0x18FFFFFF : isHoveredOrFocused() ? 0x60FFFFFF : 0x30FFFFFF;
            g.fill(getX(), getY(), getX() + width, getY() + height, background);
            var font = Minecraft.getInstance().font;
            g.drawCenteredString(font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2,
                    active ? TEXT : MUTED);
        }
    }
}
