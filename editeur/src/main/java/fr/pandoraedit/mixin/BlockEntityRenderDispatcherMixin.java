package fr.pandoraedit.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoraedit.Offsets;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/** Les blocs dessinés à part (coffre-fort, PC...) suivent aussi le décalage. */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {
    @Unique
    private int pandoraedit$pushed;

    @Inject(method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V", at = @At("HEAD"), require = 0)
    private void pandoraedit$push(BlockEntity entity, float partialTick, PoseStack poseStack, MultiBufferSource buffers, CallbackInfo ci) {
        Vec3 o = entity.getLevel() == null ? null : Offsets.offset(entity.getLevel(), entity.getBlockPos(), entity.getBlockState());
        if (o != null) {
            poseStack.pushPose();
            poseStack.translate(o.x, o.y, o.z);
            pandoraedit$pushed++;
        }
    }

    @Inject(method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V", at = @At("RETURN"), require = 0)
    private void pandoraedit$pop(BlockEntity entity, float partialTick, PoseStack poseStack, MultiBufferSource buffers, CallbackInfo ci) {
        Vec3 o = entity.getLevel() == null ? null : Offsets.offset(entity.getLevel(), entity.getBlockPos(), entity.getBlockState());
        if (o != null && pandoraedit$pushed > 0) {
            poseStack.popPose();
            pandoraedit$pushed--;
        }
    }
}
