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
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Dessine le Veilleur : ses couleurs (standard, noir), des yeux qui brillent, une mort animée (pas de bascule),
 * et un museau rouge pendant un moment après une morsure mortelle.
 */
public class VeilleurRenderer extends MobRenderer<Veilleur, VeilleurModel> {
    /** Une texture par couleur, dans l'ordre des couleurs du monstre. */
    private static final ResourceLocation[] TEXTURES = {texture("standard"), texture("noir")};
    /** Les mêmes, museau et crocs couverts de sang. */
    private static final ResourceLocation[] BLOODY = {texture("standard_sang"), texture("noir_sang")};

    public VeilleurRenderer(EntityRendererProvider.Context context) {
        super(context, new VeilleurModel(), 0.9F);
        addLayer(new Glow(this));
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/veilleur/" + name + ".png");
    }

    @Override
    public ResourceLocation getTextureLocation(Veilleur entity) {
        int color = Mth.clamp(entity.getVariant(), 0, TEXTURES.length - 1);
        return entity.bloodStart >= 0 && entity.previewAnim == null ? BLOODY[color] : TEXTURES[color];
    }

    /** Sous une porte, il est dessiné exactement là où l'animation le veut (voir {@link Veilleur#doorOffset}). */
    @Override
    public Vec3 getRenderOffset(Veilleur entity, float partialTicks) {
        return entity.doorOffset(partialTicks);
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
