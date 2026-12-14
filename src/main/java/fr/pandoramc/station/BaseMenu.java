package fr.pandoramc.station;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;

/** Base commune des menus PandoraMC : ajoute l'inventaire du joueur. */
public abstract class BaseMenu extends AbstractContainerMenu {
    /** Côté client : un écran peut masquer l'inventaire du joueur (il reste synchronisé). */
    public boolean slotsShown = true;

    protected BaseMenu(MenuType<?> type, int id) {
        super(type, id);
    }

    /** Ajoute les 27 cases de l'inventaire puis la barre rapide (36 emplacements). */
    protected void addPlayerInventory(Inventory inventory, int x, int y) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new HideableSlot(inventory, col + row * 9 + 9, x + col * 18, y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new HideableSlot(inventory, col, x + col * 18, y + 58));
        }
    }

    private class HideableSlot extends Slot {
        HideableSlot(Inventory inventory, int index, int x, int y) {
            super(inventory, index, x, y);
        }

        @Override
        public boolean isActive() {
            return slotsShown;
        }
    }
}
