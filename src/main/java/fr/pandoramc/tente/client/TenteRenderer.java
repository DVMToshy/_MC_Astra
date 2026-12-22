package fr.pandoramc.tente.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.tente.TenteBlockEntity;
import fr.pandoramc.tente.Tentes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Dessine les meubles installés dans la tente, chacun à son emplacement. */
public class TenteRenderer implements BlockEntityRenderer<TenteBlockEntity> {
    private final BlockRenderDispatcher blocs;

    public TenteRenderer(BlockEntityRendererProvider.Context context) {
        blocs = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(TenteBlockEntity tente, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        pose.pushPose();
        pose.translate(0.5F, 0, 0.5F);
        pose.mulPose(Axis.YP.rotationDegrees(-tente.tour()));
        for (int i = 0; i < tente.emplacements().size(); i++) {
            ItemStack stack = tente.objet(i);
            if (!(stack.getItem() instanceof BlockItem item)) continue;
            Tentes.Emplacement e = tente.emplacements().get(i);
            TenteBlockEntity.Cadre c = TenteBlockEntity.cadre(e, stack);
            pose.pushPose();
            pose.translate((e.x() - 8) / 16, e.y() / 16, (e.z() - 8) / 16);
            pose.mulPose(Axis.YP.rotationDegrees(-e.tour()));
            pose.scale(c.taille(), c.taille(), c.taille());
            pose.translate(-c.x() / 16, 0, -c.z() / 16);
            blocs.renderSingleBlock(item.getBlock().defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            pose.popPose();
        }
        pose.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(TenteBlockEntity tente) {
        return new AABB(tente.getBlockPos()).inflate(3);
    }
}
