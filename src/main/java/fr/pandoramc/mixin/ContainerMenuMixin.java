package fr.pandoramc.mixin;

import fr.pandoramc.inventory.EquipSlot;
import fr.pandoramc.inventory.FullGear;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Les touches 1 à 9 n'envoient pas un sac rempli dans la barre rapide (Minecraft ne vérifie pas cette case). */
@Mixin(AbstractContainerMenu.class)
public abstract class ContainerMenuMixin {
    @Shadow
    @Final
    public NonNullList<Slot> slots;

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void pandoramc$noFullGearInHotbar(int slotId, int button, ClickType type, Player player, CallbackInfo ci) {
        if (type != ClickType.SWAP || button < 0 || button > 8 || slotId < 0 || slotId >= slots.size()) return;
        Slot slot = slots.get(slotId);
        ItemStack stack = slot.getItem();
        if (slot instanceof EquipSlot ? FullGear.fullOnceRemoved(player, stack) : FullGear.full(stack)) ci.cancel();
    }
}
