package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.mob.Corps;
import fr.pandoramc.mob.Portage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Le corps porté sur les épaules ({@link Portage}), vu par tous : en travers derrière la nuque, la tête d'un côté et la croupe de
 * l'autre, qui retombent vers l'avant ; le porteur se penche et tient les deux bouts. Le corps est dessiné tel qu'il était au sol,
 * dépecé ou entamé, et plié sur les épaules point par point : cela marche pour n'importe quel mob.
 */
public final class PortageClient {
    /** Il se penche sous la charge. */
    private static final float PENCHE = 0.32F;
    private static final float ECHELLE = 0.9375F;

    private static final class Charge {
        final ClientLevel level;
        final CompoundTag corps;
        /** Le corps plié, dans le repère du buste (x à gauche, y vers le bas, z vers l'arrière), en blocs. Null tant qu'il n'est pas prêt. */
        @Nullable List<CarcasseClient.Morceau> forme;
        /** À la 1re personne : seulement les deux bouts, de chaque côté du regard. */
        List<CarcasseClient.Morceau> bouts = List.of();
        int essais = 0;
        int main;

        Charge(ClientLevel level, CompoundTag corps, int main) {
            this.level = level;
            this.corps = corps;
            this.main = main;
        }
    }

    private static final Map<Integer, Charge> CHARGES = new HashMap<>();

    private PortageClient() {}

    public static void recevoir(Portage.Vue v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (v.corps().isEmpty()) CHARGES.remove(v.joueur());
        else CHARGES.put(v.joueur(), new Charge(mc.level, v.corps(), mc.player == null ? 0 : mc.player.getInventory().selected));
    }

    public static boolean porte(@Nullable LivingEntity e) {
        return e instanceof Player && !CHARGES.isEmpty() && CHARGES.containsKey(e.getId());
    }

    // ---- la forme ----

    private static @Nullable List<CarcasseClient.Morceau> forme(Charge c, Player porteur) {
        if (c.forme != null || c.essais > 3) return c.forme;
        c.essais++;
        if (!(EntityType.create(c.corps, c.level).orElse(null) instanceof LivingEntity corps)) return null;
        // Un numéro à part, pour ne pas le confondre avec un vrai corps.
        corps.setId(-1000 - porteur.getId());
        corps.setPos(porteur.position());
        corps.setYRot(0);
        corps.setYBodyRot(0);
        corps.setYHeadRot(0);
        corps.setXRot(0);
        corps.yBodyRotO = corps.yHeadRotO = corps.yRotO = corps.xRotO = 0;
        PeauClient.Charge p = PeauClient.charge(corps, Corps.etat(corps));
        if (p == null) return null;
        PeauClient.Tronc t = p.tronc();
        float milieu = (t.u0() + t.u1()) / 2, travers = (t.v1() - t.v0()) / 2, vc = (t.v0() + t.v1()) / 2;
        for (CarcasseClient.Morceau m : p.faces()) {
            float[] f = m.f();
            for (int i = 0; i < f.length; i += 8) {
                float x = f[i], y = f[i + 1], z = f[i + 2], nx = f[i + 3], ny = f[i + 4], nz = f[i + 5];
                float[] q = plie(t.u(x, z) - milieu, y, t.v(x, z) - vc, travers);
                f[i] = -q[0] / ECHELLE;
                f[i + 1] = -q[1] / ECHELLE;
                f[i + 2] = q[2] / ECHELLE;
                f[i + 3] = -t.u(nx, nz);
                f[i + 4] = -ny;
                f[i + 5] = t.v(nx, nz);
            }
        }
        List<CarcasseClient.Morceau> bouts = new ArrayList<>();
        for (CarcasseClient.Morceau m : p.faces()) {
            float[] f = new float[m.f().length];
            int[] e = new int[m.i().length];
            int n = 0;
            for (int q = 0; q + 4 <= f.length / 8; q += 4) {
                float pres = Float.MAX_VALUE;
                for (int k = q; k < q + 4; k++) pres = Math.min(pres, Math.abs(m.f()[k * 8]));
                if (pres < 0.42F) continue;
                System.arraycopy(m.f(), q * 8, f, n * 8, 32);
                System.arraycopy(m.i(), q * 3, e, n * 3, 12);
                n += 4;
            }
            if (n > 0) bouts.add(new CarcasseClient.Morceau(m.type(), Arrays.copyOf(f, n * 8), Arrays.copyOf(e, n * 3)));
        }
        c.bouts = bouts;
        return c.forme = p.faces();
    }

    /** Un point du corps couché, une fois en travers des épaules : en long, en hauteur au-dessus des épaules, et vers l'arrière. */
    private static float[] plie(float s, float y, float v, float travers) {
        float loin = Math.max(0, Math.abs(s) - 0.2F), k = Mth.clamp(loin / 0.4F, 0, 1);
        k = k * k * (3 - 2 * k);
        // Les deux bouts passent devant les épaules et retombent.
        float tombe = loin * loin * 0.55F / (1 + loin);
        return new float[]{Math.signum(s) * (Math.abs(s) - 0.3F * tombe), y - tombe - 0.08F, v + travers + 0.17F - 0.26F * k};
    }

    private static void dessine(PoseStack ps, MultiBufferSource buffers, List<CarcasseClient.Morceau> forme, int lum) {
        CarcasseClient.dessine(ps, buffers, forme, new Vector3f(), lum);
    }

    // ---- vu de l'extérieur ----

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!porte(entity) || entity.isPassenger()) return;
        float a = Math.max(PENCHE, model.body.xRot), haut = 12 - 12 * Mth.cos(a), avant = -12 * Mth.sin(a) + (entity.isCrouching() ? 4 : 0);
        float bas = entity.isCrouching() ? 3.2F : 0;
        model.body.xRot = a;
        model.body.y = haut + bas;
        model.body.z = avant;
        model.head.y = haut + bas;
        model.head.z = avant;
        // Les deux mains tiennent ce qui pend de chaque côté.
        for (int i = 0; i < 2; i++) {
            var bras = i == 0 ? model.rightArm : model.leftArm;
            float cote = i == 0 ? -1 : 1;
            bras.x = 5 * cote;
            bras.y = haut + bas + 2 * Mth.cos(a);
            bras.z = avant + 2 * Mth.sin(a);
            float[] r = fr.pandoramc.defibrillateur.client.DefibrillateurClient.angles(new Vector3f(0.36F * cote, -0.62F, -0.7F).normalize());
            bras.setRotation(r[0], 0, r[1]);
        }
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.jacket.copyFrom(model.body);
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    public static final class CorpsLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public CorpsLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Charge c = CHARGES.get(player.getId());
            List<CarcasseClient.Morceau> forme = c == null || player.isInvisible() ? null : forme(c, player);
            if (forme == null) return;
            pose.pushPose();
            getParentModel().body.translateAndRotate(pose);
            dessine(pose, buffers, forme, light);
            pose.popPose();
        }
    }

    // ---- 1re personne ----

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (porte(Minecraft.getInstance().player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || CHARGES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !porte(p) || event.getCamera().isDetached() || mc.getCameraEntity() != p) return;
        float partiel = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = event.getPoseStack();
        int lum = LevelRenderer.getLightColor(p.level(), BlockPos.containing(p.getEyePosition()));
        // La marche balance un peu la charge.
        float pas = Mth.lerp(partiel, p.walkDistO, p.walkDist), balance = Mth.sin(pas * Mth.PI) * Mth.lerp(partiel, p.oBob, p.bob);
        List<CarcasseClient.Morceau> forme = forme(CHARGES.get(p.getId()), p);
        if (forme != null) {
            ps.pushPose();
            ps.mulPose(new Matrix4f().rotateY((180 - p.getViewYRot(partiel)) * Mth.DEG_TO_RAD));
            ps.translate(balance * 0.15F, -0.3F - Math.abs(balance) * 0.1F, -0.62F);
            ps.scale(-ECHELLE, -ECHELLE, ECHELLE);
            dessine(ps, buffers, CHARGES.get(p.getId()).bouts, lum);
            ps.popPose();
        }
        DepeceurClient.brasLeves(ps, buffers, p, balance, lum);
        buffers.endBatch();
    }

    /** Le jeu resserre la vue de quelqu'un de ralenti : pas ici. */
    @SubscribeEvent
    public static void onVue(net.neoforged.neoforge.client.event.ComputeFovModifierEvent event) {
        if (porte(event.getPlayer())) event.setNewFovModifier(1);
    }

    // ---- les mains prises ----

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!porte(mc.player)) return;
        if (event.isUseItem() && mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK && Portage.passage(mc.level.getBlockState(b.getBlockPos()))) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isUseItem()) PacketDistributor.sendToServer(new Portage.Poser());
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (CHARGES.isEmpty() || mc.level == null) return;
        CHARGES.entrySet().removeIf(e -> e.getValue().level != mc.level);
        if (!porte(mc.player)) return;
        mc.options.keySprint.setDown(false);
        mc.player.setSprinting(false);
        // Les deux mains tiennent le corps : on ne change pas d'objet.
        mc.player.getInventory().selected = CHARGES.get(mc.player.getId()).main;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        CHARGES.clear();
    }
}
