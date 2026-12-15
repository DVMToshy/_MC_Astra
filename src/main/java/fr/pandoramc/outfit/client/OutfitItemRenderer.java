package fr.pandoramc.outfit.client;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.outfit.OutfitPieceItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Icône des pièces de tenue : la pièce elle-même en 3D, vue de face, cadrée dans la case
 * (le modèle d'item "builtin/entity" règle ensuite la taille en main, au sol, etc.).
 */
public class OutfitItemRenderer extends BlockEntityWithoutLevelRenderer {
    public OutfitItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay) {
        if (!(stack.getItem() instanceof OutfitPieceItem item)) return;
        OutfitModels.Mesh mesh = OutfitModels.mesh(item.piece());
        if (mesh == null) return;
        float[] b = mesh.bounds();
        float size = Math.max(b[3] - b[0], Math.max(b[4] - b[1], b[5] - b[2]));
        if (size <= 0) return;
        float k = 0.9f / size;
        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);
        // Modèle de joueur : y vers le bas et devant vers -z. On le retourne pour le voir de face.
        pose.scale(k, -k, -k);
        pose.translate(-(b[0] + b[3]) / 2, -(b[1] + b[4]) / 2, -(b[2] + b[5]) / 2);
        OutfitModels.renderRest(mesh, pose, buffers, light, overlay);
        pose.popPose();
    }
}
