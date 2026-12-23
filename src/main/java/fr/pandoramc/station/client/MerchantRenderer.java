package fr.pandoramc.station.client;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.outfit.client.OutfitLayer;
import fr.pandoramc.station.MerchantNpc;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Dessine le PNJ marchand avec le modèle d'un joueur (bras larges ou fins).
 * Le skin peut être un skin de base, celui d'un joueur ou une image trouvée sur internet.
 */
public class MerchantRenderer extends HumanoidMobRenderer<MerchantNpc, PlayerModel<MerchantNpc>> {
    private final PlayerModel<MerchantNpc> wide;
    private final PlayerModel<MerchantNpc> slim;

    public MerchantRenderer(EntityRendererProvider.Context context) {
        super(context, new MerchantModel(context.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        this.wide = getModel();
        this.slim = new MerchantModel(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        // Tenues mises dans ses emplacements d'armure.
        addLayer(new OutfitLayer<>(this, npc -> SkinCache.slim(npc.skinSource(), npc.slimArms())));
    }

    @Override
    public void render(MerchantNpc entity, float entityYaw, float partialTicks, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        model = SkinCache.slim(entity.skinSource(), entity.slimArms()) ? slim : wide;
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    /** Nom caché par l'admin : rien au-dessus de la tête, même quand on le vise. */
    @Override
    protected boolean shouldShowName(MerchantNpc entity) {
        return entity.isCustomNameVisible() && super.shouldShowName(entity);
    }

    /** Mort : il s'écroule et prend une pose selon le sol et les murs, au lieu de basculer d'un bloc. */
    @Override
    protected void setupRotations(MerchantNpc entity, PoseStack poseStack, float bob, float yBodyRot, float partialTick, float scale) {
        if (!fr.pandoramc.mob.client.MortsClient.placer(entity, poseStack, partialTick)) super.setupRotations(entity, poseStack, bob, yBodyRot, partialTick, scale);
    }

    @Override
    public ResourceLocation getTextureLocation(MerchantNpc entity) {
        return SkinCache.texture(entity.skinSource(), entity.slimArms());
    }
}
