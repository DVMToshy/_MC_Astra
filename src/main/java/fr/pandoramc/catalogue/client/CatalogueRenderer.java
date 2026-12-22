package fr.pandoramc.catalogue.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.catalogue.CatalogueBlockEntity;
import fr.pandoramc.comptes.Ledgers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Les « photos » du catalogue posé : ses quatre premiers articles, à plat dans les cadres de la double page. */
public class CatalogueRenderer implements BlockEntityRenderer<CatalogueBlockEntity> {
    /** Centre des cadres (pixels du modèle, voir catalogue.py et art.py) : x, dessus de la page, z. */
    private static final float[][] CADRES = {{12.91F, 1F, 10.2F}, {12.91F, 1F, 6.51F}, {6.56F, 1.06F, 10.2F}, {6.56F, 1.06F, 6.51F}};
    private static final float TAILLE = 1.75F;
    private final ItemRenderer items;

    public CatalogueRenderer(BlockEntityRendererProvider.Context context) {
        this.items = context.getItemRenderer();
    }

    @Override
    public void render(CatalogueBlockEntity book, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        List<ItemStack> list = book.showcase();
        if (list.isEmpty()) return;
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-Ledgers.yRot(book.getBlockState())));
        pose.translate(-0.5, 0, -0.5);
        pose.scale(1 / 16F, 1 / 16F, 1 / 16F);
        for (int i = 0; i < list.size() && i < CADRES.length; i++) {
            if (list.get(i).isEmpty()) continue;
            float[] c = CADRES[i];
            pose.pushPose();
            pose.translate(c[0], c[1] + 0.05F, c[2]);
            // Couché sur la page, lisible depuis l'avant du livre, et aplati comme une image imprimée.
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            pose.scale(TAILLE, TAILLE, 0.02F);
            items.renderStatic(list.get(i), ItemDisplayContext.GUI, light, overlay, pose, buffers, book.getLevel(), i);
            pose.popPose();
        }
        pose.popPose();
    }

    @Override
    public int getViewDistance() {
        return 24;
    }
}
