package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.staff.ClientStaff;
import fr.pandoramc.staff.Grade;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

/**
 * Menu F6 : petit panneau transparent en haut à gauche (style du modèle envoyé par Ethan).
 * Page principale : Admin, Entreprise, Shop. Page Admin : « Menu &lt;grade&gt; », mode staff,
 * actions personnelles (créateur de personnage), gestion des joueurs, du serveur, reports,
 * paramètres. La plupart des boutons ne font encore rien.
 */
public class AdminScreen extends Screen {
    private static final int X = 8;
    private static final int Y = 8;
    private static final int W = 176;
    private static final int HEAD_H = 21;
    private static final int STRIP = 3;
    private static final int ROW_H = 20;
    private static final int PAD = 4;

    // Bleu ardoise transparent ; la ligne choisie est teintée de vert.
    private static final int HEADER = 0xC8283248;
    private static final int STRIP_COLOR = 0xC81E283A;
    private static final int BODY = 0xA8343E54;
    private static final int GREEN = 0xFF5FD39A;

    private static final ResourceLocation ICON_ADMIN = icon("shield");
    private static final ResourceLocation ICON_COMPANY = icon("briefcase");
    private static final ResourceLocation ICON_SHOP = icon("bag");
    private static final ResourceLocation ICON_PERSON = icon("person");
    private static final ResourceLocation ICON_PEOPLE = icon("people");
    private static final ResourceLocation ICON_SERVER = icon("server");
    private static final ResourceLocation ICON_FLAG = icon("flag");
    private static final ResourceLocation ICON_SETTINGS = icon("settings");
    private static final ResourceLocation ICON_BACK = icon("back");

    private enum Page { MAIN, ADMIN, PERSONAL }

    /** {@code toggle} : null pour un bouton normal, sinon l'état de l'interrupteur. */
    private record Row(ResourceLocation icon, String label, String sub, Boolean toggle, Runnable action) {
        Row(ResourceLocation icon, String label, Runnable action) {
            this(icon, label, null, null, action);
        }
    }

    private final int targetId;
    private final String targetName;
    private long openedAt = Util.getMillis();
    private Page page = Page.MAIN;
    private int selected = 0;

    /** {@code targetId} &lt; 0 : aucun PNJ visé. */
    public AdminScreen(int targetId, String targetName) {
        super(Component.literal("Menu"));
        this.targetId = targetId;
        this.targetName = targetName;
    }

    private static ResourceLocation icon(String name) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/menu/" + name + ".png");
    }

    /** Grade affiché : celui reçu du serveur, ou administrateur pour un OP sans grade. */
    private Grade grade() {
        Grade grade = ClientStaff.grade;
        if (grade == Grade.AUCUN && minecraft != null && minecraft.player != null && minecraft.player.hasPermissions(2)) {
            return Grade.ADMINISTRATEUR;
        }
        return grade;
    }

    private String title() {
        return switch (page) {
            case MAIN -> "Menu";
            case ADMIN -> grade() == Grade.AUCUN ? "Menu staff" : "Menu " + grade().label.toLowerCase(java.util.Locale.ROOT);
            case PERSONAL -> "Actions personnelles";
        };
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        switch (page) {
            case MAIN -> {
                rows.add(new Row(ICON_ADMIN, "Admin", () -> open(Page.ADMIN)));
                rows.add(new Row(ICON_COMPANY, "Entreprise", () -> {}));
                rows.add(new Row(ICON_SHOP, "Shop", () -> {}));
            }
            case ADMIN -> {
                rows.add(new Row(ICON_ADMIN, "Activer le mode staff", null, ClientStaff.staffMode,
                        () -> ClientStaff.staffMode = !ClientStaff.staffMode));
                rows.add(new Row(ICON_PERSON, "Actions personnelles", () -> open(Page.PERSONAL)));
                rows.add(new Row(ICON_PEOPLE, "Gestion des joueurs", () -> {}));
                rows.add(new Row(ICON_SERVER, "Gestion du serveur", () -> {}));
                rows.add(new Row(ICON_FLAG, "Suivi des reports", () -> {}));
                rows.add(new Row(ICON_SETTINGS, "Paramètres", () -> {}));
            }
            case PERSONAL -> {
                String sub = targetId >= 0 ? "Pour " + targetName : "Regarde un PNJ avant F6";
                rows.add(new Row(ICON_PERSON, "Créateur de personnage", sub, null, () -> minecraft.setScreen(
                        new CharacterCreatorScreen(this, CharacterCreatorScreen.Target.entity(targetId, targetName)))));
            }
        }
        return rows;
    }

    private void open(Page next) {
        page = next;
        selected = 0;
        openedAt = Util.getMillis();
    }

    private int height(List<Row> rows) {
        return HEAD_H + STRIP + PAD + rows.size() * ROW_H + PAD;
    }

    /** Petite entrée en glissant depuis la gauche. */
    private float slide() {
        float t = Math.min(1F, (Util.getMillis() - openedAt) / 160F);
        float ease = 1F - (1F - t) * (1F - t) * (1F - t);
        return (1F - ease) * -12F;
    }

    /** Pas de voile sombre : le jeu reste visible derrière le menu. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        List<Row> rows = rows();
        selected = Math.clamp(selected, 0, rows.size() - 1);
        int h = height(rows);
        int dx = Math.round(slide());
        int x0 = X + dx;
        int mx = mouseX;

        // Fond transparent : en-tête plus sombre, fine bande, corps (sans superposer les couleurs).
        g.enableScissor(x0, Y, x0 + W, Y + HEAD_H);
        Ui.smoothRound(g, x0, Y, W, h, 7, HEADER);
        g.disableScissor();
        g.fill(x0, Y + HEAD_H, x0 + W, Y + HEAD_H + STRIP, STRIP_COLOR);
        g.enableScissor(x0, Y + HEAD_H + STRIP, x0 + W, Y + h);
        Ui.smoothRound(g, x0, Y, W, h, 7, BODY);
        g.disableScissor();

        // En-tête : retour, titre, position dans la liste.
        int tx = x0 + 9;
        if (page != Page.MAIN) {
            boolean overBack = over(mx, mouseY, x0 + 5, Y + 4, 13, 13);
            if (overBack) Ui.smoothRound(g, x0 + 5, Y + 4, 13, 13, 4, 0x24FFFFFF);
            Ui.icon(g, ICON_BACK, x0 + 7, Y + 6, 9);
            tx = x0 + 21;
        }
        g.drawString(font, Ui.modernTitle(title()), tx, Y + 6, 0xFFFFFFFF, false);
        Component count = Ui.modernBold((selected + 1) + "/" + rows.size());
        g.drawString(font, count, x0 + W - 9 - font.width(count), Y + 7, 0x80FFFFFF, false);

        // Lignes séparées par un trait sombre ; la ligne choisie est teintée de vert.
        int rx = x0 + PAD;
        int rw = W - 2 * PAD;
        int ry = Y + HEAD_H + STRIP + PAD;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (over(mx, mouseY, rx, ry, rw, ROW_H)) selected = i;
            boolean sel = i == selected;
            if (sel) {
                Ui.smoothRound(g, rx, ry, rw, ROW_H, 4, 0x705AC896);
                Ui.smoothRound(g, rx + 1, ry + 1, rw - 2, ROW_H - 2, 3, 0xC8354F59);
            } else {
                g.fill(rx, ry, rx + rw, ry + ROW_H, 0x0AFFFFFF);
                if (i < rows.size() - 1 && i + 1 != selected) g.fill(rx, ry + ROW_H - 1, rx + rw, ry + ROW_H, 0x700A101C);
            }
            tint(sel ? GREEN : 0xFF8A94A3);
            Ui.icon(g, row.icon(), rx + 8, ry + (ROW_H - 8) / 2, 8);
            tint(0xFFFFFFFF);
            if (row.sub() == null) {
                g.drawString(font, Ui.modernBold(row.label()), rx + 22, ry + ROW_H / 2 - 5, 0xFFFFFFFF, false);
            } else {
                g.drawString(font, Ui.modernBold(row.label()), rx + 22, ry + 3, 0xFFFFFFFF, false);
                g.drawString(font, Ui.modern(row.sub()), rx + 22, ry + 12, 0xFF9AA3B0, false);
            }
            if (row.toggle() != null) {
                drawToggle(g, rx + rw - 22, ry + (ROW_H - 8) / 2, row.toggle());
            } else {
                int chev = rx + rw - 11 + (sel ? 1 : 0);
                g.drawString(font, Ui.modernBig("›"), chev, ry + ROW_H / 2 - 6, sel ? 0xCCFFFFFF : 0x59FFFFFF, false);
            }
            ry += ROW_H;
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    /** Interrupteur : gris à gauche (éteint), vert à droite (allumé). */
    private static void drawToggle(GuiGraphics g, int x, int y, boolean on) {
        Ui.smoothRound(g, x, y, 15, 8, 4, on ? 0xFF3FBF7F : 0x50FFFFFF);
        Ui.smoothRound(g, on ? x + 8 : x + 1, y + 1, 6, 6, 3, on ? 0xFFFFFFFF : 0xFFD0D4DA);
    }

    private static void tint(int argb) {
        RenderSystem.setShaderColor(((argb >> 16) & 0xFF) / 255F, ((argb >> 8) & 0xFF) / 255F,
                (argb & 0xFF) / 255F, ((argb >>> 24) & 0xFF) / 255F);
    }

    private static boolean over(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int mx = (int) mouseX;
            int my = (int) mouseY;
            if (page != Page.MAIN && over(mx, my, X + 5, Y + 4, 13, 13)) {
                back();
                return true;
            }
            List<Row> rows = rows();
            int ry = Y + HEAD_H + STRIP + PAD;
            for (int i = 0; i < rows.size(); i++) {
                if (over(mx, my, X + PAD, ry, W - 2 * PAD, ROW_H)) {
                    activate(rows.get(i));
                    return true;
                }
                ry += ROW_H;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void activate(Row row) {
        click();
        row.action().run();
    }

    private void back() {
        click();
        open(page == Page.PERSONAL ? Page.ADMIN : Page.MAIN);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && page != Page.MAIN) { // Échap : revient d'abord à la page d'avant
            back();
            return true;
        }
        List<Row> rows = rows();
        if (keyCode == 265 || keyCode == 264) { // flèches haut / bas
            selected = Math.floorMod(selected + (keyCode == 264 ? 1 : -1), rows.size());
            return true;
        }
        if (keyCode == 257 || keyCode == 335) { // Entrée
            activate(rows.get(Math.clamp(selected, 0, rows.size() - 1)));
            return true;
        }
        if (AdminKeys.ADMIN.matches(keyCode, scanCode)) { // F6 referme le menu
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
