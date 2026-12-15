package fr.pandoramc.inventory;

import java.util.function.BooleanSupplier;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Une case d'équipement (cagoule, collier, gilet, sac, montre) du menu d'inventaire.
 * La case du sac refuse un sac trop petit pour ce qu'il y a dedans, et ne se vide pas
 * tant que ses places sont occupées.
 */
public class EquipSlot extends Slot {
    /** Vrai quand l'inventaire créatif de Minecraft est ouvert (réglé côté client). */
    public static BooleanSupplier creativeScreenOpen = () -> false;

    private final Player owner;
    public final Equipment.Kind kind;

    public EquipSlot(Container container, int index, Player owner) {
        super(container, index, -2000, -2000);
        this.owner = owner;
        this.kind = Equipment.Kind.values()[index];
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        if (Equipment.kindOf(stack) != kind) return false;
        return kind != Equipment.Kind.SAC || Equipment.places(stack) >= Equipment.bagNeeded(owner);
    }

    @Override
    public boolean mayPickup(Player player) {
        if (kind != Equipment.Kind.SAC) return true;
        // On peut échanger le sac contre un sac assez grand, ou le retirer s'il est vide.
        return Equipment.places(player.containerMenu.getCarried()) >= Equipment.bagNeeded(player);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    /** Cachée dans l'inventaire créatif de Minecraft (onglets d'items), qui ne sait pas où la placer. */
    @Override
    public boolean isActive() {
        return !(owner.level().isClientSide && creativeScreenOpen.getAsBoolean());
    }
}
