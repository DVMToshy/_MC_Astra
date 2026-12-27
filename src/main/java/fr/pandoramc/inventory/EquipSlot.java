package fr.pandoramc.inventory;

import java.util.function.BooleanSupplier;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Une case d'équipement (cagoule, collier, gilet, sac, montre) du menu d'inventaire.
 * Le sac part avec son contenu quand on le retire, et le rend quand on le remet.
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
        return Equipment.kindOf(stack) == kind;
    }

    /** Un clic du joueur (pas la synchronisation, qui passe par {@link #set}). */
    @Override
    public void setByPlayer(ItemStack stack, ItemStack old) {
        if (kind == Equipment.Kind.SAC) Equipment.pack(owner, getItem());
        super.setByPlayer(stack, old);
        if (kind == Equipment.Kind.SAC) Equipment.unpack(owner, stack);
    }

    @Override
    public ItemStack remove(int amount) {
        if (kind == Equipment.Kind.SAC) Equipment.pack(owner, getItem());
        return super.remove(amount);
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
