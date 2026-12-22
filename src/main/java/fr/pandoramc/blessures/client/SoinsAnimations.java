package fr.pandoramc.blessures.client;

import java.util.HashMap;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blessures.Actes;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.Soins;
import fr.pandoramc.loot.client.SearchAnimations;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Gestes de soin à l'écran : les mains du soignant travaillent sur la blessure, le blessé tend son bras et la regarde,
 * et chacun des deux voit l'avancée du soin. Le serveur dit quand un geste commence et s'arrête (voir {@link Actes}).
 */
public final class SoinsAnimations {
    private static final long FONDU_MS = 250;
    private static final String[] NOMS = {"Désinfection de la plaie", "Extraction de la balle", "Points de suture", "Pose du pansement",
            "Soin du bleu", "Pose du garrot", "Prise du médicament", "Injection", "Retrait du pansement", "Soins complets"};

    private static final class Vue {
        final Actes.Payload p;
        final long debut = Util.getMillis();
        long fin = Long.MAX_VALUE;

        Vue(Actes.Payload p) {
            this.p = p;
        }

        float ticks() {
            return (Util.getMillis() - debut) / 50F;
        }

        boolean moi() {
            return p.soignant() == p.cible();
        }

        /** Le geste arrive et repart en douceur, 0 à 1. */
        float force() {
            long now = Util.getMillis();
            float k = Math.min((now - debut) / (float) FONDU_MS, fin == Long.MAX_VALUE ? 1 : 1 - (now - fin) / (float) FONDU_MS);
            k = Mth.clamp(k, 0F, 1F);
            return k * k * (3 - 2 * k);
        }
    }

    /** Par soignant. */
    private static final Map<Integer, Vue> VUES = new HashMap<>();

    private SoinsAnimations() {}

    public static void init(IEventBus modEventBus) {
        Actes.receveur = p -> {
            Vue v = VUES.get(p.soignant());
            if (p.ticks() > 0) VUES.put(p.soignant(), new Vue(p));
            else if (v != null) v.fin = Util.getMillis();
        };
        modEventBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "soin_en_cours"), SoinsAnimations::barre));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VUES.clear();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (VUES.isEmpty() || mc.level == null) return;
        long now = Util.getMillis();
        // Un geste dont la fin s'est perdue s'arrête de lui-même.
        VUES.values().removeIf(v -> now > v.fin + FONDU_MS || v.ticks() > v.p.ticks() + 60);
        for (Vue v : VUES.values()) {
            if (v.moi() || !(mc.level.getEntity(v.p.soignant()) instanceof Player s) || !(mc.level.getEntity(v.p.cible()) instanceof Player c)) continue;
            // Le corps du soignant reste tourné vers le blessé.
            double dx = c.getX() - s.getX(), dz = c.getZ() - s.getZ();
            if (dx * dx + dz * dz > 0.01) s.yBodyRot = Mth.approachDegrees(s.yBodyRot, (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90F, 20F);
        }
    }

    // --- Vu de l'extérieur ------------------------------------------------------------------------

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (VUES.isEmpty() || !(entity instanceof Player player)) return;
        Minecraft mc = Minecraft.getInstance();
        // Nos propres bras à la 1re personne sont dessinés à part.
        if (player == mc.player && mc.options.getCameraType().isFirstPerson() && mc.screen == null) return;
        boolean pose = false;
        for (Vue v : VUES.values()) {
            if (v.p.cible() == player.getId() && !v.moi()) pose |= blesse(model, v);
        }
        Vue v = VUES.get(player.getId());
        if (v != null) pose |= soignant(model, player, v);
        if (!pose) return;
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.jacket.copyFrom(model.body);
            pm.leftPants.copyFrom(model.leftLeg);
            pm.rightPants.copyFrom(model.rightLeg);
        }
    }

    private static boolean soignant(HumanoidModel<?> model, Player player, Vue v) {
        GesteSoin.Pose g = geste(player, v);
        if (g == null) return false;
        float k = v.force();
        if (g.penche() && !player.isCrouching() && !player.isPassenger()) {
            model.body.xRot = Mth.lerp(k, model.body.xRot, 0.5F);
            model.body.y = Mth.lerp(k, model.body.y, 3.2F);
            model.head.y = Mth.lerp(k, model.head.y, 4.2F);
            model.rightArm.y = Mth.lerp(k, model.rightArm.y, 5.2F);
            model.leftArm.y = Mth.lerp(k, model.leftArm.y, 5.2F);
            for (ModelPart jambe : new ModelPart[] {model.rightLeg, model.leftLeg}) {
                jambe.y = Mth.lerp(k, jambe.y, 12.2F);
                jambe.z = Mth.lerp(k, jambe.z, 4F);
            }
        }
        tourner(model.rightArm, g.droitX(), g.droitY(), k);
        tourner(model.leftArm, g.gaucheX(), g.gaucheY(), k);
        tourner(model.head, g.teteX(), g.teteY(), k);
        return true;
    }

    private static boolean blesse(HumanoidModel<?> model, Vue v) {
        float k = v.force();
        int partie = v.p.point().partie();
        if (partie == Impact.BRAS_DROIT) tourner(model.rightArm, Impact.TENDU_X, Impact.TENDU_Y, k);
        else if (partie == Impact.BRAS_GAUCHE) tourner(model.leftArm, Impact.TENDU_X, -Impact.TENDU_Y, k);
        float[] tete = GesteSoin.regardBlesse(v.p.point());
        if (tete != null) tourner(model.head, tete[0], tete[1], k);
        return true;
    }

    private static void tourner(ModelPart part, float x, float y, float k) {
        part.xRot = Mth.lerp(k, part.xRot, x);
        part.yRot = Mth.lerp(k, part.yRot, y);
        part.zRot = Mth.lerp(k, part.zRot, 0);
    }

    private static GesteSoin.Pose geste(Player soignant, Vue v) {
        Minecraft mc = Minecraft.getInstance();
        boolean droitier = soignant.getMainArm() == HumanoidArm.RIGHT != v.p.autreMain();
        if (v.moi()) return GesteSoin.soignant(v.p.acte(), v.ticks(), v.p.ticks(), v.p.point(), droitier, null, null);
        if (mc.level == null || !(mc.level.getEntity(v.p.cible()) instanceof Player cible)) return null;
        float partiel = mc.getTimer().getGameTimeDeltaPartialTick(true);
        Vec3 ecart = cible.getPosition(partiel).subtract(soignant.getPosition(partiel));
        Matrix4f vers = Impact.base(Blessures.pose(soignant, Mth.rotLerp(partiel, soignant.yBodyRotO, soignant.yBodyRot))).invert()
                .translate((float) ecart.x, (float) ecart.y, (float) ecart.z);
        Matrix4f partie = Impact.placer(Blessures.pose(cible, Mth.rotLerp(partiel, cible.yBodyRotO, cible.yBodyRot)), v.p.point().partie());
        return GesteSoin.soignant(v.p.acte(), v.ticks(), v.p.ticks(), v.p.point(), droitier, vers, partie);
    }

    /** Son bras qui tient l'objet est blessé : l'objet est dessiné dans l'autre main (voir {@link AutreMainLayer}). */
    public static boolean changeMain(LivingEntity entity) {
        if (VUES.isEmpty() || !(entity instanceof Player player)) return false;
        Vue v = VUES.get(player.getId());
        if (v == null || !v.moi()) return false;
        GesteSoin.Pose g = geste(player, v);
        return g != null && g.changeMain();
    }

    /** L'objet de soin, dans l'autre main. */
    public static final class AutreMainLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public AutreMainLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!changeMain(player)) return;
            Vue v = VUES.get(player.getId());
            ItemStack stack = player.getItemInHand(v.p.autreMain() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            if (stack.isEmpty()) return;
            HumanoidArm bras = v.p.point().partie() == Impact.BRAS_DROIT ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
            boolean gauche = bras == HumanoidArm.LEFT;
            pose.pushPose();
            getParentModel().translateToHand(bras, pose);
            pose.mulPose(Axis.XP.rotationDegrees(-90F));
            pose.mulPose(Axis.YP.rotationDegrees(180F));
            pose.translate((gauche ? -1F : 1F) / 16F, 0.125F, -0.625F);
            Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(player, stack,
                    gauche ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, gauche, pose, buffers, light);
            pose.popPose();
        }
    }

    // --- 1re personne -----------------------------------------------------------------------------

    /** Les deux mains du soignant à la 1re personne : l'une avec l'objet, l'autre nue (ou le bras blessé). */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        AbstractClientPlayer player = Minecraft.getInstance().player;
        if (player == null || VUES.isEmpty()) return;
        Vue v = VUES.get(player.getId());
        if (v == null) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        GesteSoin.Pose g = geste(player, v);
        if (g == null) return;
        boolean droite = player.getMainArm() == HumanoidArm.RIGHT != v.p.autreMain() != g.changeMain();
        float k = v.force(), t = v.ticks(), cote = droite ? 1 : -1;
        float[] m = GesteSoin.mouvement(v.p.acte(), t, v.p.ticks());
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        boolean seul = v.moi() && (v.p.acte() == Soins.AVALER || v.p.point().partie() == Impact.TETE);
        if (!seul) {
            pose.pushPose();
            pose.translate(-cote * m[3] * 0.006F * k, -m[2] * 0.006F * k, 0);
            SearchAnimations.arm(pose, buffers, event.getPackedLight(), player, !droite, 0.35F * k);
            pose.popPose();
        }
        ItemStack stack = player.getItemInHand(v.p.autreMain() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        if (stack.isEmpty()) return;
        pose.pushPose();
        // Un médicament monte à la bouche ; les autres objets vont vers le milieu de l'écran, sur la blessure.
        Vector3f but = seul ? new Vector3f(0.12F, -0.32F, -0.55F) : new Vector3f(0.22F, -0.42F, -0.82F);
        pose.translate(cote * (Mth.lerp(k, 0.56F, but.x) + m[1] * 0.009F * k), Mth.lerp(k, -0.52F, but.y) - m[0] * 0.009F * k,
                Mth.lerp(k, -0.72F, but.z) - m[0] * 0.003F * k);
        pose.mulPose(Axis.YP.rotationDegrees(cote * (18F + m[1]) * k));
        pose.mulPose(Axis.XP.rotationDegrees((-12F - m[0]) * k));
        Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(player, stack,
                droite ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, !droite, pose, buffers, event.getPackedLight());
        pose.popPose();
    }

    // --- Barre d'avancée --------------------------------------------------------------------------

    /** Sous le viseur, pour le soignant et pour le blessé. */
    private static void barre(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (VUES.isEmpty() || mc.player == null || mc.options.hideGui) return;
        for (Vue v : VUES.values()) {
            int moi = mc.player.getId();
            if (v.p.soignant() != moi && v.p.cible() != moi || v.fin != Long.MAX_VALUE) continue;
            float avance = Mth.clamp(v.ticks() / v.p.ticks(), 0F, 1F);
            String nom = NOMS[Mth.clamp(v.p.acte(), 0, NOMS.length - 1)];
            Component texte = Ui.modernBold(v.p.soignant() == moi ? nom : "On te soigne : " + nom.toLowerCase(java.util.Locale.ROOT));
            int w = Math.max(120, mc.font.width(texte) + 20), h = 24, x = (g.guiWidth() - w) / 2, y = g.guiHeight() / 2 + 26;
            Ui.smoothRound(g, x, y, w, h, 7, 0xC0141619);
            g.drawString(mc.font, texte, x + (w - mc.font.width(texte)) / 2, y + 4, 0xFFF2F3F5, false);
            Ui.smoothRound(g, x + 8, y + 15, w - 16, 4, 2, 0x30FFFFFF);
            int plein = Math.round((w - 16) * avance);
            if (plein >= 4) Ui.smoothRound(g, x + 8, y + 15, plein, 4, 2, 0xFF3DBA6F);
            return;
        }
    }
}
