package fr.pandoramc.epave.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.content.GiantBlocks;
import fr.pandoramc.epave.EpaveBlock;
import fr.pandoramc.epave.EpaveBlock.Ouvrant;
import fr.pandoramc.epave.EpaveBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.phys.AABB;

/** Dessine les pièces d'une épave pendant qu'elles s'ouvrent ou se ferment (au repos, elles font partie du bloc). */
public class EpaveRenderer implements BlockEntityRenderer<EpaveBlockEntity> {
    public EpaveRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(EpaveBlockEntity e, float partiel, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (e.getLevel() == null || !(e.getBlockState().getBlock() instanceof EpaveBlock block)) return;
        for (Ouvrant o : block.ouvrants()) {
            float k = e.ouverture(o, partiel);
            if (k < 0) continue;
            List<BakedQuad> faces = new ArrayList<>();
            EpaveModel.faces(Minecraft.getInstance().getModelManager().getModel(ModelResourceLocation.standalone(o.modele())),
                    EpaveModel.place(e.getBlockState(), o, echelle(block), k), faces);
            VertexConsumer sortie = buffers.getBuffer(RenderType.cutout());
            for (BakedQuad q : faces) {
                float ombre = e.getLevel().getShade(q.getDirection(), q.isShade());
                sortie.putBulkData(pose.last(), q, ombre, ombre, ombre, 1F, light, overlay);
            }
        }
    }

    private static float echelle(EpaveBlock block) {
        for (var s : GiantBlocks.SCALES.entrySet()) if (s.getKey().get() == block) return s.getValue();
        return 1;
    }

    @Override
    public AABB getRenderBoundingBox(EpaveBlockEntity e) {
        return new AABB(e.getBlockPos()).inflate(4.5);
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}
