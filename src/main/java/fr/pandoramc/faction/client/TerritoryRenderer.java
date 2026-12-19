package fr.pandoramc.faction.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.faction.FactionModel;
import fr.pandoramc.faction.Factions;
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
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Montre les territoires des factions (et la sélection en cours) à qui tient le délimiteur de territoire. */
public final class TerritoryRenderer {
    private static final double RANGE = 192;

    private TerritoryRenderer() {}

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        FactionClient.clear();
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        ItemStack wand = player.getMainHandItem().is(Factions.WAND.get()) ? player.getMainHandItem()
                : player.getOffhandItem().is(Factions.WAND.get()) ? player.getOffhandItem() : null;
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

        FactionModel.State state = FactionClient.admin;
        if (state != null) {
            for (FactionModel.Territory t : state.territories) {
                if (!t.dim.equals(dim)) continue;
                double cx = Math.max(t.x1, Math.min(t.x2 + 1, player.getX()));
                double cz = Math.max(t.z1, Math.min(t.z2 + 1, player.getZ()));
                if (Math.abs(cx - player.getX()) > RANGE || Math.abs(cz - player.getZ()) > RANGE) continue;
                FactionModel.Faction f = state.faction(t.faction);
                int rgb = f == null ? 0xFFFFFF : f.color;
                float r = (rgb >> 16 & 255) / 255F, g = (rgb >> 8 & 255) / 255F, b = (rgb & 255) / 255F;
                LevelRenderer.renderLineBox(pose, lines, new AABB(t.x1, lo, t.z1, t.x2 + 1, hi, t.z2 + 1), r, g, b, 1F);
                for (double y = lo + 5; y < hi; y += 5) {
                    LevelRenderer.renderLineBox(pose, lines, new AABB(t.x1, y, t.z1, t.x2 + 1, y, t.z2 + 1), r, g, b, 0.5F);
                }
            }
        }

        BlockPos first = wand.get(Factions.WAND_CORNER.get());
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
