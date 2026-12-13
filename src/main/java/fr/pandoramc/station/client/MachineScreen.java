package fr.pandoramc.station.client;

import fr.pandoramc.station.MachineMenu;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** Écran joueur d'une station : 4 entrées → 4 sorties, avancement, liste des recettes possibles. */
public class MachineScreen extends RecipeListScreen<MachineMenu> {
    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 64, 3, MachineMenu.INV_Y);
    }

    @Override
    boolean shows(StationRecipe recipe) {
        return recipe.isUsableByMachine();
    }

    @Override
    int rowColor(int index, StationRecipe recipe, boolean hovered) {
        if (index == menu.activeRecipe()) return 0x4064C864;
        return hovered ? 0x30FFFFFF : 0x18FFFFFF;
    }

    @Override
    String emptyText() {
        return "Cette station n'a pas de recette.";
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        super.renderBg(g, partialTick, mouseX, mouseY);
        Ui.arrow(g, leftPos + 86, topPos + MachineMenu.MACHINE_Y + 9, menu.progress());
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        super.renderLabels(g, mouseX, mouseY);
        int active = menu.activeRecipe();
        if (active >= 0 && active < menu.config().recipes.size()) {
            int seconds = menu.config().recipes.get(active).seconds;
            g.drawString(font, menu.progress() + " %", 168, MachineMenu.MACHINE_Y + 6, Ui.TEXT, false);
            g.drawString(font, seconds + " s", 168, MachineMenu.MACHINE_Y + 18, Ui.MUTED, false);
        } else {
            g.drawString(font, "En attente", 168, MachineMenu.MACHINE_Y + 12, Ui.MUTED, false);
        }
    }
}
