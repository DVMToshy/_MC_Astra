package fr.pandoramc.armes.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.ArmurierBlock;
import fr.pandoramc.armes.Composants;
import fr.pandoramc.armes.ComposantsBlock;
import fr.pandoramc.armes.Usinage;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Travail à la machine à composants vu dans le monde, par tous les joueurs proches : le mandrin et la pièce brute tournent,
 * la fraise et le volant aussi, des étincelles sautent, le joueur tourne le volant, puis soulève la pièce finie pour la regarder.
 */
public final class UsinageClient {
    private static final float DEG = Mth.DEG_TO_RAD;
    private static final double LOIN = 48 * 48;
    /** Axes du modèle, en pixels : mandrin (y, z), fraise (x, z), volant (x, y). */
    private static final float MANDRIN_Y = 19.6F, MANDRIN_Z = 9F, FRAISE_X = 7.6F, FRAISE_Z = 9F, VOLANT_X = 3F, VOLANT_Y = 14.4F;
    private static final ModelResourceLocation MANDRIN = modele("mandrin"), FRAISE = modele("fraise"), VOLANT = modele("volant"),
            PIECE = modele("piece"), PIECE_BOIS = modele("piece_bois");
    private static final Direction[] FACES = {null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    /** {@code debut} : quand la phase a commencé, en millisecondes de ce client. */
    private record Vue(BlockPos pos, String item, int phase, long debut, long duree, boolean bois) {
        float avance() {
            return Mth.clamp((Util.getMillis() - debut) / (float) Math.max(1, duree), 0, 1);
        }
    }

    private static final Map<Integer, Vue> VUES = new HashMap<>();
    private static final RandomSource RANDOM = RandomSource.create();

    private UsinageClient() {
    }

    public static void init() {
        Usinage.receiver = p -> {
            if (p.phase() == Usinage.FIN) VUES.remove(p.entity());
            else VUES.put(p.entity(), new Vue(p.pos(), p.item(), p.phase(), Util.getMillis() - p.ecoule() * 50L, p.duree() * 50L, bois(p.item())));
        };
        Usinage.onResult = p -> {
            if (Minecraft.getInstance().screen instanceof ComposantsScreen s) s.result(p);
            else if (!p.ok() && Minecraft.getInstance().player != null)
                Minecraft.getInstance().player.displayClientMessage(net.minecraft.network.chat.Component.literal(p.text()), true);
        };
        Composants.opener = pos -> Minecraft.getInstance().setScreen(new ComposantsScreen(pos));
        Composants.LISTENERS.add(() -> {
            if (Minecraft.getInstance().screen instanceof ComposantsScreen s) s.refresh();
        });
    }

    private static ModelResourceLocation modele(String nom) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/machine/" + nom));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (ModelResourceLocation m : List.of(MANDRIN, FRAISE, VOLANT, PIECE, PIECE_BOIS)) event.register(m);
    }

    /** Pièce surtout en bois (crosse, poignée…) : c'est du bois qui tourne dans la machine. */
    private static boolean bois(String item) {
        Composants.Recette r = Composants.recette(item);
        return r != null && !r.ingredients().isEmpty() && r.ingredients().get(0).item().equals("pandoramc:planche");
    }

    public static boolean active(LivingEntity entity) {
        return entity instanceof Player && VUES.containsKey(entity.getId());
    }

    /** Avancée du travail de ce joueur, 0 à 1 (-1 : il ne travaille pas). */
    static float avance(Player player) {
        Vue v = VUES.get(player.getId());
        return v == null || v.phase() != Usinage.TRAVAIL ? -1 : v.avance();
    }

    private static BlockState machine(Vue v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        BlockState state = mc.level.getBlockState(v.pos());
        return state.getBlock() instanceof ComposantsBlock ? state : null;
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** La pièce finie soulevée devant les yeux, 0 à 1. */
    private static float leve(Vue v) {
        float p = v.avance();
        return v.phase() != Usinage.FINAL ? 0 : smooth(p / 0.3F) * (1 - smooth((p - 0.82F) / 0.18F));
    }

    /** Angle du volant (degrés) : la main le suit. */
    private static float volant() {
        return (Util.getMillis() % 3_600_000L) * 0.12F % 360F;
    }

    // ---- le joueur ----

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VUES.clear();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || VUES.isEmpty() || mc.isPaused()) return;
        // la fin n'est pas arrivée (joueur parti hors de vue pendant ce temps) : on n'affiche pas un travail sans fin
        VUES.values().removeIf(v -> Util.getMillis() - v.debut() > v.duree() + 3000);
        VUES.forEach((id, v) -> {
            BlockState state = machine(v);
            if (state == null || !(mc.level.getEntity(id) instanceof Player p)) return;
            p.yBodyRot = ArmurierBlock.regard(state);
            p.yBodyRotO = p.yBodyRot;
            if (v.phase() == Usinage.TRAVAIL) copeaux(mc, v, state);
        });
    }

    /** Étincelles ou copeaux sous l'outil et sous la fraise, et bruit de la machine. */
    private static void copeaux(Minecraft mc, Vue v, BlockState state) {
        RandomSource r = mc.level.random;
        ParticleOptions quoi = v.bois() ? new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_PLANKS.defaultBlockState()) : ParticleTypes.ELECTRIC_SPARK;
        for (int i = 0; i < 2; i++) {
            if (r.nextInt(3) == 0) continue;
            Vec3 p = i == 0 ? point(state, v.pos(), 4.6, 19.6, 8.2) : point(state, v.pos(), FRAISE_X, 20.5, FRAISE_Z);
            Vec3 d = point(state, BlockPos.ZERO, 8 + r.nextGaussian() * 3, 0, 5 - r.nextFloat() * 6).subtract(0.5, 0, 0.5);
            Particle etincelle = mc.particleEngine.createParticle(quoi, p.x, p.y, p.z, d.x * 0.5, 0.08 + r.nextFloat() * 0.1, d.z * 0.5);
            if (etincelle != null && !v.bois()) etincelle.setColor(1F, 0.65F + r.nextFloat() * 0.25F, 0.25F);
        }
        if (!v.bois() && r.nextInt(8) == 0) {
            Vec3 p = point(state, v.pos(), 4.6, 20.5, 8.6);
            mc.level.addParticle(ParticleTypes.WHITE_SMOKE, p.x, p.y, p.z, 0, 0.01, 0);
        }
        if (mc.level.getGameTime() % 9 == 0) {
            Vec3 p = v.pos().getCenter();
            mc.level.playLocalSound(p.x, p.y, p.z, v.bois() ? SoundEvents.UI_STONECUTTER_TAKE_RESULT : SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS,
                    0.16F, 0.6F + r.nextFloat() * 0.12F, false);
        }
    }

    /** Un point du modèle (pixels, tourné vers le nord) dans le monde. */
    private static Vec3 point(BlockState state, BlockPos pos, double x, double y, double z) {
        double a = x / 16 - 0.5, b = z / 16 - 0.5;
        Vec3 o = new Vec3(pos.getX() + 0.5, pos.getY() + y / 16, pos.getZ() + 0.5);
        return switch (ArmurierBlock.tour(state)) {
            case 1 -> o.add(-b, 0, a);
            case 2 -> o.add(-a, 0, -b);
            case 3 -> o.add(b, 0, -a);
            default -> o.add(a, 0, b);
        };
    }

    /** Vue de plus près pendant le travail. */
    @SubscribeEvent
    public static void onCamera(CalculateDetachedCameraDistanceEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ComposantsScreen && mc.player != null && active(mc.player)) event.setDistance(1.8F);
    }

    /** Les mains sont à la machine : rien au premier plan. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && active(mc.player)) event.setCanceled(true);
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : la droite tourne le volant, la gauche se tient au banc, tête baissée. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!(entity instanceof Player)) return;
        Vue v = VUES.get(entity.getId());
        if (v == null) return;
        float a = volant() * DEG, t = (Util.getMillis() % 1_000_000L) / 50F;
        float rx = 54 + 7 * Mth.cos(a), ry = 4 + 7 * Mth.sin(a);
        float lx = 58 + 2.5F * Mth.sin(t * 0.13F), ly = 6 + 3 * Mth.sin(t * 0.09F);
        float head = 28 + 2 * Mth.sin(t * 0.06F), headY = 4 + 5 * Mth.sin(t * 0.05F);
        if (v.phase() == Usinage.FINAL) {
            float k = leve(v);
            rx = lx = 58 + 20 * k;
            ry = ly = 8 + 14 * k;
            head = 28 - 8 * k;
            headY = 0;
        }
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

    // ---- la machine ----

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || VUES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        PoseStack ps = event.getPoseStack();
        for (Vue v : VUES.values()) {
            BlockState state = machine(v);
            if (state == null || cam.distanceToSqr(v.pos().getCenter()) > LOIN) continue;
            int light = LevelRenderer.getLightColor(mc.level, v.pos().above());
            ps.pushPose();
            ps.translate(v.pos().getX() + 0.5 - cam.x, v.pos().getY() - cam.y, v.pos().getZ() + 0.5 - cam.z);
            ps.mulPose(Axis.YP.rotationDegrees(-90F * ArmurierBlock.tour(state)));
            ps.translate(-0.5, 0, -0.5);
            if (v.phase() == Usinage.TRAVAIL) tourne(ps, buffers, v, light);
            else piece(ps, buffers, v, light);
            ps.popPose();
        }
        buffers.endBatch();
    }

    private static void tourne(PoseStack ps, MultiBufferSource buffers, Vue v, int light) {
        // démarre et s'arrête en douceur
        float t = (Util.getMillis() - v.debut()) / 1000F, vite = t < 1 ? t * t / 2 : t - 0.5F;
        ps.pushPose();
        ps.translate(0, MANDRIN_Y / 16, MANDRIN_Z / 16);
        ps.mulPose(Axis.XP.rotationDegrees(vite * 760F % 360F));
        ps.pushPose();
        ps.translate(0, -MANDRIN_Y / 16, -MANDRIN_Z / 16);
        dessine(ps, buffers, MANDRIN, light);
        ps.popPose();
        // la pièce brute maigrit à mesure qu'on la taille
        float k = 1.2F - 0.5F * v.avance();
        ps.scale(1, k, k);
        ps.translate(0, -MANDRIN_Y / 16, -MANDRIN_Z / 16);
        dessine(ps, buffers, v.bois() ? PIECE_BOIS : PIECE, light);
        ps.popPose();

        ps.pushPose();
        // la fraise monte et descend un peu en tournant
        ps.translate(FRAISE_X / 16, (0.25F * Mth.sin(t * 1.7F) + 0.15F) / 16, FRAISE_Z / 16);
        ps.mulPose(Axis.YP.rotationDegrees(vite * 1100F % 360F));
        ps.translate(-FRAISE_X / 16, 0, -FRAISE_Z / 16);
        dessine(ps, buffers, FRAISE, light);
        ps.popPose();

        ps.pushPose();
        ps.translate(VOLANT_X / 16, VOLANT_Y / 16, 0);
        ps.mulPose(Axis.ZP.rotationDegrees(volant()));
        ps.translate(-VOLANT_X / 16, -VOLANT_Y / 16, 0);
        dessine(ps, buffers, VOLANT, light);
        ps.popPose();
    }

    /** La pièce finie quitte la machine pour les mains du joueur. */
    private static void piece(PoseStack ps, MultiBufferSource buffers, Vue v, int light) {
        ItemStack stack = Composants.stack(v.item(), 1);
        if (stack.isEmpty() || v.avance() >= 1) return;
        float k = smooth(v.avance() / 0.3F);
        ps.pushPose();
        ps.translate(6.5F / 16, (MANDRIN_Y + 2.5F * k + 2.5F * Mth.sin(k * Mth.PI)) / 16, (MANDRIN_Z - 6.5F * k) / 16);
        ps.mulPose(Axis.YP.rotationDegrees(180 + 25 * Mth.sin(v.avance() * 7) * k));
        ps.scale(0.8F, 0.8F, 0.8F);
        Minecraft mc = Minecraft.getInstance();
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, ps, buffers, mc.level, 0);
        ps.popPose();
    }

    /** Dessine un modèle ; chaque face est ombrée selon son orientation du moment, comme un bloc. */
    private static void dessine(PoseStack ps, MultiBufferSource buffers, ModelResourceLocation id, int light) {
        BakedModel model = Minecraft.getInstance().getModelManager().getModel(id);
        VertexConsumer out = buffers.getBuffer(RenderType.cutout());
        PoseStack.Pose last = ps.last();
        for (Direction f : FACES) {
            RANDOM.setSeed(42L);
            for (BakedQuad q : model.getQuads(null, f, RANDOM)) {
                int[] d = q.getVertices();
                int n = d.length / 4;
                Vector3f a = sommet(d, 0), b = sommet(d, n).sub(a), c = sommet(d, 2 * n).sub(a);
                Vector3f normale = last.normal().transform(b.cross(c)).normalize();
                float s = normale.x * normale.x * 0.6F + normale.z * normale.z * 0.8F + normale.y * normale.y * (normale.y > 0 ? 1F : 0.5F);
                out.putBulkData(last, q, s, s, s, 1F, light, OverlayTexture.NO_OVERLAY);
            }
        }
    }

    private static Vector3f sommet(int[] d, int i) {
        return new Vector3f(Float.intBitsToFloat(d[i]), Float.intBitsToFloat(d[i + 1]), Float.intBitsToFloat(d[i + 2]));
    }
}
