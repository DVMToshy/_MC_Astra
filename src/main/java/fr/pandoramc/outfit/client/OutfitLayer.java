package fr.pandoramc.outfit.client;

import java.util.function.Predicate;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * Dessine les tenues portées dans les emplacements d'armure, sur les joueurs (et les PNJ).
 * Le contenu des emplacements est synchronisé par Minecraft : chaque joueur voit les tenues des autres.
 */
public class OutfitLayer<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {
    private final Predicate<T> slim;

    public OutfitLayer(RenderLayerParent<T, M> parent, Predicate<T> slim) {
        super(parent);
        this.slim = slim;
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float limbSwing,
                       float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        int overlay = LivingEntityRenderer.getOverlayCoords(entity, 0f);
        // Vêtements puis accessoires (gilet, collier, sac...), chacun posé par-dessus les précédents.
        for (OutfitModels.Mesh mesh : Ajustement.tenue(entity)) {
            OutfitModels.renderOnModel(mesh, getParentModel(), slim.test(entity), pose, buffers, light, overlay);
        }
    }
}
