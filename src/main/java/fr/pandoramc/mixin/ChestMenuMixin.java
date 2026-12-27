package fr.pandoramc.mixin;

import fr.pandoramc.inventory.HandSlot;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Les coffres montrent aussi le sac rempli tenu dans la seconde main, pour l'y ranger ou l'en sortir. */
@Mixin(ChestMenu.class)
public abstract class ChestMenuMixin extends AbstractContainerMenu {
    protected ChestMenuMixin(MenuType<?> type, int containerId) {
        super(type, containerId);
    }

    @Inject(method = "<init>(Lnet/minecraft/world/inventory/MenuType;ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/Container;I)V", at = @At("TAIL"))
    private void pandoramc$addHand(MenuType<?> type, int containerId, Inventory inventory, Container container, int rows, CallbackInfo ci) {
        this.addSlot(new HandSlot(inventory, this));
    }
}
