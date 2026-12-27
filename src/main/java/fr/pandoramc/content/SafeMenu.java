package fr.pandoramc.content;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Menu du coffre-fort ouvert : ses 9 cases (carré 3×3), puis l'inventaire du joueur.
 * Les cases du joueur ont les mêmes numéros que dans son inventaire RP (9-35 rangées et sac, 36-44 barre rapide) ;
 * les places fermées (sans sac) sont cachées par {@link fr.pandoramc.mixin.SlotMixin}.
 */
public class SafeMenu extends AbstractContainerMenu {
    public static final int SIZE = 9;
    private final Container safe;

    /** Côté client : le contenu arrive du serveur. */
    public SafeMenu(int id, Inventory inventory) {
        this(id, inventory, new SimpleContainer(SIZE));
    }

    public SafeMenu(int id, Inventory inventory, Container safe) {
        super(ContentDoors.SAFE_MENU.get(), id);
        checkContainerSize(safe, SIZE);
        this.safe = safe;
        safe.startOpen(inventory.player);
        for (int i = 0; i < SIZE; i++) addSlot(new Slot(safe, i, 0, 0));
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
        addSlot(new fr.pandoramc.inventory.HandSlot(inventory, this));
    }

    /** Maj + clic : du coffre vers l'inventaire, ou de l'inventaire vers le coffre. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < SIZE) {
            if (!moveItemStackTo(stack, SIZE, slots.size(), true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, 0, SIZE, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return safe.stillValid(player);
    }

    /** Le dernier joueur qui ferme l'écran referme la porte (voir DoorBlockEntity). */
    @Override
    public void removed(Player player) {
        super.removed(player);
        safe.stopOpen(player);
    }
}
