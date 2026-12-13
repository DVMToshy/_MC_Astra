package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.ConfigMenu;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Écran avec une liste de recettes qui défile (molette), sans limite de nombre.
 * Chaque ligne : jusqu'à 4 items donnés → jusqu'à 4 items obtenus.
 */
abstract class RecipeListScreen<M extends AbstractContainerMenu & ConfigMenu> extends AbstractContainerScreen<M> {
    static final int ROW_H = 22;
    static final int ROW_W = 198;
    private static final int OUT_X = 108;

    private final int listX;
    private final int listY;
    private final int rows;
    private int scroll = 0;

    RecipeListScreen(M menu, Inventory inventory, Component title, int listY, int rows, int inventoryY) {
        super(menu, inventory, title);
        imageWidth = 230;
        imageHeight = inventoryY + 82;
        this.listX = 8;
        this.listY = listY;
        this.rows = rows;
        inventoryLabelX = 34;
        inventoryLabelY = inventoryY - 11;
    }

    /** La recette doit-elle apparaître dans la liste ? */
    abstract boolean shows(StationRecipe recipe);

    /** Couleur de fond d'une ligne. */
    abstract int rowColor(int index, StationRecipe recipe, boolean hovered);

    /** Clic sur une ligne (index dans la liste complète des recettes). */
    void onRowClicked(int index) {}

    /** Texte affiché quand la liste est vide. */
    abstract String emptyText();

    List<Integer> visible() {
        List<Integer> list = new ArrayList<>();
        var recipes = menu.config().recipes;
        for (int i = 0; i < recipes.size(); i++) if (shows(recipes.get(i))) list.add(i);
        return list;
    }

    private int maxScroll(int count) {
        return Math.max(0, count - rows);
    }

    /** Ligne sous la souris, en position dans la liste filtrée (-1 = aucune). */
    private int hoveredRow(double mouseX, double mouseY, int count) {
        int x = (int) mouseX - leftPos - listX;
        int y = (int) mouseY - topPos - listY;
        if (x < 0 || x >= ROW_W || y < 0 || y >= rows * ROW_H) return -1;
        int row = y / ROW_H + scroll;
        return row < count ? row : -1;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        Ui.panel(g, leftPos, topPos, imageWidth, imageHeight);
        for (Slot slot : menu.slots) {
            if (slot.isActive()) Ui.slot(g, leftPos + slot.x, topPos + slot.y);
        }

        List<Integer> list = visible();
        scroll = Math.clamp(scroll, 0, maxScroll(list.size()));
        int x0 = leftPos + listX;
        int y0 = topPos + listY;
        g.fill(x0 - 1, y0 - 1, x0 + ROW_W + 1, y0 + rows * ROW_H, 0x30000000);
        int hovered = hoveredRow(mouseX, mouseY, list.size());
        for (int r = 0; r < rows && r + scroll < list.size(); r++) {
            int index = list.get(r + scroll);
            StationRecipe recipe = menu.config().recipes.get(index);
            int y = y0 + r * ROW_H;
            g.fill(x0, y, x0 + ROW_W, y + ROW_H - 1, rowColor(index, recipe, r + scroll == hovered));
            for (int i = 0; i < StationRecipe.INPUTS; i++) drawItem(g, recipe.inputs[i], x0 + 3 + i * 18, y + 3);
            Ui.arrow(g, x0 + 77, y + 3, 0);
            for (int i = 0; i < StationRecipe.OUTPUTS; i++) drawItem(g, recipe.outputs[i], x0 + OUT_X + i * 18, y + 3);
        }

        // Barre de défilement.
        int max = maxScroll(list.size());
        if (max > 0) {
            int trackH = rows * ROW_H - 1;
            int barH = Math.max(12, trackH * rows / list.size());
            int barY = y0 + (trackH - barH) * scroll / max;
            g.fill(x0 + ROW_W + 3, y0, x0 + ROW_W + 6, y0 + trackH, 0x30FFFFFF);
            g.fill(x0 + ROW_W + 3, barY, x0 + ROW_W + 6, barY + barH, 0xA0FFFFFF);
        }
    }

    private void drawItem(GuiGraphics g, ItemStack stack, int x, int y) {
        if (stack.isEmpty()) return;
        g.renderItem(stack, x, y);
        g.renderItemDecorations(font, stack, x, y);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 8, 6, Ui.TEXT, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, Ui.MUTED, false);
        if (visible().isEmpty()) {
            g.drawString(font, emptyText(), listX + 6, listY + 6, Ui.MUTED, false);
            g.drawString(font, "Un admin peut le configurer :", listX + 6, listY + 18, Ui.MUTED, false);
            g.drawString(font, "accroupi + clic droit, main vide.", listX + 6, listY + 28, Ui.MUTED, false);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        List<Integer> list = visible();
        int row = hoveredRow(mouseX, mouseY, list.size());
        if (row >= 0) {
            StationRecipe recipe = menu.config().recipes.get(list.get(row));
            int x = leftPos + listX;
            int y = topPos + listY + (row - scroll) * ROW_H;
            for (int i = 0; i < StationRecipe.INPUTS; i++) {
                tooltip(g, recipe.inputs[i], x + 3 + i * 18, y + 3, mouseX, mouseY);
            }
            for (int i = 0; i < StationRecipe.OUTPUTS; i++) {
                tooltip(g, recipe.outputs[i], x + OUT_X + i * 18, y + 3, mouseX, mouseY);
            }
        }
        renderTooltip(g, mouseX, mouseY);
    }

    private void tooltip(GuiGraphics g, ItemStack stack, int x, int y, int mouseX, int mouseY) {
        if (!stack.isEmpty() && mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
            g.renderTooltip(font, stack, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            List<Integer> list = visible();
            int row = hoveredRow(mouseX, mouseY, list.size());
            if (row >= 0) {
                onRowClicked(list.get(row));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = maxScroll(visible().size());
        if (max > 0 && scrollY != 0) {
            scroll = Math.clamp(scroll - (int) Math.signum(scrollY), 0, max);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
