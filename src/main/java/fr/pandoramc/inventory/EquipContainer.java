package fr.pandoramc.inventory;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Les 5 cases d'équipement vues comme un coffre, pour le menu d'inventaire.
 * On relit l'attachement du joueur à chaque fois : il est recréé au chargement de la sauvegarde.
 */
public class EquipContainer implements Container {
    private final Player player;

    public EquipContainer(Player player) {
        this.player = player;
    }

    private ItemStackHandler handler() {
        return Equipment.handler(player);
    }

    @Override
    public int getContainerSize() {
        return Equipment.Kind.values().length;
    }

    @Override
    public boolean isEmpty() {
        ItemStackHandler h = handler();
        for (int i = 0; i < h.getSlots(); i++) if (!h.getStackInSlot(i).isEmpty()) return false;
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return handler().getStackInSlot(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack current = handler().getStackInSlot(slot);
        if (current.isEmpty() || amount <= 0) return ItemStack.EMPTY;
        ItemStack rest = current.copy();
        ItemStack taken = rest.split(amount);
        handler().setStackInSlot(slot, rest.isEmpty() ? ItemStack.EMPTY : rest);
        return taken;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack current = handler().getStackInSlot(slot);
        handler().setStackInSlot(slot, ItemStack.EMPTY);
        return current;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        handler().setStackInSlot(slot, stack);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public void setChanged() {}

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {
        ItemStackHandler h = handler();
        for (int i = 0; i < h.getSlots(); i++) h.setStackInSlot(i, ItemStack.EMPTY);
    }
}
