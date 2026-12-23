package fr.pandoramc.armes.client;

import java.util.function.Consumer;

import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/** Petit champ de texte en police moderne : on écrit à la fin, Retour arrière efface, Ctrl+V colle. */
final class Field {
    private String value = "";
    private final int max;
    boolean focused;
    Consumer<String> onChange = v -> {};

    Field(int max) {
        this.max = max;
    }

    String value() {
        return value;
    }

    void set(String v) {
        value = v == null ? "" : v.length() > max ? v.substring(0, max) : v;
    }

    void render(GuiGraphics g, Font font, int x, int y, int w, int h, String hint) {
        Ui.smoothRound(g, x, y, w, h, 4, focused ? 0x2EFFFFFF : 0x18FFFFFF);
        String shown = value;
        while (!shown.isEmpty() && font.width(Ui.modern(shown + "_")) > w - 8) shown = shown.substring(1);
        int ty = y + (h - 8) / 2 - 1;
        if (value.isEmpty() && !focused) {
            g.drawString(font, Ui.modern(hint), x + 4, ty, 0xFF6E727A, false);
            return;
        }
        g.drawString(font, Ui.modern(shown), x + 4, ty, Ui.TEXT, false);
        if (focused && (Util.getMillis() / 500) % 2 == 0) {
            int cx = x + 4 + font.width(Ui.modern(shown)) + 1;
            g.fill(cx, ty, cx + 1, ty + 9, 0xFFFFFFFF);
        }
    }

    boolean charTyped(char c) {
        if (!focused) return false;
        if (c >= ' ' && value.length() < max) {
            value += c;
            onChange.accept(value);
        }
        return true;
    }

    boolean keyPressed(int key) {
        if (!focused) return false;
        if (key == 259) {
            if (!value.isEmpty()) {
                value = Screen.hasControlDown() ? "" : value.substring(0, value.length() - 1);
                onChange.accept(value);
            }
            return true;
        }
        if (key == 256 || key == 257 || key == 335) {
            focused = false;
            return true;
        }
        if (Screen.isPaste(key)) {
            for (char c : Minecraft.getInstance().keyboardHandler.getClipboard().toCharArray()) charTyped(c);
            return true;
        }
        return true;
    }
}
