package fr.pandoramc.mob.client;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mob.Veilleur;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;

/**
 * Dessine le Veilleur : des yeux qui brillent, une mort animée (pas de bascule),
 * et un museau rouge pendant un moment après une morsure mortelle.
 */
public class VeilleurRenderer extends MobRenderer<Veilleur, VeilleurModel> {
    private static final ResourceLocation TEXTURE = texture("standard");
    /** La même, museau et crocs couverts de sang. */
    private static final ResourceLocation BLOODY = texture("standard_sang");

    public VeilleurRenderer(EntityRendererProvider.Context context) {
        super(context, new VeilleurModel(), 0.9F);
        addLayer(new Glow(this));
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/veilleur/" + name + ".png");
    }

    @Override
    public ResourceLocation getTextureLocation(Veilleur entity) {
        return entity.bloodStart >= 0 && entity.previewAnim == null ? BLOODY : TEXTURE;
    }

    /** Les monstres de Minecraft basculent sur le côté en mourant ; lui a sa propre animation. */
    @Override
    protected float getFlipDegrees(Veilleur entity) {
        return 0F;
    }

    /** Yeux lumineux, qui s'éteignent peu à peu quand il meurt. */
    private static class Glow extends RenderLayer<Veilleur, VeilleurModel> {
        Glow(RenderLayerParent<Veilleur, VeilleurModel> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, Veilleur entity,
                           float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                           float netHeadYaw, float headPitch) {
            float bright = entity.deathTime > 0 ? 1F - (entity.deathTime + partialTick) / 50F : 1F;
            if (bright <= 0F) return;
            int v = Math.min(255, (int) (bright * 255F));
            int color = 0xFF000000 | (v << 16) | (v << 8) | v;
            getParentModel().renderGlow(poseStack, buffer.getBuffer(RenderType.eyes(getTextureLocation(entity))), color);
        }
    }
}
