package fr.pandoramc.food;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import java.util.function.BooleanSupplier;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Frigo (27 cases) ou congélateur (9) : ses cases, puis l'inventaire du joueur (9-35 puis 0-8, comme le coffre fouillé).
 * Les places des cases sont décidées par l'écran (FridgeScreen).
 */
public class FridgeMenu extends AbstractContainerMenu {
    private final Container box;
    /** Nombre de cases du frigo (27) ou du congélateur (9). */
    public final int size;

    /** Côté client : une boîte vide, remplie par le serveur. */
    public static FridgeMenu fridge(int id, Inventory inventory) {
        return new FridgeMenu(Fridges.MENU.get(), id, inventory, new SimpleContainer(Fridges.SIZE), () -> true);
    }

    public static FridgeMenu bigFridge(int id, Inventory inventory) {
        return new FridgeMenu(Fridges.DOUBLE_MENU.get(), id, inventory, new SimpleContainer(Fridges.DOUBLE_SIZE), () -> true);
    }

    public static FridgeMenu freezer(int id, Inventory inventory) {
        return new FridgeMenu(Fridges.FREEZER_MENU.get(), id, inventory, new SimpleContainer(Fridges.FREEZER_SIZE), () -> true);
    }

    /** 1 = un générateur allumé à portée fait marcher le frigo, 0 = pas de courant (envoyé à l'écran). */
    private final DataSlot power;

    public FridgeMenu(MenuType<?> type, int id, Inventory inventory, Container box, BooleanSupplier powered) {
        super(type, id);
        this.box = box;
        this.power = addDataSlot(new DataSlot() {
            private int value = 1;

            @Override
            public int get() {
                if (!inventory.player.level().isClientSide) value = powered.getAsBoolean() ? 1 : 0;
                return value;
            }

            @Override
            public void set(int v) {
                value = v;
            }
        });
        this.size = box.getContainerSize();
        box.startOpen(inventory.player);
        for (int i = 0; i < size; i++) addSlot(new Slot(box, i, 0, 0));
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
        addSlot(new fr.pandoramc.inventory.HandSlot(inventory, this));
    }

    /** Le frigo a-t-il du courant (générateur allumé à portée) ? */
    public boolean powered() {
        return power.get() != 0;
    }

    /** Maj + clic : du frigo vers l'inventaire, ou de l'inventaire vers le frigo. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        boolean moved = index < size
                ? moveItemStackTo(stack, size, slots.size(), true)
                : moveItemStackTo(stack, 0, size, false);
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
