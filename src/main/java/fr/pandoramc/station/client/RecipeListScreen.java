package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.ConfigMenu;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Écran avec une liste de recettes qui défile (molette), sans limite de nombre.
 * Chaque ligne s'agrandit toute seule quand une recette a beaucoup d'items.
 * Les sous-classes choisissent où dessiner les items donnés et reçus.
 */
abstract class RecipeListScreen<M extends AbstractContainerMenu & ConfigMenu> extends AbstractContainerScreen<M> {
    static final int CELL = 18;

    final int listX;
    final int listY;
    final int listW;
    final int listH;
    /** Défilement, en pixels (adouci à l'affichage). */
    private float scroll = 0;
    private float shownScroll = 0;
    long openedAt;

    RecipeListScreen(M menu, Inventory inventory, Component title, int width, int height,
                     int listX, int listY, int listW, int listH, int inventoryX, int inventoryY) {
        super(menu, inventory, title);
        imageWidth = width;
        imageHeight = height;
        this.listX = listX;
        this.listY = listY;
        this.listW = listW;
        this.listH = listH;
        inventoryLabelX = inventoryX;
        inventoryLabelY = inventoryY - 11;
    }

    @Override
    protected void init() {
        super.init();
        if (openedAt == 0) openedAt = Util.getMillis();
    }

    int titleX() {
        return 8;
    }

    int titleY() {
        return 6;
    }

    /** La recette doit-elle apparaître dans la liste ? */
    abstract boolean shows(StationRecipe recipe);

    /** Couleur de fond d'une ligne. */
    abstract int rowColor(int index, StationRecipe recipe, boolean hovered);

    /** Position (dans la ligne) et nombre de colonnes des items donnés et reçus. */
    int inputsX() {
        return 3;
    }

    int inputCols() {
        return 4;
    }

    int outputsX() {
        return 108;
    }

    int outputCols() {
        return 4;
    }

    /** Position de la flèche dans la ligne (-1 = pas de flèche). */
    int arrowX() {
        return 77;
    }

    /** La flèche de cette ligne est-elle animée (recette en cours) ? */
    boolean arrowRunning(int index) {
        return false;
    }

    int minRowH() {
        return 22;
    }

    /** Dessins en plus dans une ligne (ex. bouton « Acheter »). */
    void drawRowExtra(GuiGraphics g, int index, StationRecipe recipe, int x, int y, int h, boolean hovered,
                      int mouseX, int mouseY) {}

    /** Clic sur une ligne ; {@code relX}/{@code relY} sont relatifs au coin de la ligne. */
    boolean onRowClicked(int index, int relX, int relY, int rowH, boolean shift) {
        return false;
    }

    // --- Disposition -------------------------------------------------------------------

    private static int lines(int count, int cols) {
        return Math.max(1, (count + cols - 1) / cols);
    }

    int rowHeight(StationRecipe recipe) {
        int lines = Math.max(lines(recipe.inputs.size(), inputCols()), lines(recipe.outputs.size(), outputCols()));
        return Math.max(minRowH(), lines * CELL + 4);
    }

    List<Integer> visible() {
        List<Integer> list = new ArrayList<>();
        var recipes = menu.config().recipes;
        for (int i = 0; i < recipes.size(); i++) if (shows(recipes.get(i))) list.add(i);
        return list;
    }

    private int totalHeight(List<Integer> list) {
        int total = 0;
        for (int index : list) total += rowHeight(menu.config().recipes.get(index)) + 1;
        return total;
    }

    private int maxScroll(List<Integer> list) {
        return Math.max(0, totalHeight(list) - listH);
    }

    /** Fait défiler la liste pour que la recette {@code index} soit visible. */
    void scrollTo(int index) {
        int top = 0;
        for (int i : visible()) {
            int h = rowHeight(menu.config().recipes.get(i)) + 1;
            if (i == index) {
                if (top < scroll) scroll = top;
                else if (top + h > scroll + listH) scroll = top + h - listH;
                return;
            }
            top += h;
        }
    }

    /** Ligne sous la souris : {index, haut de la ligne relatif à la liste, hauteur} ou null. */
    private int[] hoveredRow(double mouseX, double mouseY) {
        int x = (int) mouseX - leftPos - listX;
        int y = (int) mouseY - topPos - listY;
        if (x < 0 || x >= listW || y < 0 || y >= listH) return null;
        int top = -Math.round(shownScroll);
        for (int index : visible()) {
            int h = rowHeight(menu.config().recipes.get(index));
            if (y >= top && y < top + h) return new int[] {index, top, h};
            top += h + 1;
        }
        return null;
    }

    // --- Dessin -------------------------------------------------------------------------

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        Ui.panel(g, leftPos, topPos, imageWidth, imageHeight);
        Ui.accent(g, leftPos + titleX(), topPos + titleY() + 10, font.width(title), openedAt);
        for (Slot slot : menu.slots) {
            if (slot.isActive()) Ui.slot(g, leftPos + slot.x, topPos + slot.y);
        }

        List<Integer> list = visible();
        if (list.isEmpty()) return;
        int max = maxScroll(list);
        scroll = Math.clamp(scroll, 0, max);
        shownScroll += (scroll - shownScroll) * 0.4F;
        if (Math.abs(scroll - shownScroll) < 0.5F) shownScroll = scroll;

        int x0 = leftPos + listX;
        int y0 = topPos + listY;
        int[] hovered = hoveredRow(mouseX, mouseY);
        g.enableScissor(x0, y0, x0 + listW, y0 + listH);
        int y = y0 - Math.round(shownScroll);
        for (int index : list) {
            StationRecipe recipe = menu.config().recipes.get(index);
            int h = rowHeight(recipe);
            if (y + h >= y0 && y < y0 + listH) {
                boolean isHovered = hovered != null && hovered[0] == index;
                g.fill(x0, y, x0 + listW, y + h, rowColor(index, recipe, isHovered));
                drawItems(g, recipe.inputs, x0 + inputsX(), y + 2 + (h - 4 - CELL * lines(recipe.inputs.size(), inputCols())) / 2, inputCols());
                if (arrowX() >= 0) Ui.arrow(g, x0 + arrowX(), y + (h - 16) / 2, 0, arrowRunning(index));
                drawItems(g, recipe.outputs, x0 + outputsX(), y + 2 + (h - 4 - CELL * lines(recipe.outputs.size(), outputCols())) / 2, outputCols());
                drawRowExtra(g, index, recipe, x0, y, h, isHovered, mouseX, mouseY);
            }
            y += h + 1;
        }
        g.disableScissor();

        // Barre de défilement.
        if (max > 0) {
            int total = totalHeight(list);
            int barH = Math.max(12, listH * listH / total);
            int barY = y0 + Math.round((listH - barH) * shownScroll / max);
            g.fill(x0 + listW + 2, y0, x0 + listW + 4, y0 + listH, 0x18FFFFFF);
            g.fill(x0 + listW + 2, barY, x0 + listW + 4, barY + barH, 0x80FFFFFF);
        }
    }

    private void drawItems(GuiGraphics g, List<ItemStack> stacks, int x, int y, int cols) {
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            int ix = x + (i % cols) * CELL;
            int iy = y + (i / cols) * CELL + 1;
            g.renderItem(stack, ix, iy);
            g.renderItemDecorations(font, stack, ix, iy);
        }
    }

    /** Item de la liste sous la souris (null = aucun). */
    private ItemStack hoveredItem(int mouseX, int mouseY) {
        int[] row = hoveredRow(mouseX, mouseY);
        if (row == null) return null;
        StationRecipe recipe = menu.config().recipes.get(row[0]);
        int x = mouseX - leftPos - listX;
        int y = mouseY - topPos - listY - row[1];
        ItemStack found = find(recipe.inputs, x - inputsX(), y - 2 - (row[2] - 4 - CELL * lines(recipe.inputs.size(), inputCols())) / 2, inputCols());
        if (found != null) return found;
        return find(recipe.outputs, x - outputsX(), y - 2 - (row[2] - 4 - CELL * lines(recipe.outputs.size(), outputCols())) / 2, outputCols());
    }

    private static ItemStack find(List<ItemStack> stacks, int x, int y, int cols) {
        if (x < 0 || y < 0 || x >= cols * CELL) return null;
        int i = (y / CELL) * cols + x / CELL;
        return i < stacks.size() ? stacks.get(i) : null;
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleX(), titleY(), Ui.TEXT, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, Ui.MUTED, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ItemStack stack = hoveredItem(mouseX, mouseY);
        if (stack != null) g.renderTooltip(font, stack, mouseX, mouseY);
        else renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int[] row = hoveredRow(mouseX, mouseY);
            if (row != null) {
                int relX = (int) mouseX - leftPos - listX;
                int relY = (int) mouseY - topPos - listY - row[1];
                if (onRowClicked(row[0], relX, relY, row[2], Screen.hasShiftDown())) return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int x = (int) mouseX - leftPos - listX;
        int y = (int) mouseY - topPos - listY;
        boolean overList = x >= 0 && x < listW + 6 && y >= 0 && y < listH;
        if (overList && scrollY != 0) {
            int max = maxScroll(visible());
            if (max > 0) {
                scroll = Math.clamp(scroll - (float) scrollY * 20F, 0F, max);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Petit son de clic d'interface. */
    void clickSound() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }
}
