package fr.pandoramc.outfit.client;

import java.util.List;
import java.util.function.Predicate;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.inventory.EquipSync;
import fr.pandoramc.outfit.OutfitAccessoryItem;
import fr.pandoramc.outfit.OutfitItem;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Dessine les tenues portées dans les emplacements d'armure, sur les joueurs (et les PNJ).
 * Le contenu des emplacements est synchronisé par Minecraft : chaque joueur voit les tenues des autres.
 */
public class OutfitLayer<T extends LivingEntity, M extends HumanoidModel<T>> extends RenderLayer<T, M> {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
    private final Predicate<T> slim;

    public OutfitLayer(RenderLayerParent<T, M> parent, Predicate<T> slim) {
        super(parent);
        this.slim = slim;
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float limbSwing,
                       float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        int overlay = LivingEntityRenderer.getOverlayCoords(entity, 0f);
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = entity.getItemBySlot(slot);
            if (!(stack.getItem() instanceof OutfitItem item) || item.piece().slot() != slot) continue;
            OutfitModels.Mesh mesh = OutfitModels.mesh(item.piece());
            if (mesh != null) OutfitModels.renderOnModel(mesh, getParentModel(), slim.test(entity), pose, buffers, light, overlay);
        }
        // Accessoires (gilet, grade, médaille...) rangés dans les cases d'équipement, par-dessus les vêtements.
        List<ItemStack> equipment = EquipSync.CLIENT.get(entity.getId());
        if (equipment == null) return;
        for (ItemStack stack : equipment) {
            if (!(stack.getItem() instanceof OutfitAccessoryItem item)) continue;
            OutfitModels.Mesh mesh = OutfitModels.mesh(item.piece());
            if (mesh != null) OutfitModels.renderOnModel(mesh, getParentModel(), slim.test(entity), pose, buffers, light, overlay);
        }
    }
}
