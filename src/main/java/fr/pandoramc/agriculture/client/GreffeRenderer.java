package fr.pandoramc.agriculture.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.GreffeBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Table de greffe : les graines couchées devant la boîte de culture, le donneur qui tourne au-dessus pendant la greffe. */
public class GreffeRenderer implements BlockEntityRenderer<GreffeBlockEntity> {
    public GreffeRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(GreffeBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        if (be.semence().isEmpty() && be.donneur().isEmpty()) return;
        int clair = LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos().above());
        float t = be.getLevel().getGameTime() % 24000 + partialTick;
        boolean marche = be.etape() == GreffeBlockEntity.Etape.EN_COURS && be.courant();
        boolean fini = be.etape() == GreffeBlockEntity.Etape.FINI;
        // Fini : les graines sont debout sur la boîte, à la place du donneur.
        if (fini) dessine(be, be.semence(), ps, buffer, clair, overlay, 16, 18.2F + Mth.sin(t * 0.1F) * 0.4F, 7, t * 3, 0);
        else dessine(be, be.semence(), ps, buffer, clair, overlay, 20.6F, 14.1F, 3.4F, 20, 90);
        dessine(be, be.donneur(), ps, buffer, clair, overlay, 16, marche ? 18 + Mth.sin(t * 0.2F) * 0.5F : 17.2F, 7, marche ? t * 9 : 0, 0);
    }

    private static void dessine(GreffeBlockEntity be, ItemStack s, PoseStack ps, MultiBufferSource buffer, int clair, int overlay, float x, float y, float z, float tour, float couche) {
        if (s.isEmpty()) return;
        BlockPos o = BlockPos.ZERO;
        Vec3 v = BacBlock.monde(be.getBlockState(), o, x, y, z);
        ps.pushPose();
        ps.translate(v.x, v.y, v.z);
        ps.mulPose(Axis.YP.rotationDegrees(tour - 90 * BacBlock.tours(be.getBlockState())));
        ps.mulPose(Axis.XP.rotationDegrees(couche));
        ps.scale(0.42F, 0.42F, 0.42F);
        Minecraft.getInstance().getItemRenderer().renderStatic(s, ItemDisplayContext.FIXED, clair, overlay, ps, buffer, be.getLevel(), 0);
        ps.popPose();
    }
}
