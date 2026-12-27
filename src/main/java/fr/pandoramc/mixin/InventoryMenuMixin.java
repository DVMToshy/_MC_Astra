package fr.pandoramc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.inventory.EquipContainer;
import fr.pandoramc.inventory.EquipSlot;
import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.inventory.FullGear;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Ajoute au menu d'inventaire du joueur les 5 cases d'équipement (index 46 à 50),
 * et Maj + clic sur un de ces équipements le range directement dans sa case.
 * Maj + clic sur un sac (ou une cartouchière, un gilet à poches) porté le range dans l'inventaire,
 * ou dans la seconde main s'il est rempli.
 */
@Mixin(InventoryMenu.class)
public abstract class InventoryMenuMixin extends AbstractContainerMenu {
    protected InventoryMenuMixin(MenuType<?> type, int containerId) {
        super(type, containerId);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void pandoramc$addEquipment(Inventory inventory, boolean active, Player owner, CallbackInfo ci) {
        EquipContainer container = new EquipContainer(owner);
        for (int k = 0; k < Equipment.Kind.values().length; k++) {
            this.addSlot(new EquipSlot(container, k, owner));
        }
    }

    @Inject(method = "quickMoveStack", at = @At("HEAD"), cancellable = true)
    private void pandoramc$quickEquip(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        if (index > 45 && index < this.slots.size() && this.slots.get(index) instanceof EquipSlot worn
                && Equipment.storage(worn.getItem())) {
            // Rempli : dans la seconde main si elle est libre, sinon il reste porté.
            if (FullGear.fullOnceRemoved(player, worn.getItem())) {
                if (player.getInventory().getItem(FullGear.OFFHAND).isEmpty()) {
                    player.getInventory().setItem(FullGear.OFFHAND, worn.remove(1));
                } else {
                    FullGear.warn(player);
                }
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
            int free = Equipment.freeOpenSlot(player.getInventory());
            if (free >= 0 && worn.hasItem()) player.getInventory().setItem(free, worn.remove(1));
            cir.setReturnValue(ItemStack.EMPTY);
            return;
        }
        if (index < 9 || index > 45 || index >= this.slots.size()) return;
        Slot from = this.slots.get(index);
        ItemStack stack = from.getItem();
        Equipment.Kind kind = Equipment.kindOf(stack);
        if (kind == null) return;
        for (Slot slot : this.slots) {
            if (slot instanceof EquipSlot equip && equip.kind == kind) {
                if (equip.hasItem() || !equip.mayPlace(stack)) return;
                equip.setByPlayer(stack.split(1));
                from.setChanged();
                cir.setReturnValue(ItemStack.EMPTY);
                return;
            }
        }
    }
}
