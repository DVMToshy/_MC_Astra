package fr.pandoramc.cadre.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.cadre.CadreBlock;
import fr.pandoramc.cadre.Cadres;
import fr.pandoramc.cadre.Cadres.Boite;
import fr.pandoramc.cadre.Cadres.Tirage;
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
        Tirage t = CadreBlock.tirage(mc.level, pos);
        List<Boite> boites = Cadres.MODELES.get(t.modele(false));
        if (boites == null) return;
        event.setCanceled(true);
        Vec3 o = Vec3.atLowerCornerOf(pos).add(state.getOffset(mc.level, pos)).subtract(event.getCamera().getPosition());
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(o.x + 0.5, o.y, o.z + 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-CadreBlock.angle(state)));
        pose.scale(1 / 16F, 1 / 16F, 1 / 16F);
        pose.scale(t.taille(), t.taille(), t.taille());
        pose.translate(-8, 0, -8);
        VertexConsumer lignes = event.getMultiBufferSource().getBuffer(RenderType.lines());
        for (Boite b : boites) boite(pose, lignes, b);   // le cadre, puis sa béquille
        pose.popPose();
    }

    private static void boite(PoseStack pose, VertexConsumer lignes, Boite b) {
        pose.pushPose();
        pose.translate(0, b.py(), b.pz());
        pose.mulPose(Axis.XP.rotationDegrees((float) b.angle()));
        pose.translate(0, -b.py(), -b.pz());
        LevelRenderer.renderLineBox(pose, lignes, b.x1() - 0.05, b.y1(), b.z1() - 0.05, b.x2() + 0.05, b.y2() + 0.05, b.z2() + 0.05, 0, 0, 0, 0.4F);
        pose.popPose();
    }
}
