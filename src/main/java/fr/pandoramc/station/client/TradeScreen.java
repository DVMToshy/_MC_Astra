package fr.pandoramc.station.client;

import fr.pandoramc.station.StationRecipe;
import fr.pandoramc.station.TradeMenu;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;

/** Écran d'échange d'un PNJ : clic sur une offre = échange (vert : tu as les items). */
public class TradeScreen extends RecipeListScreen<TradeMenu> {
    public TradeScreen(TradeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 18, 5, TradeMenu.INV_Y);
    }

    @Override
    boolean shows(StationRecipe recipe) {
        return recipe.isUsable();
    }

    @Override
    int rowColor(int index, StationRecipe recipe, boolean hovered) {
        if (menu.canAfford(recipe)) return hovered ? 0x6064C864 : 0x3064C864;
        return hovered ? 0x30FFFFFF : 0x14FFFFFF;
    }

    @Override
    String emptyText() {
        return "Ce marchand n'a rien à proposer.";
    }

    @Override
    void onRowClicked(int index) {
        if (minecraft == null || minecraft.gameMode == null) return;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, index);
    }
}
