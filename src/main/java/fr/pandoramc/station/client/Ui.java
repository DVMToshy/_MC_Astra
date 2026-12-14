package fr.pandoramc.station.client;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Style épuré des menus PandoraMC : fonds gris transparents, sans texture, petites animations. */
final class Ui {
    static final int TEXT = 0xFFEDEDED;
    static final int MUTED = 0xFF8E8E8E;
    static final int GOOD = 0xFF7BD88F;
    static final int BAD = 0xFFE57373;

    private Ui() {}

    /** Fond principal : gris foncé transparent, liseré très discret. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xC0181A1D);
        outline(g, x, y, w, h, 0x26FFFFFF);
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** Emplacement 18×18 dont l'item est dessiné en (x, y). */
    static void slot(GuiGraphics g, int x, int y) {
        g.fill(x - 1, y - 1, x + 17, y + 17, 0x40000000);
        outline(g, x - 1, y - 1, 18, 18, 0x1CFFFFFF);
    }

    /** Fine ligne sous un titre, qui s'étire à l'ouverture du menu. */
    static void accent(GuiGraphics g, int x, int y, int width, long openedAt) {
        float t = Math.min(1F, (Util.getMillis() - openedAt) / 350F);
        float eased = 1F - (1F - t) * (1F - t) * (1F - t);
        g.fill(x, y, x + (int) (width * eased), y + 1, 0x50FFFFFF);
    }

    /**
     * Flèche → de 29 pixels de large, remplie selon {@code percent}.
     * Avec {@code running}, un reflet lumineux glisse le long de la flèche.
     */
    static void arrow(GuiGraphics g, int x, int y, int percent, boolean running) {
        int length = 22;
        int total = length + 7;
        int filled = total * Math.clamp(percent, 0, 100) / 100;
        int shine = -100;
        if (running) {
            shine = (int) ((Util.getMillis() % 900L) * (total + 12) / 900L) - 6;
        }
        for (int i = 0; i < total; i++) {
            int color = i < filled ? 0xFFFFFFFF : 0x40FFFFFF;
            int distance = Math.abs(i - shine);
            if (running && i >= filled && distance < 6) {
                int alpha = 0x40 + (6 - distance) * 0x1C;
                color = (alpha << 24) | 0xFFFFFF;
            }
            if (i < length) {
                g.fill(x + i, y + 7, x + i + 1, y + 9, color);
            } else {
                int k = i - length;
                g.fill(x + i, y + 1 + k, x + i + 1, y + 15 - k, color);
            }
        }
    }

    /** Couleur avec une opacité de 0 à 1. */
    static int alpha(int rgb, float opacity) {
        int a = Math.clamp((int) (opacity * 255), 0, 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** Bouton plat et transparent, qui s'éclaire doucement au survol. */
    static class FlatButton extends Button {
        private float hover = 0F;

        FlatButton(int x, int y, int w, int h, Component message, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            float target = active && isHoveredOrFocused() ? 1F : 0F;
            hover += (target - hover) * 0.35F;
            float opacity = !active ? 0.08F : 0.16F + 0.22F * hover;
            g.fill(getX(), getY(), getX() + width, getY() + height, alpha(0xFFFFFF, opacity));
            var font = Minecraft.getInstance().font;
            g.drawCenteredString(font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2,
                    active ? TEXT : MUTED);
        }
    }
}
