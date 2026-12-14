package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

/**
 * Menu F6 (OP) : petit panneau en haut à gauche, dans le style de la boutique.
 * Admin, Entreprise et Shop. Pour l'instant seul Admin mène quelque part
 * (créateur de personnage) ; les autres boutons viendront plus tard.
 */
public class AdminScreen extends Screen {
    private static final int X = 8;
    private static final int Y = 8;
    private static final int W = 170;
    private static final int HEAD_H = 21;
    private static final int STRIP = 3;
    private static final int ROW_H = 20;
    private static final int PAD = 4;

    // Couleurs reprises du modèle envoyé par Ethan (bleu ardoise, ligne choisie verte).
    private static final int HEADER = 0xF0283248;
    private static final int STRIP_COLOR = 0xF01E283A;
    private static final int BODY = 0xE8343E54;

    private static final ResourceLocation ICON_ADMIN = icon("shield");
    private static final ResourceLocation ICON_COMPANY = icon("briefcase");
    private static final ResourceLocation ICON_SHOP = icon("bag");
    private static final ResourceLocation ICON_PERSON = icon("person");
    private static final ResourceLocation ICON_BACK = icon("back");

    private record Row(ResourceLocation icon, String label, String sub, Runnable action) {}

    private final int targetId;
    private final String targetName;
    private long openedAt = Util.getMillis();
    private boolean adminPage = false;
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

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        if (!adminPage) {
            rows.add(new Row(ICON_ADMIN, "Admin", null, () -> {
                adminPage = true;
                openedAt = Util.getMillis();
            }));
            rows.add(new Row(ICON_COMPANY, "Entreprise", null, () -> {}));
            rows.add(new Row(ICON_SHOP, "Shop", null, () -> {}));
        } else {
            String sub = targetId >= 0 ? "Pour " + targetName : "Regarde un PNJ avant F6";
            rows.add(new Row(ICON_PERSON, "Créateur de personnage", sub, () -> minecraft.setScreen(
                    new CharacterCreatorScreen(this, CharacterCreatorScreen.Target.entity(targetId, targetName)))));
        }
        return rows;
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
        float dx = slide();
        g.pose().pushPose();
        g.pose().translate(dx, 0, 0);
        int mx = mouseX - Math.round(dx);

        // Fond : corps bleu ardoise, en-tête plus sombre, fine bande en dessous.
        Ui.smoothRound(g, X, Y, W, h, 7, BODY);
        Ui.smoothRound(g, X, Y, W, HEAD_H + 7, 7, HEADER);
        g.fill(X, Y + HEAD_H, X + W, Y + HEAD_H + STRIP, STRIP_COLOR);
        g.fill(X, Y + HEAD_H + STRIP, X + W, Y + HEAD_H + 7, BODY);

        // En-tête : retour (page Admin), titre, position dans la liste.
        int tx = X + 9;
        if (adminPage) {
            boolean overBack = over(mx, mouseY, X + 5, Y + 5, 13, 13);
            if (overBack) Ui.smoothRound(g, X + 5, Y + 5, 13, 13, 4, 0x24FFFFFF);
            Ui.icon(g, ICON_BACK, X + 7, Y + 7, 9);
            tx = X + 21;
        }
        g.drawString(font, Ui.modernTitle(adminPage ? "Admin" : "Menu"), tx, Y + 6, 0xFFFFFFFF, false);
        Component count = Ui.modernBold((selected + 1) + "/" + rows.size());
        g.drawString(font, count, X + W - 9 - font.width(count), Y + 7, 0x80FFFFFF, false);

        // Lignes, séparées par un trait sombre ; la ligne choisie est teintée de vert.
        int rx = X + PAD;
        int rw = W - 2 * PAD;
        int ry = Y + HEAD_H + STRIP + PAD;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (over(mx, mouseY, rx, ry, rw, ROW_H)) selected = i;
            boolean sel = i == selected;
            if (sel) {
                Ui.smoothRound(g, rx, ry, rw, ROW_H, 4, 0x605AC896);
                Ui.smoothRound(g, rx + 1, ry + 1, rw - 2, ROW_H - 2, 3, 0xFF354F59);
            } else {
                g.fill(rx, ry, rx + rw, ry + ROW_H, 0x09FFFFFF);
                boolean nextSel = i + 1 == selected;
                if (i < rows.size() - 1 && !nextSel) g.fill(rx, ry + ROW_H - 1, rx + rw, ry + ROW_H, 0x700A101C);
            }
            tint(sel ? 0xFF5FD39A : 0xFF8A94A3);
            Ui.icon(g, row.icon(), rx + 8, ry + (ROW_H - 8) / 2, 8);
            tint(0xFFFFFFFF);
            if (row.sub() == null) {
                g.drawString(font, Ui.modernBold(row.label()), rx + 22, ry + ROW_H / 2 - 5, 0xFFFFFFFF, false);
            } else {
                g.drawString(font, Ui.modernBold(row.label()), rx + 22, ry + 3, 0xFFFFFFFF, false);
                g.drawString(font, Ui.modern(row.sub()), rx + 22, ry + 12, 0xFF9AA3B0, false);
            }
            int chev = rx + rw - 11 + (sel ? 1 : 0);
            g.drawString(font, Ui.modernBig("›"), chev, ry + ROW_H / 2 - 6, sel ? 0xCCFFFFFF : 0x59FFFFFF, false);
            ry += ROW_H;
        }
        g.pose().popPose();
        super.render(g, mouseX, mouseY, partialTick);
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
            if (adminPage && over(mx, my, X + 5, Y + 5, 13, 13)) {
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
        boolean wasAdmin = adminPage;
        row.action().run();
        if (adminPage != wasAdmin) selected = 0;
    }

    private void back() {
        click();
        adminPage = false;
        selected = 0;
        openedAt = Util.getMillis();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && adminPage) { // Échap : revient d'abord au menu principal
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
