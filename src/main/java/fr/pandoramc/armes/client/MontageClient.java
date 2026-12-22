package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.ArmurierBlock;
import fr.pandoramc.armes.Montage;
import fr.pandoramc.armes.Tacz;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Montage d'une arme vu dans le monde, par tous les joueurs proches : l'arme est couchée sur l'établi et se complète
 * pièce par pièce, pendant que le joueur travaille des deux mains, serre au tournevis, puis la soulève pour la vérifier.
 */
public final class MontageClient {
    /** Durée de la dernière vérification de l'arme (la scène vue de l'extérieur). */
    static final long FINAL_MS = 2600;
    private static final float DEG = Mth.DEG_TO_RAD;
    private static final double LOIN = 48 * 48;
    private static final ResourceLocation TOURNEVIS = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "tournevis");

    /** {@code at} : début du geste ; {@code poseAt} : quand la dernière pièce a été posée. */
    private record Vue(BlockPos pos, String craft, int pieces, int geste, int derniere, long at, long poseAt) {
    }

    /** Os des pièces d'un craft et taille de l'arme, mesurés une seule fois. */
    private record Mesure(Armurerie.Craft craft, Object model, List<Set<String>> os, List<Set<String>> autres, float[] box) {
    }

    private static final Map<Integer, Vue> VUES = new HashMap<>();
    private static final Map<String, Mesure> MESURES = new HashMap<>();

    private MontageClient() {
    }

    public static void init() {
        Montage.receiver = p -> {
            if (p.geste() == Montage.FIN) {
                VUES.remove(p.entity());
                return;
            }
            Vue old = VUES.get(p.entity());
            long now = Util.getMillis();
            boolean pose = p.geste() == Montage.POSE && (old == null || old.pieces() != p.pieces());
            VUES.put(p.entity(), new Vue(p.pos(), p.craft(), p.pieces(), p.geste(), p.derniere(), now, pose ? now : old == null ? 0 : old.poseAt()));
        };
    }

    /** Les crafts ou les modèles d'armes ont changé. */
    static void clear() {
        MESURES.clear();
    }

    public static boolean active(LivingEntity entity) {
        return entity instanceof Player && VUES.containsKey(entity.getId());
    }

    private static BlockState etabli(Vue v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        BlockState state = mc.level.getBlockState(v.pos());
        return state.getBlock() instanceof ArmurierBlock ? state : null;
    }

    /** L'arme soulevée pendant la dernière vérification, 0 à 1. */
    private static float leve(Vue v) {
        if (v.geste() != Montage.FINAL) return 0;
        float p = (Util.getMillis() - v.at()) / (float) FINAL_MS;
        return smooth(p / 0.25F) * (1 - smooth((p - 0.7F) / 0.25F));
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    // ---- le joueur ----

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VUES.clear();
        MESURES.clear();
    }

    /** Le corps reste tourné vers l'établi, même si la caméra regarde ailleurs. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || VUES.isEmpty()) return;
        VUES.forEach((id, v) -> {
            BlockState state = etabli(v);
            if (state != null && mc.level.getEntity(id) instanceof Player p) {
                p.yBodyRot = ArmurierBlock.regard(state);
                p.yBodyRotO = p.yBodyRot;
            }
        });
    }

    /** Les mains sont à l'établi : pas de main vide ni d'objet au premier plan. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && active(mc.player)) event.setCanceled(true);
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : bras tendus au-dessus de l'établi, tête baissée vers l'arme. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!(entity instanceof Player)) return;
        Vue v = VUES.get(entity.getId());
        if (v == null) return;
        long now = Util.getMillis();
        float t = (now % 1_000_000L) / 50F;
        float rx = 62 + 5 * Mth.sin(t * 0.33F), ry = 20 + 7 * Mth.sin(t * 0.21F);
        float lx = 63 + 4 * Mth.sin(t * 0.27F + 2), ly = 22 + 6 * Mth.sin(t * 0.18F + 1);
        float head = 36, headY = 5 * Mth.sin(t * 0.07F);
        if (v.geste() == Montage.SERRAGE) {
            // la gauche tient l'arme, la droite tourne le tournevis
            rx = 61 + 5 * Mth.cos(t * 0.55F);
            ry = 22 + 8 * Mth.sin(t * 0.55F);
            lx = 65;
            ly = 26;
            head = 40;
        } else if (v.geste() == Montage.FINAL) {
            float k = leve(v);
            rx = 62 + 22 * k;
            lx = 62 + 22 * k;
            ry = ly = 20;
            head = 36 - 18 * k;
            headY = 0;
        }
        // la droite se lève puis pose la pièce
        float p = (now - v.poseAt()) / 600F;
        if (p >= 0 && p < 1) rx += 26 * (1 - smooth(p));
        model.rightArm.xRot = -rx * DEG;
        model.rightArm.yRot = -ry * DEG;
        model.rightArm.zRot = 0;
        model.leftArm.xRot = -lx * DEG;
        model.leftArm.yRot = ly * DEG;
        model.leftArm.zRot = 0;
        model.head.xRot = head * DEG;
        model.head.yRot = headY * DEG;
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightSleeve.copyFrom(model.rightArm);
        }
    }

    /** Tournevis dans la main droite pendant un serrage. */
    public static final class OutilLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public OutilLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Vue v = VUES.get(player.getId());
            if (v == null || v.geste() != Montage.SERRAGE) return;
            ItemStack outil = new ItemStack(BuiltInRegistries.ITEM.get(TOURNEVIS));
            if (outil.isEmpty()) return;
            pose.pushPose();
            getParentModel().translateToHand(HumanoidArm.RIGHT, pose);
            pose.mulPose(Axis.XP.rotationDegrees(-90F));
            pose.mulPose(Axis.YP.rotationDegrees(180F));
            pose.translate(1F / 16F, 0.125F, -0.625F);
            Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(
                    player, outil, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, false, pose, buffers, light);
            pose.popPose();
        }
    }

    // ---- l'arme sur l'établi ----

    private static Mesure mesure(String id) {
        Armurerie.Craft c = Armurerie.craft(id);
        if (c == null) return null;
        Mesure m = MESURES.get(id);
        if (m != null && m.craft() == c) return m;
        Object model = TaczParts.modelFor(c.gun());
        List<Set<String>> os = new ArrayList<>(), autres = new ArrayList<>();
        Set<String> tous = new HashSet<>();
        for (Armurerie.Part p : c.parts()) {
            os.add(new HashSet<>(p.os()));
            tous.addAll(p.os());
        }
        for (int i = 0; i < os.size(); i++) autres.add(TaczParts.others(os, i));
        m = new Mesure(c, model, os, autres, model == null ? null : TaczParts.boxOf(model, tous, Set.of()));
        MESURES.put(id, m);
        return m;
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || VUES.isEmpty() || !Tacz.loaded()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        boolean drawn = false;
        for (Map.Entry<Integer, Vue> e : VUES.entrySet()) {
            Vue v = e.getValue();
            Entity who = mc.level.getEntity(e.getKey());
            BlockState state = etabli(v);
            if (who == null || state == null || v.pieces() == 0 || cam.distanceToSqr(v.pos().getCenter()) > LOIN) continue;
            Mesure m = mesure(v.craft());
            if (m == null || m.model() == null || m.box()[3] - m.box()[0] <= 0) continue;
            arme(event.getPoseStack(), buffers, v, state, m, cam);
            drawn = true;
        }
        if (drawn) buffers.endBatch();
    }

    private static void arme(PoseStack ps, MultiBufferSource buffers, Vue v, BlockState state, Mesure m, Vec3 cam) {
        double[] place = ((ArmurierBlock) state.getBlock()).place();
        float[] b = m.box();
        float len = b[3] - b[0];
        // un pistolet fait environ un demi-bloc, une arme longue un peu plus d'un bloc
        float taille = Mth.clamp(len * 0.36F, 0.45F, 1.2F) / len;
        float leve = leve(v);
        int light = LevelRenderer.getLightColor(Minecraft.getInstance().level, v.pos().above());
        ps.pushPose();
        ps.translate(v.pos().getX() + 0.5 - cam.x, v.pos().getY() - cam.y, v.pos().getZ() + 0.5 - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(-90F * ArmurierBlock.tour(state)));
        ps.translate(place[0] / 16 - 0.5, place[1] / 16 + 0.3 * leve, place[2] / 16 - 0.5 - 0.1 * leve);
        ps.mulPose(Axis.XP.rotationDegrees(-35F * leve));
        // couchée sur le flanc : la bouche du canon à droite du joueur, le bas de l'arme vers lui
        float s = TaczParts.miroir(m.model()) ? 1 : -1;
        Matrix4f couche = new Matrix4f(-1, 0, 0, 0, 0, 0, -1, 0, 0, s, 0, 0, 0, 0, 0, 1);
        ps.last().pose().mul(couche);
        ps.last().normal().mul(new Matrix3f(couche));
        ps.scale(taille, taille, taille);
        ps.translate(-(b[0] + b[3]) / 2, -(b[1] + b[4]) / 2, s > 0 ? -b[2] : -b[5]);
        float chute = 1 - smooth((Util.getMillis() - v.poseAt()) / 450F);
        for (int i = 0; i < m.os().size(); i++) {
            if ((v.pieces() >> i & 1) == 0 || m.os().get(i).isEmpty()) continue;
            ps.pushPose();
            // la pièce qu'on vient de poser descend à sa place
            if (i == v.derniere() && chute > 0) ps.translate(0, 0, s * 0.3F * chute / taille);
            TaczParts.drawLit(ps, buffers, m.model(), m.os().get(i), m.autres().get(i), light);
            ps.popPose();
        }
        ps.popPose();
    }
}
