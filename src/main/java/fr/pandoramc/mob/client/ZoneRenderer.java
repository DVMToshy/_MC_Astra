package fr.pandoramc.mob.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.mob.Mobs;
import fr.pandoramc.mob.Zones;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Montre les zones anti-spawn (et la sélection en cours) à qui tient le délimiteur de zone. */
public final class ZoneRenderer {
    private static final double RANGE = 192;

    private ZoneRenderer() {}

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        ItemStack wand = player.getMainHandItem().is(Mobs.ZONE_WAND.get()) ? player.getMainHandItem()
                : player.getOffhandItem().is(Mobs.ZONE_WAND.get()) ? player.getOffhandItem() : null;
        if (wand == null) return;

        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        String dim = mc.level.dimension().location().toString();
        double py = Math.floor(player.getY());
        double lo = py - 6, hi = py + 14;

        for (Zones.Zone z : Zones.zones()) {
            if (!z.dim().equals(dim)) continue;
            double cx = Math.max(z.x1(), Math.min(z.x2() + 1, player.getX()));
            double cz = Math.max(z.z1(), Math.min(z.z2() + 1, player.getZ()));
            if (Math.abs(cx - player.getX()) > RANGE || Math.abs(cz - player.getZ()) > RANGE) continue;
            Zones.Category c = Zones.category(z.category());
            int rgb = c == null ? 0xFFFFFF : c.color();
            float r = (rgb >> 16 & 255) / 255F, g = (rgb >> 8 & 255) / 255F, b = (rgb & 255) / 255F;
            AABB box = new AABB(z.x1(), lo, z.z1(), z.x2() + 1, hi, z.z2() + 1);
            LevelRenderer.renderLineBox(pose, lines, box, r, g, b, 1F);
            // Quelques traits horizontaux en plus pour bien voir le bord.
            for (double y = lo + 5; y < hi; y += 5) {
                LevelRenderer.renderLineBox(pose, lines, new AABB(z.x1(), y, z.z1(), z.x2() + 1, y, z.z2() + 1), r, g, b, 0.5F);
            }
        }

        BlockPos first = wand.get(Zones.WAND_CORNER.get());
        if (first != null) {
            LevelRenderer.renderLineBox(pose, lines, new AABB(first).inflate(0.02), 1F, 1F, 1F, 1F);
            HitResult hit = mc.hitResult;
            if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
                BlockPos second = bh.getBlockPos();
                AABB sel = new AABB(Math.min(first.getX(), second.getX()), lo, Math.min(first.getZ(), second.getZ()),
                        Math.max(first.getX(), second.getX()) + 1, hi, Math.max(first.getZ(), second.getZ()) + 1);
                LevelRenderer.renderLineBox(pose, lines, sel, 1F, 1F, 1F, 0.8F);
            }
        }
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }
}
