package fr.pandoramc.loot;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Coffre ouvert après une fouille : ses cases (3 à 18) puis l'inventaire du joueur (mêmes numéros que SafeMenu).
 * La graine {@link #seed} sert à l'écran pour éparpiller les cases au hasard, autrement à chaque fouille.
 */
public class LootMenu extends AbstractContainerMenu {
    public final int size;
    public final long seed;
    private final Container box;

    /** Côté client : la taille et la graine arrivent avec l'ouverture. */
    public LootMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, new SimpleContainer(Math.max(1, Math.min(Loot.MAX_SLOTS, buf.readVarInt()))), buf.readLong());
    }

    public LootMenu(int id, Inventory inventory, Container box, long seed) {
        super(LootNetwork.MENU.get(), id);
        this.size = box.getContainerSize();
        this.seed = seed;
        this.box = box;
        box.startOpen(inventory.player);
        for (int i = 0; i < size; i++) addSlot(new Slot(box, i, 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false; // on ne range rien dans un coffre fouillé
            }
        });
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem() || index >= size) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (!moveItemStackTo(stack, size, slots.size(), true)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    /** Bouton 0 = « Tout prendre » (le loot d'abord, la poussière ensuite). */
    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (button != 0) return false;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < size; i++) {
                Slot slot = slots.get(i);
                if (!slot.hasItem()) continue;
                boolean dust = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(slot.getItem().getItem()).equals(Loot.DUST);
                if (dust != (pass == 1)) continue;
                ItemStack stack = slot.getItem();
                moveItemStackTo(stack, size, slots.size(), true);
                if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
                else slot.setChanged();
            }
        }
        broadcastChanges();
        return true;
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
