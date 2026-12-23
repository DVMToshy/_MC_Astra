package fr.pandoramc.catalogue.client;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.StringUtil;

/** Petit champ de texte écrit à même la page : retour à la ligne automatique, curseur, coller. */
public final class Champ {
    /** Morceau du texte affiché sur une ligne : de {@code from} à {@code to} (exclu). */
    public record Ligne(int from, int to) {}

    /** Largeur d'un texte, dans l'unité de la page. */
    public interface Mesure {
        float largeur(String s);
    }

    public final int max;
    private String value;
    private int caret;

    /** Vrai : le texte garde ses retours à la ligne. */
    private final boolean paragraphes;

    public Champ(String value, int max) {
        this(value, max, false);
    }

    public Champ(String value, int max, boolean paragraphes) {
        this.paragraphes = paragraphes;
        this.value = value;
        this.max = max;
        this.caret = value.length();
    }

    public String value() {
        return value;
    }

    public void set(String s) {
        value = s;
        caret = s.length();
    }

    public int caret() {
        return caret;
    }

    public void caret(int c) {
        caret = Math.clamp(c, 0, value.length());
    }

    void insert(String s) {
        String ok = StringUtil.filterText(paragraphes ? s.replace("\r", "") : s.replace('\n', ' ').replace('\r', ' '), paragraphes);
        ok = ok.substring(0, Math.min(ok.length(), max - value.length()));
        value = value.substring(0, caret) + ok + value.substring(caret);
        caret += ok.length();
    }

    public boolean typed(char c) {
        if (!StringUtil.isAllowedChatCharacter(c)) return false;
        insert(String.valueOf(c));
        return true;
    }

    /** Vrai si la touche a servi au champ. */
    public boolean key(int key) {
        if (Screen.isPaste(key)) {
            insert(Minecraft.getInstance().keyboardHandler.getClipboard());
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (caret == 0) return true;
                int from = Screen.hasControlDown() ? word() : value.offsetByCodePoints(caret, -1);
                value = value.substring(0, from) + value.substring(caret);
                caret = from;
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (caret < value.length()) value = value.substring(0, caret) + value.substring(value.offsetByCodePoints(caret, 1));
            }
            case GLFW.GLFW_KEY_LEFT -> caret = caret == 0 ? 0 : Screen.hasControlDown() ? word() : value.offsetByCodePoints(caret, -1);
            case GLFW.GLFW_KEY_RIGHT -> caret = caret == value.length() ? caret : value.offsetByCodePoints(caret, 1);
            case GLFW.GLFW_KEY_HOME -> caret = 0;
            case GLFW.GLFW_KEY_END -> caret = value.length();
            default -> {
                return false;
            }
        }
        return true;
    }

    private int word() {
        int i = caret;
        while (i > 0 && value.charAt(i - 1) == ' ') i--;
        while (i > 0 && value.charAt(i - 1) != ' ') i--;
        return i;
    }

    /** Le texte d'une ligne, sans son retour à la ligne. */
    public static String texte(String s, Ligne l) {
        return s.substring(l.from(), l.to()).stripTrailing();
    }

    /** Coupe un texte en lignes, entre les mots quand c'est possible. */
    public static List<Ligne> lignes(String s, float width, Mesure m) {
        List<Ligne> out = new ArrayList<>();
        int start = 0;
        while (start < s.length()) {
            int end = start, space = -1;
            while (end < s.length() && s.charAt(end) != '\n' && m.largeur(s.substring(start, end + 1)) <= width) {
                // Jamais de « ! » ou de « : » seul au début d'une ligne.
                if (s.charAt(end) == ' ' && (end + 1 >= s.length() || ":;!?»".indexOf(s.charAt(end + 1)) < 0)) space = end;
                end++;
            }
            if (end < s.length()) {
                if (s.charAt(end) == '\n' || s.charAt(end) == ' ' && (end + 1 >= s.length() || ":;!?»".indexOf(s.charAt(end + 1)) < 0)) end++;
                else if (space >= start) end = space + 1;
                else if (end == start) end++;
            }
            out.add(new Ligne(start, end));
            start = end;
        }
        if (out.isEmpty() || s.endsWith("\n")) out.add(new Ligne(start, start));
        return out;
    }
}
