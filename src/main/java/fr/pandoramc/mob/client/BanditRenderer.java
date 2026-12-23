package fr.pandoramc.mob.client;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.mob.Bandit;
import fr.pandoramc.outfit.client.OutfitLayer;
import fr.pandoramc.station.client.SkinCache;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;

/**
 * Dessine le bandit avec le modèle d'un joueur (bras larges ou fins) et le skin de son apparence.
 * Ses vêtements (tenues du mod ou armures) sont dessinés par-dessus ; l'arme en main est dessinée par
 * Minecraft, et TaCZ place lui-même les bras quand c'est une arme à feu (tenue, mise en joue).
 */
public class BanditRenderer extends HumanoidMobRenderer<Bandit, PlayerModel<Bandit>> {
    private final PlayerModel<Bandit> wide;
    private final PlayerModel<Bandit> slim;

    public BanditRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
        this.wide = getModel();
        this.slim = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        addLayer(new OutfitLayer<>(this, b -> SkinCache.slim(b.skinSource(), b.slimArms())));
    }

    @Override
    public void render(Bandit entity, float entityYaw, float partialTicks, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        model = SkinCache.slim(entity.skinSource(), entity.slimArms()) ? slim : wide;
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    /** Mort : il s'écroule et prend une pose selon le sol et les murs, au lieu de basculer d'un bloc. */
    @Override
    protected void setupRotations(Bandit entity, PoseStack poseStack, float bob, float yBodyRot, float partialTick, float scale) {
        if (!MortsClient.placer(entity, poseStack, partialTick)) super.setupRotations(entity, poseStack, bob, yBodyRot, partialTick, scale);
    }

    @Override
    public ResourceLocation getTextureLocation(Bandit entity) {
        return SkinCache.texture(entity.skinSource(), entity.slimArms());
    }

    /** Nom caché = jamais affiché, même quand on le vise (sinon Minecraft le montre au survol). */
    @Override
    protected boolean shouldShowName(Bandit entity) {
        return entity.isCustomNameVisible() && super.shouldShowName(entity);
    }
}
