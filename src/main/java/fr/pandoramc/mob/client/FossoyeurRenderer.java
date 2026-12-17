package fr.pandoramc.mob.client;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mob.Fossoyeur;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;

/** Dessine le Fossoyeur : une texture par couleur, des yeux qui brillent, et une mort animée (pas de bascule). */
public class FossoyeurRenderer extends MobRenderer<Fossoyeur, FossoyeurModel> {
    private static final ResourceLocation[] TEXTURES = {
            texture("standard"), texture("blesse"), texture("mute"), texture("cendre")};

    public FossoyeurRenderer(EntityRendererProvider.Context context) {
        super(context, new FossoyeurModel(), 0.9F);
        addLayer(new Glow(this));
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/fossoyeur/" + name + ".png");
    }

    @Override
    public ResourceLocation getTextureLocation(Fossoyeur entity) {
        return TEXTURES[entity.getVariant() % TEXTURES.length];
    }

    /** Les monstres de Minecraft basculent sur le côté en mourant ; lui a sa propre animation. */
    @Override
    protected float getFlipDegrees(Fossoyeur entity) {
        return 0F;
    }

    /** Yeux lumineux, qui s'éteignent peu à peu quand il meurt. */
    private static class Glow extends RenderLayer<Fossoyeur, FossoyeurModel> {
        Glow(RenderLayerParent<Fossoyeur, FossoyeurModel> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, Fossoyeur entity,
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
