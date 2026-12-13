package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.ConfigMenu;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Écran avec une liste de recettes qui défile (molette), sans limite de nombre.
 * Les sous-classes choisissent où dessiner les items donnés et reçus dans chaque ligne.
 */
abstract class RecipeListScreen<M extends AbstractContainerMenu & ConfigMenu> extends AbstractContainerScreen<M> {
    final int listX;
    final int listY;
    final int rows;
    final int rowW;
    final int rowH;
    private int scroll = 0;

    RecipeListScreen(M menu, Inventory inventory, Component title, int width, int height,
                     int listX, int listY, int rows, int rowW, int rowH, int inventoryX, int inventoryY) {
        super(menu, inventory, title);
        imageWidth = width;
        imageHeight = height;
        this.listX = listX;
        this.listY = listY;
        this.rows = rows;
        this.rowW = rowW;
        this.rowH = rowH;
        inventoryLabelX = inventoryX;
        inventoryLabelY = inventoryY - 11;
    }

    /** La recette doit-elle apparaître dans la liste ? */
    abstract boolean shows(StationRecipe recipe);

    /** Couleur de fond d'une ligne. */
    abstract int rowColor(int index, StationRecipe recipe, boolean hovered);

    /** Lignes de texte quand la liste est vide. */
    abstract String[] emptyText();

    /** Position (dans la ligne) des items donnés et reçus ; -1 pour la flèche = pas de flèche. */
    int inputsX() {
        return 3;
    }

    int outputsX() {
        return 108;
    }

    int arrowX() {
        return 77;
    }

    /** Dessins en plus dans une ligne (ex. bouton « Acheter »). */
    void drawRowExtra(GuiGraphics g, int index, StationRecipe recipe, int x, int y, boolean hovered,
                      int mouseX, int mouseY) {}

    /** Clic sur une ligne ; {@code relX}/{@code relY} sont relatifs au coin de la ligne. */
    boolean onRowClicked(int index, int relX, int relY, boolean shift) {
        return false;
    }

    List<Integer> visible() {
        List<Integer> list = new ArrayList<>();
        var recipes = menu.config().recipes;
        for (int i = 0; i < recipes.size(); i++) if (shows(recipes.get(i))) list.add(i);
        return list;
    }

    private int maxScroll(int count) {
        return Math.max(0, count - rows);
    }

    /** Fait défiler la liste pour que la recette {@code index} soit visible. */
    void scrollTo(int index) {
        int pos = visible().indexOf(index);
        if (pos < 0) return;
        if (pos < scroll) scroll = pos;
        else if (pos >= scroll + rows) scroll = pos - rows + 1;
    }

    /** Ligne sous la souris, en position dans la liste filtrée (-1 = aucune). */
    private int hoveredRow(double mouseX, double mouseY, int count) {
        int x = (int) mouseX - leftPos - listX;
        int y = (int) mouseY - topPos - listY;
        if (x < 0 || x >= rowW || y < 0 || y >= rows * rowH) return -1;
        int row = y / rowH + scroll;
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
        g.fill(x0 - 1, y0 - 1, x0 + rowW + 1, y0 + rows * rowH, 0x30000000);
        int hovered = hoveredRow(mouseX, mouseY, list.size());
        int itemY = (rowH - 16) / 2;
        for (int r = 0; r < rows && r + scroll < list.size(); r++) {
            int index = list.get(r + scroll);
            StationRecipe recipe = menu.config().recipes.get(index);
            int y = y0 + r * rowH;
            boolean isHovered = r + scroll == hovered;
            g.fill(x0, y, x0 + rowW, y + rowH - 1, rowColor(index, recipe, isHovered));
            for (int i = 0; i < StationRecipe.INPUTS; i++) {
                drawItem(g, recipe.inputs[i], x0 + inputsX() + i * 18, y + itemY);
            }
            if (arrowX() >= 0) Ui.arrow(g, x0 + arrowX(), y + itemY, 0);
            for (int i = 0; i < StationRecipe.OUTPUTS; i++) {
                drawItem(g, recipe.outputs[i], x0 + outputsX() + i * 18, y + itemY);
            }
            drawRowExtra(g, index, recipe, x0, y, isHovered, mouseX, mouseY);
        }

        // Barre de défilement.
        int max = maxScroll(list.size());
        if (max > 0) {
            int trackH = rows * rowH - 1;
            int barH = Math.max(12, trackH * rows / list.size());
            int barY = y0 + (trackH - barH) * scroll / max;
            g.fill(x0 + rowW + 2, y0, x0 + rowW + 5, y0 + trackH, 0x30FFFFFF);
            g.fill(x0 + rowW + 2, barY, x0 + rowW + 5, barY + barH, 0xA0FFFFFF);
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
            String[] lines = emptyText();
            for (int i = 0; i < lines.length; i++) {
                g.drawString(font, lines[i], listX + 6, listY + 6 + i * 11, Ui.MUTED, false);
            }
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
            int y = topPos + listY + (row - scroll) * rowH + (rowH - 16) / 2;
            for (int i = 0; i < StationRecipe.INPUTS; i++) {
                tooltip(g, recipe.inputs[i], x + inputsX() + i * 18, y, mouseX, mouseY);
            }
            for (int i = 0; i < StationRecipe.OUTPUTS; i++) {
                tooltip(g, recipe.outputs[i], x + outputsX() + i * 18, y, mouseX, mouseY);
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
                int relX = (int) mouseX - leftPos - listX;
                int relY = (int) mouseY - topPos - listY - (row - scroll) * rowH;
                if (onRowClicked(list.get(row), relX, relY, Screen.hasShiftDown())) return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = maxScroll(visible().size());
        int x = (int) mouseX - leftPos - listX;
        int y = (int) mouseY - topPos - listY;
        boolean overList = x >= 0 && x < rowW + 6 && y >= 0 && y < rows * rowH;
        if (max > 0 && scrollY != 0 && overList) {
            scroll = Math.clamp(scroll - (int) Math.signum(scrollY), 0, max);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Petit son de clic d'interface. */
    void clickSound() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }
}
