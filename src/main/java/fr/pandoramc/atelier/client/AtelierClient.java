package fr.pandoramc.atelier.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.ambiance.AmbianceBlock;
import fr.pandoramc.armes.ArmurierBlock;
import fr.pandoramc.armes.Composants;
import fr.pandoramc.atelier.Atelier;
import fr.pandoramc.atelier.Atelier.Dossier;
import fr.pandoramc.atelier.Forge;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Ce que les autres voient d'un joueur au travail à une table : les ingrédients posés sur le plateau, les gestes du métier avec
 * l'outil dans la main, l'objet qui apparaît, puis l'objet fini soulevé devant les yeux.
 */
public final class AtelierClient {
    private static final float DEG = Mth.DEG_TO_RAD;
    private static final double LOIN = 32 * 32;
    private static final int FINAL_MS = 1500;

    private record Vue(BlockPos pos, Dossier dossier, String item, int phase, int posees, int coups, long at, long poseAt) {
        /** Au travail du métal, les ingrédients déjà posés. */
        boolean forge() {
            return dossier == Dossier.FORGE && phase == Atelier.TRAVAIL;
        }
    }

    private static final Map<Integer, Vue> VUES = new HashMap<>();

    private AtelierClient() {
    }

    static void recevoir(Atelier.VuePayload p) {
        Dossier d = Dossier.de(p.dossier());
        if (p.phase() == Atelier.FIN || d == null) {
            VUES.remove(p.entity());
            return;
        }
        Vue old = VUES.get(p.entity());
        long now = Util.getMillis();
        VUES.put(p.entity(), new Vue(p.pos(), d, p.item(), p.phase(), p.posees(), p.coups(), now,
                p.posees() != 0 && (old == null || old.posees() != p.posees()) ? now : old == null ? 0 : old.poseAt()));
    }

    public static boolean active(LivingEntity entity) {
        return entity instanceof Player && VUES.containsKey(entity.getId());
    }

    private static BlockState table(Vue v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        BlockState state = mc.level.getBlockState(v.pos());
        return state.getBlock() instanceof AmbianceBlock b && b.atelier() == v.dossier() ? state : null;
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** L'objet fini soulevé devant les yeux, 0 à 1. */
    private static float leve(Vue v) {
        float p = (Util.getMillis() - v.at()) / (float) FINAL_MS;
        return v.phase() != Atelier.FINAL ? 0 : smooth(p / 0.25F) * (1 - smooth((p - 0.8F) / 0.2F));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VUES.clear();
    }

    /** Le corps reste tourné vers la table ; l'objet fini n'est montré qu'un instant. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || VUES.isEmpty()) return;
        VUES.values().removeIf(v -> v.phase() == Atelier.FINAL && Util.getMillis() - v.at() > FINAL_MS);
        VUES.forEach((id, v) -> {
            BlockState state = table(v);
            if (state != null && mc.level.getEntity(id) instanceof Player p) {
                p.yBodyRot = p.yBodyRotO = ArmurierBlock.regard(state);
                if (v.forge()) {
                    long ms = Util.getMillis() - v.at();
                    p.yBodyRot += ForgeVue.cap(v.coups(), ms);
                    p.yBodyRotO += ForgeVue.cap(v.coups(), Math.max(0, ms - 50));
                    if (p.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) < LOIN) {
                        double x = Atelier.poste((AmbianceBlock) state.getBlock());
                        ForgeVue.particules(mc.level, v.pos(), state, v.coups(), x, 16);
                    }
                }
            }
        });
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && active(mc.player)) event.setCanceled(true);
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : les deux bras au-dessus du plateau, avec le geste du métier. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!(entity instanceof Player)) return;
        Vue v = VUES.get(entity.getId());
        if (v == null) return;
        long now = Util.getMillis();
        float t = (now % 1_000_000L) / 1000F;
        // au repos : les mains trient et ajustent les ingrédients
        float rx = 60 + 4 * Mth.sin(t * 6), ry = 18 + 7 * Mth.sin(t * 4.2F), rz = 0;
        float lx = 61 + 4 * Mth.sin(t * 5 + 2), ly = 20 + 6 * Mth.sin(t * 3.4F + 1);
        float head = 34, headY = 5 * Mth.sin(t * 1.4F);
        if (v.phase() == Atelier.TRAVAIL) switch (v.dossier()) {
            case FORGE -> {
                float[] p = ForgeVue.pose(v.coups());
                rx = p[0];
                ry = p[1];
                rz = p[2];
                lx = p[3];
                ly = p[4];
                head = p[5];
                headY = p[6];
            }
            case MENUISIER -> {
                rx = 58 + 15 * Mth.sin(t * 9);
                ry = 6;
                lx = 56;
                ly = 26;
            }
            case MUNITIONS -> {
                float k = smooth(0.5F + 0.6F * Mth.sin(t * 3.2F));
                rx = 50 + 60 * k;
                ry = -8;
                lx = 58;
                ly = 18;
            }
            case COUTURE -> {
                float k = smooth(0.5F + 0.5F * Mth.sin(t * 5));
                rx = 58 + 22 * k;
                ry = 20 + 4 * k;
                lx = 60;
                ly = 26;
                head = 42;
            }
            case PHARMACIE -> {
                rx = 74 + 2 * Mth.sin(t * 2);
                ry = 16;
                rz = 14 + 14 * smooth(0.5F + 0.6F * Mth.sin(t * 1.6F));
                lx = 60;
                ly = 18;
            }
            case ELECTRONIQUE -> {
                rx = 60 + 1.5F * Mth.sin(t * 7);
                ry = 14 + 9 * Mth.sin(t * 1.3F);
                lx = 60;
                ly = 24;
                head = 44;
            }
            case MECANICIEN -> {
                rx = 60 + 6 * Mth.cos(t * 7);
                ry = 16 + 9 * Mth.sin(t * 7);
                lx = 62;
                ly = 24;
            }
            case FORTUNE -> {
                // les deux mains tournent l'une autour de l'autre pour enrouler la corde
                rx = 60 + 13 * Mth.cos(t * 6);
                ry = 16 + 11 * Mth.sin(t * 6);
                lx = 60 - 8 * Mth.cos(t * 6);
                ly = 18 - 6 * Mth.sin(t * 6);
            }
        }
        else if (v.phase() == Atelier.FINAL) {
            float k = leve(v);
            rx = lx = 58 + 22 * k;
            ry = ly = 14 + 8 * k;
            head = 30 - 14 * k;
            headY = 0;
        } else {
            // la droite se lève puis pose l'ingrédient
            float p = (now - v.poseAt()) / 500F;
            if (p >= 0 && p < 1) rx += 26 * (1 - smooth(p));
        }
        model.rightArm.xRot = -rx * DEG;
        model.rightArm.yRot = -ry * DEG;
        model.rightArm.zRot = rz * DEG;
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

    public static void modeles(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event) {
        ForgeModele.enregistrer(event);
    }

    public static void filtres(net.neoforged.neoforge.client.event.RegisterShadersEvent event) {
        try {
            ForgeScene.filtre(event);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** L'outil du métier dans la main droite pendant le travail. */
    public static final class OutilLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public OutilLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Vue v = VUES.get(player.getId());
            if (v == null || v.phase() != Atelier.TRAVAIL) return;
            if (v.forge()) {
                pose.pushPose();
                getParentModel().translateToHand(HumanoidArm.RIGHT, pose);
                pose.translate(-1F / 16F, 9F / 16F, 0);
                ForgeVue.dansLaMain(pose, buffers, light, v.coups(), Util.getMillis() - v.at(), AtelierScreen.icone(v.item()));
                pose.popPose();
                return;
            }
            ItemStack outil = Fabrication.outil(v.dossier());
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

    // ---- sur le plateau ----

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || VUES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VUES.forEach((id, v) -> {
            BlockState state = table(v);
            if (state != null && mc.level.getEntity(id) instanceof Player p && cam.distanceToSqr(v.pos().getCenter()) < LOIN)
                plateau(event.getPoseStack(), buffers, v, state, p, cam);
        });
        buffers.endBatch();
    }

    private static void plateau(PoseStack ps, MultiBufferSource buffers, Vue v, BlockState state, Player joueur, Vec3 cam) {
        double mx = Atelier.poste((AmbianceBlock) state.getBlock()), mz = v.dossier() == Dossier.FORGE ? 7 : 4.5;
        List<Composants.Ingredient> l = Atelier.recettes(v.dossier()).stream().filter(r -> r.item().equals(v.item())).findFirst()
                .map(Composants.Recette::ingredients).orElse(List.of());
        // les ingrédients disparaissent un à un, l'objet grandit à leur place
        int partis = v.phase() == Atelier.FINAL ? l.size() : v.forge() ? l.size() : l.size() * v.coups() / v.dossier().coups();
        for (int i = partis; i < l.size(); i++) {
            if ((v.posees() >> i & 1) == 0) continue;
            double a = Math.PI * 2 * i / l.size();
            objet(ps, buffers, v, state, cam, l.get(i).item(), sur(v, state, joueur, mx + 6.5 * Math.cos(a), mz + 2.6 * Math.sin(a)), 0.22F, 40 * i, 0);
        }
        if (v.forge()) {
            int light = LevelRenderer.getLightColor(joueur.level(), v.pos().above());
            ForgeVue.surLEnclume(ps, buffers, state, cam, sur(v, state, joueur, mx, mz), AtelierScreen.icone(v.item()), v.coups(), Util.getMillis() - v.at(), light);
            ForgeVue.seau(ps, buffers, v.pos(), state, cam, v.coups(), light);
            return;
        }
        float k = v.phase() == Atelier.FINAL ? 1 : v.phase() == Atelier.TRAVAIL ? 0.35F + 0.65F * v.coups() / v.dossier().coups() : 0;
        if (k <= 0) return;
        float leve = leve(v);
        Vec3 p = sur(v, state, joueur, mx, mz);
        if (leve > 0) p = p.lerp(AmbianceBlock.point(v.pos(), state, mx, 23.5, 2.8), leve);
        objet(ps, buffers, v, state, cam, v.item(), p, 0.5F * k, 0, leve);
    }

    /** Le point du plateau sous (x, z), quel que soit ce qui traîne dessus. */
    private static Vec3 sur(Vue v, BlockState state, Player joueur, double x, double z) {
        Vec3 haut = AmbianceBlock.point(v.pos(), state, x, 24, z), bas = AmbianceBlock.point(v.pos(), state, x, 8, z);
        BlockHitResult hit = joueur.level().clip(new net.minecraft.world.level.ClipContext(haut, bas,
                net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, joueur));
        return hit.getType() == HitResult.Type.MISS ? AmbianceBlock.point(v.pos(), state, x, 16, z) : hit.getLocation();
    }

    /** Un objet couché sur le plateau ; {@code leve} : redressé dans les mains. */
    private static void objet(PoseStack ps, MultiBufferSource buffers, Vue v, BlockState state, Vec3 cam, String id, Vec3 p, float taille, float tourne, float leve) {
        Minecraft mc = Minecraft.getInstance();
        ps.pushPose();
        ps.translate(p.x - cam.x, p.y + 0.02 - cam.y, p.z - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(-90F * ArmurierBlock.tour(state) + tourne));
        ps.mulPose(Axis.XP.rotationDegrees(90 * (1 - leve)));
        ps.scale(taille, taille, taille);
        mc.getItemRenderer().renderStatic(AtelierScreen.icone(id), ItemDisplayContext.FIXED, LevelRenderer.getLightColor(mc.level, v.pos().above()),
                OverlayTexture.NO_OVERLAY, ps, buffers, mc.level, 0);
        ps.popPose();
    }
}
