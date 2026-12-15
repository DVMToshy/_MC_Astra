package fr.pandoramc.loot.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.loot.SearchAnim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/**
 * Animation de fouille côté client : pendant qu'une case voilée est fouillée, les deux mains fouillent chacune
 * son tour ; quand elle se dévoile, la main droite sort l'objet trouvé, le regarde et le repose. Vue des autres (modèle du joueur)
 * et vue à la 1re personne (bras dessinés à la place des mains normales).
 */
public final class SearchAnimations {
    private static final float DEG = Mth.DEG_TO_RAD;

    private SearchAnimations() {}

    private static SearchAnim.Anim anim(LivingEntity entity) {
        return entity instanceof Player ? SearchAnim.get(entity.getId()) : null;
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : pose des bras et de la tête. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        SearchAnim.Anim a = anim(entity);
        if (a == null) return;
        float t = a.ticks();
        float p = a.inspect();
        float dl = p < 0 ? SearchAnim.dip(t, false) : 0.25F;
        model.leftArm.xRot = -(30F + 24F * dl) * DEG;
        model.leftArm.yRot = 0F;
        model.leftArm.zRot = -(8F + 6F * dl) * DEG;
        model.head.xRot = Math.max(model.head.xRot, 40F * DEG);
        if (p < 0) {
            float dr = SearchAnim.dip(t, true);
            model.rightArm.xRot = -(30F + 24F * dr) * DEG;
            model.rightArm.yRot = 0F;
            model.rightArm.zRot = (8F + 6F * dr) * DEG;
        } else {
            float reach = SearchAnim.reach(p), lift = SearchAnim.lift(p);
            float wobble = lift > 0.9F ? 3F * Mth.sin(t * 0.8F) : 0F;
            model.rightArm.xRot = -(34F + 18F * reach + 58F * lift + wobble) * DEG;
            model.rightArm.yRot = -24F * lift * DEG;
            model.rightArm.zRot = 8F * (1F - lift) * DEG;
            model.head.xRot = Mth.lerp(lift, model.head.xRot, 18F * DEG);
            model.head.yRot = Mth.lerp(lift, model.head.yRot, -12F * DEG);
        }
        if (model instanceof PlayerModel<?> pm) {
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightSleeve.copyFrom(model.rightArm);
        }
        model.hat.copyFrom(model.head);
    }

    /** Objet tenu pendant l'inspection, vu par les autres. */
    public static final class HeldLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public HeldLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            SearchAnim.Anim a = anim(player);
            if (a == null || a.shown().isEmpty()) return;
            float p = a.inspect();
            if (p < 0 || !SearchAnim.holding(p)) return;
            pose.pushPose();
            getParentModel().translateToHand(HumanoidArm.RIGHT, pose);
            pose.mulPose(Axis.XP.rotationDegrees(-90F));
            pose.mulPose(Axis.YP.rotationDegrees(180F));
            pose.translate(1F / 16F, 0.125F, -0.625F);
            Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(
                    player, a.shown(), ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, false, pose, buffers, light);
            pose.popPose();
        }
    }

    /** 1re personne : on remplace les mains normales par les deux bras qui fouillent. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        AbstractClientPlayer player = mc.player;
        if (player == null) return;
        SearchAnim.Anim a = anim(player);
        if (a == null) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        float t = a.ticks();
        float p = a.inspect();
        arm(pose, buffers, light, player, false, p < 0 ? SearchAnim.dip(t, false) : 0.25F);
        if (p < 0) {
            arm(pose, buffers, light, player, true, SearchAnim.dip(t, true));
        } else if (SearchAnim.holding(p) && !a.shown().isEmpty()) {
            float lift = SearchAnim.lift(p);
            pose.pushPose();
            pose.translate(0.56F - 0.42F * lift, -0.72F + 0.26F * lift, -0.72F - 0.06F * lift);
            pose.mulPose(Axis.YP.rotationDegrees(-30F * lift + (lift > 0.9F ? 6F * Mth.sin(t * 0.5F) : 0F)));
            pose.mulPose(Axis.XP.rotationDegrees(-8F * lift));
            mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(
                    player, a.shown(), ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, false, pose, buffers, light);
            pose.popPose();
        } else {
            arm(pose, buffers, light, player, true, SearchAnim.reach(p) + SearchAnim.lift(p) * 0.3F);
        }
    }

    /** Bras nu comme en vanilla (main vide), enfoncé vers le bloc selon {@code dip}. */
    private static void arm(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, boolean right, float dip) {
        float f = right ? 1F : -1F;
        pose.pushPose();
        pose.translate(f * -0.06F * dip, -0.22F * dip, -0.28F * dip);
        pose.mulPose(Axis.XP.rotationDegrees(-14F * dip));
        pose.translate(f * 0.64000005F, -0.6F, -0.71999997F);
        pose.mulPose(Axis.YP.rotationDegrees(f * 45F));
        pose.translate(f * -1.0F, 3.6F, 3.5F);
        pose.mulPose(Axis.ZP.rotationDegrees(f * 120F));
        pose.mulPose(Axis.XP.rotationDegrees(200F));
        pose.mulPose(Axis.YP.rotationDegrees(f * -135F));
        pose.translate(f * 5.6F, 0F, 0F);
        PlayerRenderer renderer = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if (right) renderer.renderRightHand(pose, buffers, light, player);
        else renderer.renderLeftHand(pose, buffers, light, player);
        pose.popPose();
    }
}
