package fr.pandoramc.imprimante;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Imprimante : case 0 = papier vierge (seulement du papier), case 1 = impressions (on peut seulement y prendre),
 * puis l'inventaire du joueur (9-35 puis 0-8). Les places des cases sont décidées par l'écran (PrinterScreen).
 */
public class PrinterMenu extends AbstractContainerMenu {
    public static final int PAPER = 0, OUT = 1, SIZE = 2;
    private final Container box;

    /** Côté client : une boîte vide, remplie par le serveur. */
    public static PrinterMenu client(int id, Inventory inventory) {
        return new PrinterMenu(id, inventory, new SimpleContainer(SIZE));
    }

    public static boolean isBlankPaper(ItemStack stack) {
        return stack.is(Items.PAPER);
    }

    public PrinterMenu(int id, Inventory inventory, Container box) {
        super(Printers.MENU.get(), id);
        this.box = box;
        box.startOpen(inventory.player);
        addSlot(new Slot(box, PAPER, 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return isBlankPaper(stack);
            }
        });
        addSlot(new Slot(box, OUT, 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }
        });
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
    }

    /** Maj + clic : impressions / papier vers l'inventaire ; papier de l'inventaire vers la case papier. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        boolean moved;
        if (index < SIZE) moved = moveItemStackTo(stack, SIZE, slots.size(), true);
        else if (isBlankPaper(stack)) moved = moveItemStackTo(stack, PAPER, PAPER + 1, false);
        else return ItemStack.EMPTY;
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
