package fr.pandoramc.station.client;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.station.MerchantNpc;
import fr.pandoramc.station.MerchantSkins;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Dessine le PNJ marchand avec le modèle d'un joueur (bras larges ou fins selon le skin).
 * Le modèle de joueur balance légèrement les bras et tourne la tête vers les joueurs proches.
 */
public class MerchantRenderer extends HumanoidMobRenderer<MerchantNpc, PlayerModel<MerchantNpc>> {
    private final PlayerModel<MerchantNpc> wide;
    private final PlayerModel<MerchantNpc> slim;

    public MerchantRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        this.wide = getModel();
        this.slim = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
    }

    @Override
    public void render(MerchantNpc entity, float entityYaw, float partialTicks, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        model = MerchantSkins.slim(entity.skin()) ? slim : wide;
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    @Override
    public ResourceLocation getTextureLocation(MerchantNpc entity) {
        return MerchantSkins.texture(entity.skin());
    }
}
