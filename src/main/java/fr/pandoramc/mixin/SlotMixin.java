package fr.pandoramc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import fr.pandoramc.inventory.Equipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Dans tous les menus (inventaire, coffres...), les cases fermées de l'inventaire du joueur
 * sont cachées et refusent les items.
 */
@Mixin(Slot.class)
public abstract class SlotMixin {
    @Inject(method = "isActive", at = @At("HEAD"), cancellable = true)
    private void pandoramc$hideLocked(CallbackInfoReturnable<Boolean> cir) {
        Slot self = (Slot) (Object) this;
        if (self.container instanceof Inventory inv && Equipment.locked(inv.player, self.getContainerSlot())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
    private void pandoramc$refuseLocked(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        Slot self = (Slot) (Object) this;
        if (self.container instanceof Inventory inv && Equipment.refuses(inv.player, self.getContainerSlot(), stack)) {
            cir.setReturnValue(false);
        }
    }
}
