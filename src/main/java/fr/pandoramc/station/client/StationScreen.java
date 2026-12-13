package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.station.StationConfig;
import fr.pandoramc.station.StationMenu;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Écran joueur d'une station : liste des recettes à gauche, machine ou aide à droite. */
public class StationScreen extends AbstractContainerScreen<StationMenu> {
    private static final int LIST_X = 6;
    private static final int LIST_Y = 18;
    private static final int ROW_W = 106;
    private static final int ROW_H = 20;

    public StationScreen(StationMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 284;
        imageHeight = 186;
        inventoryLabelX = StationMenu.INV_X;
        inventoryLabelY = StationMenu.INV_Y - 11;
    }

    /** Index des recettes affichées (celles qui ont une sortie). */
    private List<Integer> visibleRecipes() {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < menu.config.recipes.size(); i++) {
            StationRecipe recipe = menu.config.recipes.get(i);
            if (menu.config.isMachine() ? recipe.isUsableByMachine() : recipe.isUsable()) list.add(i);
        }
        return list;
    }

    private int hoveredRow(double mouseX, double mouseY, int rows) {
        int x = (int) mouseX - leftPos - LIST_X;
        int y = (int) mouseY - topPos - LIST_Y;
        if (x < 0 || x >= ROW_W || y < 0) return -1;
        int row = y / ROW_H;
        return row < rows ? row : -1;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        // Infobulle des items de la liste.
        List<Integer> recipes = visibleRecipes();
        int row = hoveredRow(mouseX, mouseY, recipes.size());
        if (row >= 0) {
            StationRecipe recipe = menu.config.recipes.get(recipes.get(row));
            int rx = leftPos + LIST_X;
            int ry = topPos + LIST_Y + row * ROW_H;
            for (int i = 0; i < StationRecipe.INPUTS; i++) {
                ItemStack stack = recipe.inputs[i];
                if (!stack.isEmpty() && inside(mouseX, mouseY, rx + 2 + i * 18, ry + 2)) {
                    g.renderTooltip(font, stack, mouseX, mouseY);
                }
            }
            if (inside(mouseX, mouseY, rx + 86, ry + 2)) g.renderTooltip(font, recipe.output, mouseX, mouseY);
        }
        renderTooltip(g, mouseX, mouseY);
    }

    private static boolean inside(int mouseX, int mouseY, int x, int y) {
        return mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        StationGui.panel(g, leftPos, topPos, imageWidth, imageHeight);
        for (Slot slot : menu.slots) {
            if (slot.isActive()) StationGui.slot(g, leftPos + slot.x, topPos + slot.y);
        }

        // Liste des recettes.
        List<Integer> recipes = visibleRecipes();
        int hovered = hoveredRow(mouseX, mouseY, recipes.size());
        g.fill(leftPos + LIST_X - 1, topPos + LIST_Y - 1, leftPos + LIST_X + ROW_W + 1,
                topPos + LIST_Y + StationConfig.MAX_RECIPES * ROW_H + 1, 0xFF8B8B8B);
        for (int row = 0; row < recipes.size(); row++) {
            int index = recipes.get(row);
            StationRecipe recipe = menu.config.recipes.get(index);
            int x = leftPos + LIST_X;
            int y = topPos + LIST_Y + row * ROW_H;
            int color;
            if (menu.config.isMachine()) {
                color = index == menu.activeRecipe() ? 0xFFA8D8A8 : 0xFFB8B8B8;
            } else if (menu.canAfford(recipe)) {
                color = row == hovered ? 0xFFE0FFE0 : 0xFFC8E8C8;
            } else {
                color = row == hovered ? 0xFFE8C8C8 : 0xFFB8B8B8;
            }
            g.fill(x, y, x + ROW_W, y + ROW_H - 1, color);
            for (int i = 0; i < StationRecipe.INPUTS; i++) {
                ItemStack stack = recipe.inputs[i];
                if (stack.isEmpty()) continue;
                g.renderItem(stack, x + 2 + i * 18, y + 2);
                g.renderItemDecorations(font, stack, x + 2 + i * 18, y + 2);
            }
            g.drawString(font, "→", x + 62, y + 6, 0xFF404040, false);
            g.renderItem(recipe.output, x + 86, y + 2);
            g.renderItemDecorations(font, recipe.output, x + 86, y + 2);
        }

        if (menu.config.isMachine()) {
            StationGui.arrow(g, leftPos + StationMenu.INPUT_X + 58, topPos + StationMenu.MACHINE_Y, menu.progress());
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 8, 6, 0xFF404040, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFF404040, false);
        int x = StationMenu.INV_X + 2;
        boolean empty = visibleRecipes().isEmpty();
        if (menu.config.isMachine()) {
            g.drawString(font, "Pose les items d'une recette", x, 58, 0xFF404040, false);
            g.drawString(font, "à gauche, puis attends.", x, 69, 0xFF404040, false);
            int active = menu.activeRecipe();
            if (active >= 0) {
                int seconds = menu.config.recipes.get(active).seconds;
                g.drawString(font, "En cours : " + menu.progress() + " % (" + seconds + " s)", x, 80, 0xFF206020, false);
            }
        } else {
            g.drawString(font, "Clique sur une offre", x, 24, 0xFF404040, false);
            g.drawString(font, "pour échanger.", x, 35, 0xFF404040, false);
            g.drawString(font, "Vert : tu as les items.", x, 52, 0xFF206020, false);
            g.drawString(font, "Gris : il en manque.", x, 63, 0xFF606060, false);
        }
        if (empty) {
            g.drawString(font, "Aucune recette.", LIST_X + 4, LIST_Y + 4, 0xFF404040, false);
            g.drawString(font, "Un admin peut", LIST_X + 4, LIST_Y + 16, 0xFF404040, false);
            g.drawString(font, "la configurer :", LIST_X + 4, LIST_Y + 26, 0xFF404040, false);
            g.drawString(font, "accroupi +", LIST_X + 4, LIST_Y + 36, 0xFF404040, false);
            g.drawString(font, "clic droit.", LIST_X + 4, LIST_Y + 46, 0xFF404040, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!menu.config.isMachine() && button == 0) {
            List<Integer> recipes = visibleRecipes();
            int row = hoveredRow(mouseX, mouseY, recipes.size());
            if (row >= 0 && minecraft != null && minecraft.gameMode != null) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, recipes.get(row));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
