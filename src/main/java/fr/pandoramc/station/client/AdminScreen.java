package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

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
    private static final int W = 150;
    private static final int HEAD_H = 26;
    private static final int ROW_H = 24;
    private static final int GAP = 3;
    private static final int PAD = 5;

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
        return HEAD_H + PAD + rows.size() * (ROW_H + GAP) - GAP + PAD;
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
        int h = height(rows);
        float dx = slide();
        g.pose().pushPose();
        g.pose().translate(dx, 0, 0);
        int mx = mouseX - Math.round(dx);

        Ui.smoothRound(g, X - 1, Y - 1, W + 2, h + 2, 10, 0x30FFFFFF);
        Ui.smoothRound(g, X, Y, W, h, 9, 0xB8121418);

        // En-tête : retour (page Admin), titre, touche F6.
        int tx = X + 10;
        if (adminPage) {
            boolean overBack = over(mx, mouseY, X + 6, Y + 6, 14, 14);
            if (overBack) Ui.smoothRound(g, X + 6, Y + 6, 14, 14, 5, 0x24FFFFFF);
            Ui.icon(g, ICON_BACK, X + 8, Y + 8, 10);
            tx = X + 24;
        }
        g.drawString(font, Ui.modernTitle(adminPage ? "Admin" : "Menu"), tx, Y + 8, 0xFFFFFFFF, false);
        Component key = Ui.modernBold("F6");
        int kw = font.width(key) + 8;
        int kx = X + W - 10 - kw;
        Ui.smoothRound(g, kx, Y + 7, kw, 12, 4, 0x38FFFFFF);
        Ui.smoothRound(g, kx + 1, Y + 8, kw - 2, 10, 3, 0xFF1B1D22);
        g.drawString(font, key, kx + 4, Y + 9, 0xFFA0A4AB, false);
        g.fill(X, Y + HEAD_H, X + W, Y + HEAD_H + 1, 0x16FFFFFF);

        int ry = Y + HEAD_H + PAD;
        for (Row row : rows) {
            int rx = X + PAD;
            int rw = W - 2 * PAD;
            boolean hovered = over(mx, mouseY, rx, ry, rw, ROW_H);
            Ui.smoothRound(g, rx, ry, rw, ROW_H, 7, hovered ? 0x22FFFFFF : 0x0DFFFFFF);
            Ui.smoothRound(g, rx + 4, ry + 4, 16, 16, 5, 0x1CFFFFFF);
            Ui.icon(g, row.icon(), rx + 7, ry + 7, 10);
            if (row.sub() == null) {
                g.drawString(font, Ui.modernBig(row.label()), rx + 26, ry + 8, 0xFFFFFFFF, false);
            } else {
                g.drawString(font, Ui.modernBold(row.label()), rx + 26, ry + 3, 0xFFFFFFFF, false);
                g.drawString(font, Ui.modern(row.sub()), rx + 26, ry + 13, 0xFFA0A4AB, false);
            }
            int chev = rw - 10 + (hovered ? 1 : 0);
            g.drawString(font, Ui.modernBig("›"), rx + chev, ry + 7, hovered ? 0xFFFFFFFF : 0x73FFFFFF, false);
            ry += ROW_H + GAP;
        }
        g.pose().popPose();
        super.render(g, mouseX, mouseY, partialTick);
    }

    private static boolean over(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int mx = (int) mouseX;
            int my = (int) mouseY;
            if (adminPage && over(mx, my, X + 6, Y + 6, 14, 14)) {
                back();
                return true;
            }
            int ry = Y + HEAD_H + PAD;
            for (Row row : rows()) {
                if (over(mx, my, X + PAD, ry, W - 2 * PAD, ROW_H)) {
                    click();
                    row.action().run();
                    return true;
                }
                ry += ROW_H + GAP;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void back() {
        click();
        adminPage = false;
        openedAt = Util.getMillis();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && adminPage) { // Échap : revient d'abord au menu principal
            back();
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
