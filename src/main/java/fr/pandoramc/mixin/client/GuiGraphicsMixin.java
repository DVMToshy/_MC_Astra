package fr.pandoramc.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.food.Frozen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Les aliments congelés sont dessinés bleutés dans les menus ; le bleu s'efface pendant qu'ils dégèlent. */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsMixin {
    @Shadow
    public abstract void flush();

    private boolean pandoramc$tinted;

    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V",
            at = @At("HEAD"))
    private void pandoramc$frozenStart(@Nullable LivingEntity entity, @Nullable Level level, ItemStack stack, int x, int y, int seed, int guiOffset,
                                       CallbackInfo ci) {
        pandoramc$tinted = false;
        if (stack.isEmpty() || !stack.has(Frozen.UNTIL.get())) return;
        float f = Frozen.amount(stack, level != null ? level : Minecraft.getInstance().level);
        if (f <= 0F) return;
        flush();
        RenderSystem.setShaderColor(1F - 0.40F * f, 1F - 0.20F * f, 1F, 1F);
        pandoramc$tinted = true;
    }

    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V",
            at = @At("RETURN"))
    private void pandoramc$frozenEnd(@Nullable LivingEntity entity, @Nullable Level level, ItemStack stack, int x, int y, int seed, int guiOffset,
                                     CallbackInfo ci) {
        if (!pandoramc$tinted) return;
        flush();
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        pandoramc$tinted = false;
    }
}
