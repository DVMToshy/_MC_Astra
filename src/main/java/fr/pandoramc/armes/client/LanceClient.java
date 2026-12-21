package fr.pandoramc.armes.client;

import java.util.Set;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.loot.SearchAnim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Lances : tenues à deux mains (vue des autres et 1re personne), et le coup part droit devant (estoc).
 * Si l'autre main tient un objet, la lance est tenue à une main.
 */
public final class LanceClient {
    private static final Set<ResourceLocation> LANCES = Set.of(id("lance_couteau"), id("lance_tournevis"));
    private static final float DEG = Mth.DEG_TO_RAD;
    /** Distance épaule - paume, en pixels. */
    private static final float ARM = 9F;
    /** Hauteur des mains sur le modèle de la lance, en pixels : main principale sur la corde, l'autre devant. */
    private static final float GRIP_MAIN = 2F, GRIP_FRONT = 9.5F;
    /** Vrai pendant qu'on dessine nos bras de 1re personne : le modèle du joueur doit alors rester au repos. */
    private static boolean drawingArms;

    private LanceClient() {}

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, name);
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(LanceClient::clientExtensions);
        NeoForge.EVENT_BUS.register(LanceClient.class);
    }

    private static void clientExtensions(RegisterClientExtensionsEvent event) {
        IClientItemExtensions estoc = new IClientItemExtensions() {
            @Override
            public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack,
                                                   float partialTick, float equipProcess, float swingProcess) {
                firstPerson(pose, arm == HumanoidArm.RIGHT ? 1 : -1, equipProcess, swingProcess);
                return true;
            }
        };
        for (ResourceLocation lance : LANCES) {
            BuiltInRegistries.ITEM.getOptional(lance).ifPresent((Item item) -> event.registerItem(estoc, item));
        }
    }

    private static boolean twoHanded(LivingEntity entity) {
        return entity instanceof Player && entity.getOffhandItem().isEmpty()
                && LANCES.contains(BuiltInRegistries.ITEM.getKey(entity.getMainHandItem().getItem()))
                && SearchAnim.get(entity.getId()) == null;
    }

    /** Avancée du coup : 0 au repos, 1 bras tendus. */
    private static float thrust(float swing) {
        return Mth.sin(Mth.sqrt(swing) * Mth.PI);
    }

    // ---------------------------------------------------------------- vue des autres

    /** Appelé à la fin de HumanoidModel.setupAnim : buste de profil, une main sur la corde, l'autre plus loin sur le manche. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (drawingArms) {
            model.rightArm.zRot = 0F;
            model.leftArm.zRot = 0F;
            return;
        }
        if (!twoHanded(entity) || model.swimAmount > 0F || entity.isFallFlying() || entity.isSleeping()) return;
        // Calculé pour un droitier ; pour un gaucher tout est inversé (side = -1).
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        float side = right ? 1F : -1F;
        ModelPart main = right ? model.rightArm : model.leftArm;
        ModelPart front = right ? model.leftArm : model.rightArm;
        float t = thrust(model.attackTime);
        float turn = (35F - 38F * t) * DEG;
        float sin = Mth.sin(turn) * 5F, cos = Mth.cos(turn) * 5F;
        float shoulderY = main.y;   // plus bas quand le joueur est accroupi

        float mx = -cos, my = shoulderY - 1.5F * t, mz = sin - 3.5F * t;
        float xRot = (8F - 14F * t) * DEG, yRot = (-28F + 10F * t) * DEG, zRot = (10F - 18F * t) * DEG;
        model.body.yRot = side * turn;
        place(main, side, mx, my, mz, xRot, yRot, zRot);

        // Où passe le manche de la lance : mêmes transformations que ItemInHandLayer puis l'affichage
        // « thirdperson_righthand » du modèle (rotation 22° en x, décalage 0/2/1,5, taille 0,8).
        Matrix4f lance = new Matrix4f().translation(mx, my, mz).rotateZYX(zRot, yRot, xRot)
                .rotateX(-90F * DEG).rotateY(180F * DEG).translate(1F, 2F, -10F)
                .translate(0F, 2F, 1.5F).rotateX(22F * DEG).scale(0.8F);
        Vector3f grip = lance.transformPosition(new Vector3f(0F, -5F, 0F));
        Vector3f dir = lance.transformDirection(new Vector3f(0F, 1F, 0F)).normalize();

        // L'autre main se pose sur le manche, le plus loin possible ; s'il manque un peu, l'épaule s'avance.
        Vector3f shoulder = new Vector3f(cos, shoulderY, -sin - 3.5F * t);
        Vector3f w = new Vector3f(grip).sub(shoulder);
        float reach2 = ARM * ARM + 1F;   // la paume est décalée d'un pixel de l'axe de l'épaule
        float b = w.dot(dir), q = b * b - (w.lengthSquared() - reach2);
        float along = -b + (q > 0F ? Mth.sqrt(q) : 0F);
        Vector3f arm = w.add(new Vector3f(dir).mul(along));
        float missing = Mth.clamp(arm.length() - Mth.sqrt(reach2), 0F, 3F);
        arm.normalize();
        shoulder.add(new Vector3f(arm).mul(missing));
        place(front, side, shoulder.x, shoulder.y, shoulder.z,
                -(float) Math.acos(Mth.clamp(arm.y, -1F, 1F)), (float) Mth.atan2(-arm.x, -arm.z), 0F);
    }

    private static void place(ModelPart part, float side, float x, float y, float z, float xRot, float yRot, float zRot) {
        part.setPos(side * x, y, z);
        part.setRotation(xRot, side * yRot, side * zRot);
    }

    // ---------------------------------------------------------------- 1re personne

    private static void firstPerson(PoseStack pose, int side, float equip, float swing) {
        float t = thrust(swing);
        pose.translate(side * (0.56F - 0.22F * t), -0.52F + 0.12F * t - 0.6F * equip, -0.72F - 0.45F * t);
        pose.mulPose(Axis.XP.rotationDegrees(-14F * t));
    }

    /** Dessine les deux bras ; la lance elle-même est ensuite dessinée normalement par le jeu. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (event.getHand() != InteractionHand.MAIN_HAND || player == null || player.isInvisible() || player.isScoping()
                || !twoHanded(player) || event.getItemStack().isEmpty()) return;
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        int side = right ? 1 : -1;
        float t = thrust(event.getSwingProgress());
        float drop = -0.6F * event.getEquipProgress();

        PoseStack lance = new PoseStack();
        firstPerson(lance, side, event.getEquipProgress(), event.getSwingProgress());
        mc.getItemRenderer().getModel(event.getItemStack(), player.level(), player, 0).getTransforms()
                .getTransform(right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND)
                .apply(!right, lance);
        Matrix4f m = lance.last().pose();
        Vector3f mainHand = m.transformPosition(new Vector3f(0F, (GRIP_MAIN - 8F) / 16F, 0F));
        Vector3f frontHand = m.transformPosition(new Vector3f(0F, (GRIP_FRONT - 8F) / 16F, 0F));

        drawingArms = true;
        try {
            arm(event, player, right, mainHand,
                    new Vector3f(side * (0.75F - 0.22F * t), -1.2F + 0.12F * t + drop, 0.1F - 0.1F * t));
            arm(event, player, !right, frontHand,
                    new Vector3f(side * -0.32F, -1.35F - 0.05F * t + drop, -0.45F - 0.1F * t));
        } finally {
            drawingArms = false;
        }
    }

    /** Un bras du joueur, la paume sur {@code hand}, qui vient de {@code shoulder} (un peu allongé pour sortir de l'écran). */
    private static void arm(RenderHandEvent event, AbstractClientPlayer player, boolean right, Vector3f hand, Vector3f shoulder) {
        PoseStack pose = event.getPoseStack();
        Vector3f dir = new Vector3f(hand).sub(shoulder).normalize();
        pose.pushPose();
        pose.translate(hand.x, hand.y, hand.z);
        pose.mulPose(new Quaternionf().rotationTo(new Vector3f(0F, 1F, 0F), dir));
        pose.scale(1F, 1.4F, 1F);
        pose.translate((right ? 6F : -6F) / 16F, -(2F + ARM) / 16F, 0F);   // la paume dans le modèle du joueur
        PlayerRenderer renderer = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if (right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        pose.popPose();
    }
}
