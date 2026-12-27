package fr.pandoramc.inventory;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * La seconde main dans les coffres et autres rangements, seulement pour un sac (ou gilet) rempli :
 * sans elle, on ne pourrait ni le ranger dans un coffre ni l'en sortir. Placée par l'écran (ReserveSlots).
 */
public class HandSlot extends Slot {
    private final AbstractContainerMenu menu;

    public HandSlot(Inventory inventory, AbstractContainerMenu menu) {
        super(inventory, FullGear.OFFHAND, -10000, -10000);
        this.menu = menu;
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        return FullGear.full(stack);
    }

    @Override
    public boolean mayPickup(Player player) {
        return FullGear.full(getItem());
    }

    /** Montrée quand on tient un sac rempli, dans la main ou au bout de la souris. */
    @Override
    public boolean isActive() {
        return FullGear.full(hasItem() ? getItem() : menu.getCarried());
    }
}
