package fr.pandoramc.station.client;

import java.util.function.Consumer;
import java.util.function.Predicate;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Petit champ de texte en police moderne (la case de Minecraft place mal son curseur
 * avec une autre police). On écrit toujours à la fin ; Retour arrière efface, Ctrl+V colle.
 */
final class ModernField {
    private String value = "";
    private final int maxLength;
    private final String hint;
    private final Predicate<Character> allowed;
    boolean focused = false;
    Consumer<String> onChange = v -> {};
    Runnable onEnter = () -> {};

    ModernField(int maxLength, String hint, Predicate<Character> allowed) {
        this.maxLength = maxLength;
        this.hint = hint;
        this.allowed = allowed;
    }

    String value() {
        return value;
    }

    void setValue(String text) {
        value = text.length() > maxLength ? text.substring(0, maxLength) : text;
    }

    /** Dessine le texte (police {@code big} ou normale) ; la fin reste visible si c'est trop long. */
    void render(GuiGraphics g, Font font, int x, int y, int width, int color, boolean big) {
        String shown = value;
        while (!shown.isEmpty() && font.width(text(shown + "_", big)) > width) shown = shown.substring(1);
        if (value.isEmpty() && !focused) {
            g.drawString(font, text(hint, big), x, y, 0xFF6E727A, false);
            return;
        }
        Component c = text(shown, big);
        g.drawString(font, c, x, y, color, false);
        if (focused && (Util.getMillis() / 500) % 2 == 0) {
            int cx = x + font.width(c) + 1;
            g.fill(cx, y + 1, cx + 1, y + (big ? 10 : 8), 0xFFFFFFFF);
        }
    }

    private static Component text(String s, boolean big) {
        return big ? Ui.modernBig(s) : Ui.modern(s);
    }

    boolean charTyped(char c) {
        if (!focused) return false;
        if (c < ' ' || !allowed.test(c)) return true;
        if (value.length() < maxLength) {
            value += c;
            onChange.accept(value);
        }
        return true;
    }

    /** Renvoie true si la touche est consommée par le champ. */
    boolean keyPressed(int key) {
        if (!focused) return false;
        if (key == 259) { // Retour arrière
            if (!value.isEmpty()) {
                value = Screen.hasControlDown() ? "" : value.substring(0, value.length() - 1);
                onChange.accept(value);
            }
            return true;
        }
        if (key == 257 || key == 335) { // Entrée
            onEnter.run();
            return true;
        }
        if (key == 256) { // Échap : quitte le champ
            focused = false;
            return true;
        }
        if (Screen.isPaste(key)) {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
            for (char c : clip.toCharArray()) charTyped(c);
            return true;
        }
        return true; // les autres touches (dont « E ») ne ferment pas le menu
    }
}
