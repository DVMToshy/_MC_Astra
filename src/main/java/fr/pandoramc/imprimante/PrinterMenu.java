package fr.pandoramc.imprimante;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Imprimante : case 0 = papier vierge (seulement du papier), case 1 = impressions (on peut seulement y prendre),
 * case 2 = cartouches d'encre, puis l'inventaire du joueur (9-35 puis 0-8). Les places des cases sont décidées
 * par l'écran (PrinterScreen). Les données synchronisées disent l'encre restante, le PC relié en Bluetooth et
 * les terminaux proches auxquels on peut la relier (boutons 0 à 3).
 */
public class PrinterMenu extends AbstractContainerMenu {
    public static final int PAPER = 0, OUT = 1, INK = 2, SIZE = 3;
    /** Données : encre (0-20), reliée (0/1), décalage du PC relié (x, y, z), nombre de terminaux proches, puis 4 × (x, y, z). */
    public static final int DATA = 18, MAX_NEAR = 4;
    private final Container box;
    private final ContainerData data;

    /** Côté client : une boîte vide, remplie par le serveur. */
    public static PrinterMenu client(int id, Inventory inventory) {
        return new PrinterMenu(id, inventory, new SimpleContainer(SIZE), new SimpleContainerData(DATA));
    }

    public static boolean isBlankPaper(ItemStack stack) {
        return stack.is(Items.PAPER);
    }

    public static boolean isInk(ItemStack stack) {
        return stack.is(fr.pandoramc.document.Documents.CARTOUCHE.get());
    }

    public PrinterMenu(int id, Inventory inventory, Container box, ContainerData data) {
        super(Printers.MENU.get(), id);
        this.box = box;
        this.data = data;
        addDataSlots(data);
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
        addSlot(new Slot(box, INK, 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return isInk(stack);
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
        else if (isInk(stack)) moved = moveItemStackTo(stack, INK, INK + 1, false);
        else return ItemStack.EMPTY;
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    public int ink() {
        return data.get(0);
    }

    public boolean linked() {
        return data.get(1) != 0;
    }

    /** Décalage du PC relié par rapport à l'imprimante. */
    public int[] link() {
        return new int[] {data.get(2), data.get(3), data.get(4)};
    }

    public int nearCount() {
        return Math.min(MAX_NEAR, data.get(5));
    }

    public int[] near(int i) {
        return new int[] {data.get(6 + i * 3), data.get(7 + i * 3), data.get(8 + i * 3)};
    }

    /** Bouton « Connecter » sur le terminal proche n° {@code id}. */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (box instanceof Printers.Box b && player instanceof net.minecraft.server.level.ServerPlayer sp) return Printers.connect(sp, b, id);
        return false;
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
