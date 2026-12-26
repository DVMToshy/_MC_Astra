package fr.pandoramc.cadre.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.cadre.CadreBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;

/** Contour de sélection d'un cadre debout : il suit le cadre penché et tourné, au lieu d'un escalier de pixels. */
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT)
public final class CadreContour {
    private CadreContour() {}

    @SubscribeEvent
    public static void onHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || event.isCanceled()) return;
        BlockPos pos = event.getTarget().getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (!(state.getBlock() instanceof CadreBlock) || state.getValue(CadreBlock.MUR)) return;
        event.setCanceled(true);
        Vec3 o = Vec3.atLowerCornerOf(pos).add(state.getOffset(mc.level, pos)).subtract(event.getCamera().getPosition());
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(o.x + 0.5, o.y, o.z + 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-CadreBlock.angle(state)));
        pose.scale(1 / 16F, 1 / 16F, 1 / 16F);
        pose.translate(-8, 0, -8);
        VertexConsumer lignes = event.getMultiBufferSource().getBuffer(RenderType.lines());
        // Le cadre, puis sa béquille (pixels du modèle, voir cadre_photo.bbmodel).
        boite(pose, lignes, 0.05F, 6.6F, 22.5F, 0.7, 0, 4.4, 15.3, 12.3, 6.65);
        boite(pose, lignes, 0.3F, 14.1F, -22.5F, 6.85, 0.3, 13.35, 9.15, 9.05, 14.15);
        pose.popPose();
    }

    /** Boîte penchée de « angle » autour de l'axe x qui passe par (y, z). */
    private static void boite(PoseStack pose, VertexConsumer lignes, float y, float z, float angle,
                              double x1, double y1, double z1, double x2, double y2, double z2) {
        pose.pushPose();
        pose.translate(0, y, z);
        pose.mulPose(Axis.XP.rotationDegrees(angle));
        pose.translate(0, -y, -z);
        LevelRenderer.renderLineBox(pose, lignes, x1, y1, z1, x2, y2, z2, 0, 0, 0, 0.4F);
        pose.popPose();
    }
}
