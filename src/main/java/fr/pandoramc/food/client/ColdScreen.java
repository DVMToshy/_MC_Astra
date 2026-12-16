package fr.pandoramc.food.client;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.food.FridgeMenu;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;

/**
 * Frigo et congélateur (maquette « coffre congélateur » et « Frigo 1 ») : un bac blanc émaillé, une poignée,
 * un voyant vert et la température, un panier en grillage (1 ligne au congélateur, 3 au frigo),
 * puis l'inventaire du joueur dans un cadre sombre en dessous. Les aliments rangés sont bleutés, comme figés.
 */
public class ColdScreen extends AbstractContainerScreen<FridgeMenu> {
    private static final int W = 220;
    private static final int X = 12;        // début des cases
    private static final int BOX = 20;
    private static final int PITCH = 22;
    private static final int HEAD = 22;     // hauteur de l'en-tête
    private static final int OFF = -10000;

    private static final int DARK = 0xFF20303D;
    private static final int BLUE = 0xFF1F6FA8;

    private final Player player;
    private final boolean freezer;
    private final int rows;
    private int places = -1;
    private int basinY, basketY, rowY, invY, invH, bagY, rowsY;

    public ColdScreen(FridgeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.player = inventory.player;
        this.freezer = menu.size <= 9;
        this.rows = Math.max(1, (menu.size + 8) / 9);
        this.imageWidth = W;
    }

    @Override
    protected void init() {
        layout();
        super.init();
        topPos = Math.max(2, (height - imageHeight) / 2);
    }

    private void layout() {
        places = Equipment.bagPlaces(player);
        basinY = HEAD;
        basketY = basinY + 6;
        rowY = basketY + 4;
        invY = basketY + rows * PITCH - 2 + 8 + 6 + 4;
        bagY = places > 0 ? invY + 18 : 0;
        rowsY = places > 0 ? bagY + BOX + 6 : invY + 8;
        invH = rowsY + BOX + 4 + BOX + 8 - invY;
        imageHeight = invY + invH + 4;

        for (Slot slot : menu.slots) {
            int i = slot.index;
            int bx = OFF, by = OFF;
            if (i < menu.size) {
                bx = X + (i % 9) * PITCH;
                by = rowY + (i / 9) * PITCH;
            } else {
                int inv = i - menu.size + 9; // 9-35 puis 0-8 (numérotés ici 36-44)
                if (inv <= 17) {
                    bx = X + (inv - 9) * PITCH;
                    by = rowsY;
                } else if (inv <= 25) {
                    if (places > 0) {
                        bx = X + (inv - 18) * PITCH;
                        by = bagY;
                    }
                } else if (inv >= 36 && inv <= 44) {
                    bx = X + (inv - 36) * PITCH;
                    by = rowsY + BOX + 4;
                }
            }
            slot.x = bx == OFF ? OFF : bx + 2;
            slot.y = by == OFF ? OFF : by + 2;
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (Equipment.bagPlaces(player) != places) {
            layout();
            topPos = Math.max(2, (height - imageHeight) / 2);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x0 = leftPos, y0 = topPos, w = imageWidth, h = imageHeight, r = 10;

        // Carrosserie blanche émaillée (dégradé blanc → gris clair).
        Ui.smoothRound(g, x0, y0, w, 2 * r, r, 0xFFF3F5F7);
        Ui.smoothRound(g, x0, y0 + h - 2 * r, w, 2 * r, r, 0xFFD6DCE1);
        g.fillGradient(x0, y0 + r, x0 + w, y0 + h - r, 0xFFF3F5F7, 0xFFD6DCE1);

        // En-tête : flocon + nom, poignée au milieu, voyant vert et température.
        flake(g, x0 + 13, y0 + 11, BLUE);
        g.drawString(font, Ui.modernBold(freezer ? "Congélateur" : "Frigo"), x0 + 22, y0 + 7, DARK, false);
        Ui.smoothRound(g, x0 + w / 2 - 22, y0 + 9, 44, 4, 2, 0xFFAAB6C0);
        g.fill(x0 + w / 2 - 21, y0 + 12, x0 + w / 2 + 21, y0 + 13, 0x40000000);
        Component temp = Ui.modernBold(freezer ? "−18 °C" : "4 °C");
        int tx = x0 + w - 8 - font.width(temp);
        g.drawString(font, temp, tx, y0 + 7, BLUE, false);
        Ui.smoothRound(g, tx - 8, y0 + 9, 5, 5, 2, 0xFF34C759);

        // Bac : bleu très clair, bord gris, reflet en haut.
        int basketH = rows * PITCH - 2 + 8;
        int bx = x0 + 4, by = y0 + basinY, bw = w - 8, bh = basketH + 12;
        Ui.smoothRound(g, bx, by, bw, bh, 8, 0xFFBFCCD6);
        Ui.smoothRound(g, bx + 2, by + 2, bw - 4, bh - 4, 7, 0xFFDCEAF3);
        g.fillGradient(bx + 4, by + 2, bx + bw - 4, by + 10, 0x80FFFFFF, 0x00FFFFFF);
        // Panier en grillage.
        Ui.smoothRound(g, x0 + X - 4, y0 + basketY, 9 * PITCH + 6, basketH, 6, 0xFFB7C6D2);
        Ui.smoothRound(g, x0 + X - 3, y0 + basketY + 1, 9 * PITCH + 4, basketH - 2, 5, 0xFFD2E0EA);

        // Cadre sombre de l'inventaire.
        Ui.smoothRound(g, x0 + 4, y0 + invY, w - 8, invH, 8, 0xEB121418);
        if (places > 0) g.drawString(font, Ui.modern("Sac"), x0 + X, y0 + bagY - 10, 0xFF9A9EA5, false);

        int selected = menu.size + 27 + player.getInventory().selected;
        for (Slot slot : menu.slots) {
            if (slot.x == OFF || !slot.isActive()) continue;
            int sx = x0 + slot.x - 2, sy = y0 + slot.y - 2;
            if (slot.index < menu.size) wire(g, sx, sy);
            else Ui.smoothRound(g, sx, sy, BOX, BOX, 5, slot.index == selected ? 0x36FFFFFF : 0x14FFFFFF);
        }
    }

    /** Case en grillage : fond clair et fils fins tous les 4 pixels. */
    private static void wire(GuiGraphics g, int x, int y) {
        Ui.smoothRound(g, x, y, BOX, BOX, 4, 0xFF9DB0C0);
        Ui.smoothRound(g, x + 1, y + 1, BOX - 2, BOX - 2, 3, 0xFFEEF4F8);
        for (int k = 4; k < BOX - 1; k += 4) {
            g.fill(x + k, y + 2, x + k + 1, y + BOX - 2, 0x55788FAF);
            g.fill(x + 2, y + k, x + BOX - 2, y + k + 1, 0x55788FAF);
        }
    }

    /** Petit flocon de neige en pixels (9×9), centré sur (cx, cy). */
    private static void flake(GuiGraphics g, int cx, int cy, int c) {
        g.fill(cx, cy - 4, cx + 1, cy + 5, c);
        g.fill(cx - 4, cy, cx + 5, cy + 1, c);
        for (int k = -3; k <= 3; k++) {
            if (k == 0) continue;
            g.fill(cx + k, cy + k, cx + k + 1, cy + k + 1, c);
            g.fill(cx + k, cy - k, cx + k + 1, cy - k + 1, c);
        }
    }

    /** Les aliments rangés au froid sont dessinés bleutés, avec un petit reflet de givre. */
    @Override
    protected void renderSlot(GuiGraphics g, Slot slot) {
        boolean cold = slot.index < menu.size && slot.hasItem();
        if (cold) RenderSystem.setShaderColor(0.70F, 0.84F, 1.0F, 1.0F);
        super.renderSlot(g, slot);
        if (!cold) return;
        g.flush();
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(slot.x + 1, slot.y + 2, slot.x + 4, slot.y + 3, 0xC8FFFFFF);
        g.fill(slot.x + 2, slot.y + 1, slot.x + 3, slot.y + 2, 0x96FFFFFF);
        g.pose().popPose();
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // Pas de titre ni « Inventaire » vanilla : tout est dessiné dans renderBg.
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!slot.isHighlightable()) return;
        int color = slot.index < menu.size ? 0x302F8FD0 : 0x24FFFFFF;
        Ui.smoothRound(g, slot.x - 2, slot.y - 2, BOX, BOX, 5, color);
    }
}
