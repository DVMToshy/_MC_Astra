package fr.pandoramc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.inventory.Equipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Les items ramassés ou rangés ne vont jamais dans une case fermée de l'inventaire. */
@Mixin(Inventory.class)
public abstract class InventoryMixin {
    @Inject(method = "getFreeSlot", at = @At("HEAD"), cancellable = true)
    private void pandoramc$freeSlot(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(Equipment.freeSlot((Inventory) (Object) this));
    }

    @Inject(method = "getSlotWithRemainingSpace", at = @At("HEAD"), cancellable = true)
    private void pandoramc$slotWithSpace(ItemStack stack, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(Equipment.slotWithSpace((Inventory) (Object) this, stack));
    }
}
