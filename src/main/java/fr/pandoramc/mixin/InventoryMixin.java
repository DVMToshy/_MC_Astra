package fr.pandoramc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.inventory.Equipment;
import fr.pandoramc.inventory.FullGear;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Les items ramassés ou rangés ne vont jamais dans une case fermée de l'inventaire. */
@Mixin(Inventory.class)
public abstract class InventoryMixin {
    @Inject(method = "getFreeSlot", at = @At("HEAD"), cancellable = true)
    private void pandoramc$freeSlot(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(Equipment.freeSlot((Inventory) (Object) this));
    }

    /** Un sac rempli resté au bout de la souris quand l'écran se ferme : porté, tenu, ou lâché par terre. */
    @Inject(method = "placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;Z)V", at = @At("HEAD"), cancellable = true)
    private void pandoramc$placeFullGear(ItemStack stack, boolean sendPacket, CallbackInfo ci) {
        if (!FullGear.full(stack)) return;
        Inventory self = (Inventory) (Object) this;
        if (!FullGear.keep(self.player, stack)) self.player.drop(stack, false);
        ci.cancel();
    }

    /** Un sac rempli se porte ou se tient dans la seconde main ; un sac vide ne va pas dans les places du sac porté ; un soin ou une munition va d'abord dans sa place réservée. */
    @Inject(method = "add(ILnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
    private void pandoramc$addBag(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (stack.isEmpty()) return;
        Inventory self = (Inventory) (Object) this;
        if (FullGear.full(stack)) {
            cir.setReturnValue(FullGear.keep(self.player, stack));
            return;
        }
        if (slot != -1) return;
        if (Equipment.fitsInBag(stack)) {
            int before = stack.getCount();
            Equipment.fillReserve(self, stack);
            if (stack.isEmpty()) {
                cir.setReturnValue(true);
            } else if (stack.getCount() < before) {
                self.add(-1, stack);
                cir.setReturnValue(true);
            }
            return;
        }
        int free = Equipment.freeOpenSlot(self);
        if (free >= 0) {
            self.items.set(free, stack.copyAndClear());
            self.items.get(free).setPopTime(5);
        }
        cir.setReturnValue(free >= 0);
    }

    @Inject(method = "getSlotWithRemainingSpace", at = @At("HEAD"), cancellable = true)
    private void pandoramc$slotWithSpace(ItemStack stack, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(Equipment.slotWithSpace((Inventory) (Object) this, stack));
    }
}
