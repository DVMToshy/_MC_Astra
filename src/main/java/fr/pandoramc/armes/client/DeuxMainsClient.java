package fr.pandoramc.armes.client;

import java.util.Map;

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
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Armes longues (lances, hache d'incendie) : tenues à deux mains, vue des autres et 1re personne.
 * La lance pique droit devant, la hache se lève puis s'abat.
 * Si l'autre main tient un objet, l'arme est tenue à une main.
 */
public final class DeuxMainsClient {
    /**
     * gripMain, gripFront : hauteur des mains sur le modèle en 1re personne, en pixels.
     * Vue par les autres, la main principale est à -3 px sur tous les modèles.
     */
    private record Arme(boolean hache, float gripMain, float gripFront) {}

    private static final Arme LANCE = new Arme(false, 2F, 9.5F);
    private static final Arme HACHE = new Arme(true, -3F, 5F);
    private static final Map<ResourceLocation, Arme> ARMES = Map.of(
            id("lance_couteau"), LANCE, id("lance_tournevis"), LANCE, id("hache_d_incendie"), HACHE);
    private static final float DEG = Mth.DEG_TO_RAD;
    /** Distance épaule - milieu de la main, en pixels : 1re personne, et vue des autres. */
    private static final float ARM = 9F, ARM_POSE = 8.5F;
    /** Vrai pendant qu'on dessine nos bras de 1re personne : le modèle du joueur doit alors rester au repos. */
    private static boolean drawingArms;
    /** L'arme qui vient de frapper et se recharge, voir {@link #equip}. */
    private static Item swungItem;

    private DeuxMainsClient() {}

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, name);
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(DeuxMainsClient::clientExtensions);
        NeoForge.EVENT_BUS.register(DeuxMainsClient.class);
    }

    private static void clientExtensions(RegisterClientExtensionsEvent event) {
        ARMES.forEach((id, arme) -> BuiltInRegistries.ITEM.getOptional(id).ifPresent((Item item) -> event.registerItem(new IClientItemExtensions() {
            @Override
            public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack,
                                                   float partialTick, float equipProcess, float swingProcess) {
                firstPerson(arme, pose, player, stack, arm == HumanoidArm.RIGHT ? 1 : -1, equip(arme, player, stack, equipProcess), swingProcess);
                return true;
            }
        }, item)));
        // Les autres armes blanches gardent la tenue habituelle, sauf le temps de les sortir ou de les ranger.
        Item[] autres = BuiltInRegistries.ITEM.stream().filter(i -> (i instanceof SwordItem || i instanceof AxeItem)
                && !ARMES.containsKey(BuiltInRegistries.ITEM.getKey(i)) && !(i instanceof fr.pandoramc.armes.JavelotItem) && !(i instanceof fr.pandoramc.armes.MeleeItem)).toArray(Item[]::new);
        event.registerItem(new IClientItemExtensions() {
            @Override
            public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack,
                                                   float partialTick, float equipProcess, float swingProcess) {
                return PortClient.uneMain(pose, player, stack, arm, equipProcess, swingProcess);
            }
        }, autres);
    }

    /** L'arme tenue à deux mains par ce joueur, ou null. */
    private static Arme twoHanded(LivingEntity entity) {
        if (!(entity instanceof Player) || !entity.getOffhandItem().isEmpty() || SearchAnim.get(entity.getId()) != null) return null;
        return ARMES.get(BuiltInRegistries.ITEM.getKey(entity.getMainHandItem().getItem()));
    }

    /** Avancée du coup de lance : 0 au repos, 1 bras tendus. */
    private static float thrust(float swing) {
        return Mth.sin(Mth.sqrt(swing) * Mth.PI);
    }

    /** Coup de hache : 0 au repos, {@code up} quand elle est levée, {@code down} à l'impact, puis retour à 0. */
    private static float chop(float swing, float up, float down) {
        if (swing <= 0F) return 0F;
        if (swing < 0.32F) return up * smooth(swing / 0.32F);
        if (swing < 0.55F) return Mth.lerp(smooth((swing - 0.32F) / 0.23F), up, down);
        return down * (1F - smooth((swing - 0.6F) / 0.4F));   // un court arrêt à l'impact, puis retour
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    // ---------------------------------------------------------------- vue des autres

    /** Appelé à la fin de HumanoidModel.setupAnim : buste de profil, une main en bas du manche, l'autre plus loin sur le manche. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (drawingArms) {
            model.rightArm.zRot = 0F;
            model.leftArm.zRot = 0F;
            return;
        }
        Arme arme = twoHanded(entity);
        if (arme == null || model.swimAmount > 0F || entity.isFallFlying() || entity.isSleeping()) return;
        // Calculé pour un droitier ; pour un gaucher tout est inversé (side = -1).
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        float side = right ? 1F : -1F;
        ModelPart main = right ? model.rightArm : model.leftArm;
        ModelPart front = right ? model.leftArm : model.rightArm;
        float shoulderY = main.y;   // plus bas quand le joueur est accroupi
        float turn, forward, raise, xRot, yRot, zRot;
        if (arme.hache()) {
            float u = chop(model.attackTime, 1F, 0F), d = chop(model.attackTime, 0F, 1F);
            turn = 35F - 25F * u - 22F * d;
            forward = 1.5F * d;
            raise = 0F;
            xRot = 4F + chop(model.attackTime, -120F, -2F);
            yRot = -28F + 8F * u + 8F * d;
            zRot = 10F - 14F * u - 10F * d;
        } else {
            float t = thrust(model.attackTime);
            turn = 35F - 38F * t;
            forward = 3.5F * t;
            raise = 1.5F * t;
            xRot = 8F - 14F * t;
            yRot = -28F + 10F * t;
            zRot = 10F - 18F * t;
        }
        turn *= DEG;
        xRot *= DEG;
        yRot *= DEG;
        zRot *= DEG;
        float sin = Mth.sin(turn) * 5F, cos = Mth.cos(turn) * 5F;
        float mx = -cos, my = shoulderY - raise, mz = sin - forward;
        model.body.yRot = side * turn;
        place(main, side, mx, my, mz, xRot, yRot, zRot);

        // Bras fins (skin « slim ») : la main est à 0,5 px de l'axe de l'épaule au lieu de 1.
        boolean slim = entity instanceof AbstractClientPlayer p && p.getSkin().model() == PlayerSkin.Model.SLIM;
        float palm = slim ? 0.5F : 1F;

        // Où passe le manche de l'arme : mêmes transformations que ItemInHandLayer puis l'affichage
        // « thirdperson_righthand » du modèle (rotation 22° en x, décalage 0/6,45/4,8, taille 0,8).
        Matrix4f held = new Matrix4f().translation(mx + (slim ? 0.5F : 0F), my, mz).rotateZYX(zRot, yRot, xRot)
                .rotateX(-90F * DEG).rotateY(180F * DEG).translate(1F, 2F, -10F)
                .translate(0F, 6.45F, 4.8F).rotateX(22F * DEG).scale(0.8F);
        Vector3f grip = held.transformPosition(new Vector3f(0F, -3F - 8F, 0F));
        Vector3f dir = held.transformDirection(new Vector3f(0F, 1F, 0F)).normalize();

        // L'autre main se pose sur le manche, le plus loin possible ; s'il manque un peu, l'épaule s'avance.
        Vector3f shoulder = new Vector3f(cos, shoulderY, -sin - forward);
        Vector3f w = new Vector3f(grip).sub(shoulder);
        float reach2 = ARM_POSE * ARM_POSE + palm * palm;
        float b = w.dot(dir), q = b * b - (w.lengthSquared() - reach2);
        float along = -b + (q > 0F ? Mth.sqrt(q) : 0F);
        Vector3f hand = w.add(new Vector3f(dir).mul(along));
        float missing = Math.max(0F, hand.length() - Mth.sqrt(reach2));
        Vector3f gap = new Vector3f(hand).normalize();
        shoulder.add(new Vector3f(gap).mul(Math.min(missing, 3F)));
        hand.sub(gap.mul(missing));
        // Rotation qui amène le milieu de la main (et pas l'axe de l'épaule) sur le manche.
        float frontX = -(float) Math.acos(Mth.clamp(hand.y / ARM_POSE, -1F, 1F));
        float frontY = (float) (Mth.atan2(hand.x, hand.z) - Mth.atan2(palm, ARM_POSE * Mth.sin(frontX)));
        place(front, side, shoulder.x, shoulder.y, shoulder.z, frontX, frontY, 0F);
    }

    private static void place(ModelPart part, float side, float x, float y, float z, float xRot, float yRot, float zRot) {
        part.setPos(side * x, y, z);
        part.setRotation(xRot, side * yRot, side * zRot);
    }

    // ---------------------------------------------------------------- 1re personne

    /**
     * Après un coup, Minecraft baisse l'arme hors de l'écran le temps qu'elle se recharge : pour la hache, cela cacherait
     * le mouvement. On ne garde cette descente que quand on change d'objet.
     */
    private static float equip(Arme arme, LocalPlayer player, ItemStack stack, float equip) {
        if (!arme.hache()) return equip;
        if (player.swinging) {
            swungItem = stack.getItem();
        } else if (swungItem != null && (swungItem != stack.getItem() || player.getAttackStrengthScale(1F) >= 1F && equip < 0.05F)) {
            swungItem = null;
        }
        return swungItem != null ? 0F : equip;
    }

    private static void firstPerson(Arme arme, PoseStack pose, LocalPlayer player, ItemStack stack, int side, float equip, float swing) {
        // Prise dans le dos, elle arrive par-dessus l'épaule au lieu de monter du bas de l'écran.
        if (PortClient.premierePersonne(pose, player, stack, side, equip)) equip = 0F;
        if (arme.hache()) {
            pose.translate(side * (0.56F + chop(swing, -0.08F, -0.22F)), -0.52F + chop(swing, 0.14F, 0.02F) - 0.6F * equip,
                    -0.72F + chop(swing, 0.05F, -0.25F));
            pose.mulPose(Axis.XP.rotationDegrees(chop(swing, 28F, -50F)));
            return;
        }
        float t = thrust(swing);
        pose.translate(side * (0.56F - 0.22F * t), -0.52F + 0.12F * t - 0.6F * equip, -0.72F - 0.45F * t);
        pose.mulPose(Axis.XP.rotationDegrees(-14F * t));
    }

    /** Dessine les deux bras ; l'arme elle-même est ensuite dessinée normalement par le jeu. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (event.getHand() != InteractionHand.MAIN_HAND || player == null || player.isInvisible() || player.isScoping()
                || event.getItemStack().isEmpty()) return;
        Arme arme = twoHanded(player);
        if (arme == null) return;
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        int side = right ? 1 : -1;
        float swing = event.getSwingProgress();
        float equip = equip(arme, player, event.getItemStack(), event.getEquipProgress());
        float drop = -0.6F * equip;

        PoseStack held = new PoseStack();
        firstPerson(arme, held, player, event.getItemStack(), side, equip, swing);
        mc.getItemRenderer().getModel(event.getItemStack(), player.level(), player, 0).getTransforms()
                .getTransform(right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND)
                .apply(!right, held);
        Matrix4f m = held.last().pose();
        Vector3f mainHand = m.transformPosition(new Vector3f(0F, (arme.gripMain() - 8F) / 16F, 0F));
        Vector3f frontHand = m.transformPosition(new Vector3f(0F, (arme.gripFront() - 8F) / 16F, 0F));

        // Épaules hors de l'écran ; elles suivent un peu le coup.
        Vector3f mainShoulder = new Vector3f(side * 0.75F, -1.2F + drop, 0.1F);
        Vector3f frontShoulder = new Vector3f(side * -0.32F, -1.35F + drop, -0.45F);
        if (arme.hache()) {
            float up = chop(swing, 0.15F, 0F);
            mainShoulder.add(side * chop(swing, 0F, -0.2F), up, 0F);
            frontShoulder.add(0F, up, 0F);
        } else {
            float t = thrust(swing);
            mainShoulder.add(side * -0.22F * t, 0.12F * t, -0.1F * t);
            frontShoulder.add(0F, -0.05F * t, -0.1F * t);
        }

        drawingArms = true;
        try {
            arm(event, player, right, mainHand, mainShoulder);
            arm(event, player, !right, frontHand, frontShoulder);
        } finally {
            drawingArms = false;
        }
    }

    /** Vrai pendant qu'on dessine nos bras de 1re personne. */
    public static boolean dessineBras() {
        return drawingArms;
    }

    /** Un bras de 1re personne pour une autre arme (arc à poulies). */
    public static void bras(RenderHandEvent event, AbstractClientPlayer player, boolean droit, Vector3f main, Vector3f epaule) {
        drawingArms = true;
        try {
            arm(event, player, droit, main, epaule);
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
