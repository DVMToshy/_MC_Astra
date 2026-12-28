package fr.pandoramc.mob.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mob.Chenille;
import fr.pandoramc.mob.Rat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;

/** Dessine le rat, le mulot, le raton laveur et la chenille : une texture par pelage, et une mort animée (pas de bascule). */
public class RatRenderer extends MobRenderer<Rat, RatModel> {
    private final ResourceLocation[] textures;
    /** Un modèle par pelage, ou un seul pour tous. */
    private final RatModel[] models;

    /** {@code id} : dossier des textures et fichier du modèle ; {@code colors} : les pelages, dans l'ordre. */
    public RatRenderer(EntityRendererProvider.Context context, String id, String[] colors, float shadow) {
        this(context, id, colors, new String[] {id}, shadow);
    }

    /** {@code modelIds} : le fichier du modèle de chaque pelage. */
    public RatRenderer(EntityRendererProvider.Context context, String id, String[] colors, String[] modelIds, float shadow) {
        super(context, new RatModel(modelIds[0]), shadow);
        models = new RatModel[modelIds.length];
        models[0] = model;
        for (int i = 1; i < models.length; i++) models[i] = new RatModel(modelIds[i]);
        for (RatModel m : models) if (m.glows()) {
            addLayer(new Glow(this));
            break;
        }
        textures = new ResourceLocation[colors.length];
        for (int i = 0; i < colors.length; i++) {
            textures[i] = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/entity/" + id + "/" + colors[i] + ".png");
        }
    }

    @Override
    public void render(Rat entity, float yaw, float partialTick, PoseStack poseStack, MultiBufferSource buffer, int light) {
        model = models[Math.min(entity.getVariant(), models.length - 1)];
        // De loin, un modèle plus simple suffit (jamais dans les menus).
        double loin = 22 * Math.max(0.6F, entity.getScale());
        model.finesse = entity.previewAnim == null && entityRenderDispatcher.distanceToSqr(entity) > loin * loin ? 1 : 0;
        super.render(entity, yaw, partialTick, poseStack, buffer, light);
    }

    @Override
    public ResourceLocation getTextureLocation(Rat entity) {
        return textures[entity.getVariant() % textures.length];
    }

    /** La chenille qui monte le long d'un bac a le ventre contre la paroi. */
    @Override
    protected void setupRotations(Rat entity, PoseStack poseStack, float bob, float yBodyRot, float partialTick, float scale) {
        super.setupRotations(entity, poseStack, bob, yBodyRot, partialTick, scale);
        if (entity instanceof Chenille c && c.pente(partialTick) > 0) poseStack.mulPose(Axis.XP.rotationDegrees(90 * c.pente(partialTick)));
    }

    /** Les animaux de Minecraft basculent sur le côté en mourant ; lui a sa propre animation. */
    @Override
    protected float getFlipDegrees(Rat entity) {
        return 0F;
    }

    /** Taches lumineuses (chenille luisante), qui s'éteignent peu à peu à sa mort. */
    private static class Glow extends RenderLayer<Rat, RatModel> {
        Glow(RenderLayerParent<Rat, RatModel> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, Rat entity,
                           float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                           float netHeadYaw, float headPitch) {
            float bright = entity.deathTime > 0 ? 1F - (entity.deathTime + partialTick) / 50F : 1F;
            if (bright <= 0F || entity.isInvisible() || !getParentModel().glows()) return;
            int v = Math.min(255, (int) (bright * 255F));
            int color = 0xFF000000 | (v << 16) | (v << 8) | v;
            getParentModel().renderGlow(poseStack, buffer.getBuffer(RenderType.eyes(getTextureLocation(entity))), color);
        }
    }
}
