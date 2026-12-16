package fr.pandoramc.food;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Frigo : ses 27 cases, puis l'inventaire du joueur (9-35 puis 0-8, comme le coffre fouillé).
 * Les places des cases sont décidées par l'écran (FridgeScreen).
 */
public class FridgeMenu extends AbstractContainerMenu {
    private final Container box;

    /** Côté client : une boîte vide, remplie par le serveur. */
    public FridgeMenu(int id, Inventory inventory) {
        this(id, inventory, new SimpleContainer(Fridges.SIZE));
    }

    public FridgeMenu(int id, Inventory inventory, Container box) {
        super(Fridges.MENU.get(), id);
        this.box = box;
        box.startOpen(inventory.player);
        for (int i = 0; i < Fridges.SIZE; i++) addSlot(new Slot(box, i, 0, 0));
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
    }

    /** Maj + clic : du frigo vers l'inventaire, ou de l'inventaire vers le frigo. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        boolean moved = index < Fridges.SIZE
                ? moveItemStackTo(stack, Fridges.SIZE, slots.size(), true)
                : moveItemStackTo(stack, 0, Fridges.SIZE, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return box.stillValid(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        box.stopOpen(player);
    }
}
