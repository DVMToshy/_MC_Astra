package fr.pandoramc.trappe.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import fr.pandoramc.flore.client.CueilleurClient;
import fr.pandoramc.mob.client.DepeceurClient;
import fr.pandoramc.trappe.TrappeBlockEntity;
import fr.pandoramc.trappe.Trappes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Le geste de celui qui déverrouille la trappe, vu par tous : à genoux au bord, les deux mains sur le volant qu'il tourne en
 * quatre fois. D'en dessous, il reste debout ou sur l'échelle, les bras levés. À la 1re personne, on voit ses deux bras.
 */
public final class TrappeGeste {
    private static final float GENOUX_MS = 450;
    /** Rayon des volants du dessus et du dessous, là où se posent les mains. */
    private static final float DESSUS = 4.85F / 16, DESSOUS = 3.85F / 16;

    private static final class Vue {
        final TrappeBlockEntity be;
        final boolean dessous;
        final Vec3 centre;
        final long startAt = Util.getMillis();
        long endAt;
        float penche = -1, avance;
        /** Du volant vers la main droite, avant de tourner. */
        final Vector3f droite = new Vector3f(1, 0, 0);

        Vue(TrappeBlockEntity be, Player p) {
            this.be = be;
            dessous = Trappes.dessous(p, be);
            centre = be.centre(dessous);
            oriente(p, 1);
        }

        void oriente(Player p, float partiel) {
            Vec3 d = centre.subtract(p.getPosition(partiel));
            if (d.horizontalDistance() < 0.25) d = Vec3.directionFromRotation(0, p.yBodyRot);
            droite.set((float) -d.z, 0, (float) d.x).normalize();
        }

        boolean fini() {
            return endAt != 0;
        }

        float force() {
            long now = Util.getMillis();
            float t = Mth.clamp(Math.min((now - startAt) / GENOUX_MS, fini() ? 1 - (now - endAt) / GENOUX_MS : 1), 0, 1);
            return t * t * (3 - 2 * t);
        }

        /** Une main, depuis le centre du volant ; {@code s} : 1 à droite, -1 à gauche. */
        Vector3f main(float s, float partiel) {
            float[] m = be.mains(partiel);
            Vector3f p = new Vector3f(droite).mul(s * (dessous ? DESSOUS : DESSUS)).rotateY(m[0] * Mth.DEG_TO_RAD);
            return p.add(0, dessous ? -0.02F - 0.07F * m[1] : 0.02F + 0.09F * m[1], 0);
        }
    }

    private static final Map<Integer, Vue> VUES = new HashMap<>();

    static {
        TrappeBlockEntity.surTour = be -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || be.getLevel() != mc.level || be.temps(0) > 40 || !(mc.level.getEntity(be.qui()) instanceof Player p)) return;
            Vue v = VUES.get(p.getId());
            if (v == null || v.be != be || v.fini()) VUES.put(p.getId(), new Vue(be, p));
        };
    }

    private TrappeGeste() {}

    public static boolean active(LivingEntity entity) {
        return !VUES.isEmpty() && entity instanceof Player && VUES.containsKey(entity.getId());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VUES.clear();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (VUES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        VUES.entrySet().removeIf(e -> {
            Vue v = e.getValue();
            if (mc.level == null || v.be.getLevel() != mc.level || !(mc.level.getEntity(e.getKey()) instanceof Player p)) return true;
            if (!v.fini() && (v.be.isRemoved() || v.be.phase() != TrappeBlockEntity.TOURNE || v.be.qui() != e.getKey())) v.endAt = now;
            if (v.fini()) return now - v.endAt > GENOUX_MS;
            Vec3 d = v.centre.subtract(p.position());
            double loin = d.horizontalDistance();
            if (loin > 0.3) p.yBodyRot = Mth.approachDegrees(p.yBodyRot, (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90F, 18F);
            // Il s'avance tout seul jusqu'au bord ; s'il repart, le serveur arrête tout.
            if (p == mc.player && !v.dessous && loin > Trappes.PLACE && v.be.temps(0) < Trappes.APPROCHE) {
                double pas = Math.min(0.16, loin - Trappes.PLACE) / loin;
                p.setDeltaMovement(d.x * pas, p.getDeltaMovement().y, d.z * pas);
            }
            return false;
        });
    }

    // ---- à la 1re personne ----

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && active(p)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || VUES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        Vue v = p == null ? null : VUES.get(p.getId());
        if (v == null || event.getCamera().isDetached() || mc.getCameraEntity() != p) return;
        float partiel = event.getPartialTick().getGameTimeDeltaPartialTick(true), k = v.force(), bas = 0.6F * (1 - k);
        v.oriente(p, partiel);
        int lum = LevelRenderer.getLightColor(p.level(), BlockPos.containing(p.getX(), p.getY() + 0.8, p.getZ()));
        Matrix4f vue = new Matrix4f().rotation(event.getCamera().rotation()), retour = new Matrix4f(vue).invert();
        Vector3f o = v.centre.subtract(event.getCamera().getPosition()).toVector3f();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (int i = 0; i < 2; i++) {
            float s = i == 0 ? 1 : -1;
            // Dans le repère de la vue : x à droite, y en haut, z vers nous.
            Vector3f main = new Vector3f(0.28F * s, -0.4F, -0.6F).lerp(retour.transformPosition(v.main(s, partiel).add(o)), k);
            main.y -= bas;
            Vector3f epaule = new Vector3f((v.dessous ? 0.5F : 0.7F) * s, -0.62F - bas, -0.05F);
            // Le poing se referme sur le volant : le bras va un peu plus loin.
            main.add(new Vector3f(main).sub(epaule).normalize().mul(0.05F));
            DepeceurClient.bras(event.getPoseStack(), buffers, p, vue, main, epaule, s, lum);
        }
        buffers.endBatch();
    }

    /** À genoux, les yeux descendent vers le volant. */
    @Nullable
    public static Vec3 oeil(Entity entity, boolean dehors, Vec3 position, float partiel) {
        Vue v = dehors || VUES.isEmpty() ? null : VUES.get(entity.getId());
        if (v == null || v.dessous || entity != Minecraft.getInstance().player || entity.isPassenger()) return null;
        return position.lerp(entity.getPosition(partiel).add(0, DepeceurClient.OEIL + 0.12, 0), v.force());
    }

    // ---- vu de l'extérieur ----

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (VUES.isEmpty() || !(entity instanceof Player p) || p.isPassenger()) return;
        Vue v = VUES.get(p.getId());
        Minecraft mc = Minecraft.getInstance();
        if (v == null || p == mc.player && mc.options.getCameraType().isFirstPerson() && mc.screen == null) return;
        float partiel = mc.getTimer().getGameTimeDeltaPartialTick(true), k = v.force();
        v.oriente(p, partiel);
        Matrix4f versModele = DepeceurClient.repere(p, partiel).invert();
        Vector3f o = v.centre.subtract(p.getPosition(partiel)).toVector3f();
        Vector3f[] mains = {versModele.transformPosition(v.main(1, partiel).add(o)), versModele.transformPosition(v.main(-1, partiel).add(o))};
        if (v.dessous) {
            ModelPart[] bras = {model.rightArm, model.leftArm};
            for (int i = 0; i < 2; i++) CueilleurClient.tend(bras[i], new Vector3f(bras[i].x, bras[i].y, bras[i].z), mains[i], k);
            model.head.xRot = Mth.lerp(k, model.head.xRot, -0.9F);
        } else {
            float[] a = CueilleurClient.agenouille(model, mains, versModele.transformPosition(new Vector3f(o)), v.penche, v.avance, k);
            v.penche = a[0];
            v.avance = a[1];
        }
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            for (ModelPart[] m : List.of(new ModelPart[] {pm.jacket, model.body}, new ModelPart[] {pm.rightPants, model.rightLeg}, new ModelPart[] {pm.leftPants, model.leftLeg},
                    new ModelPart[] {pm.rightSleeve, model.rightArm}, new ModelPart[] {pm.leftSleeve, model.leftArm})) m[0].copyFrom(m[1]);
        }
    }
}
