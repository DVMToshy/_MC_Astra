package fr.pandoramc.defibrillateur.client;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.client.SoinsAnimations;
import fr.pandoramc.defibrillateur.Defibrillateur;
import fr.pandoramc.defibrillateur.Defibrillateur.Appareil;
import fr.pandoramc.defibrillateur.Defibrillateur.Lien;
import fr.pandoramc.loot.client.SearchAnimations;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Le défibrillateur en service, vu par tout le monde : deux câbles vont de l'appareil aux électrodes, dans les mains du
 * soignant puis collées sur la poitrine du joueur couché, et son corps se soulève à chaque choc.
 */
public final class DefibrillateurClient {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    private static final int NOEUDS = 28, PANS = 5;
    private static final double RAYON = 0.016;
    private static final int[] CABLES = {0xFF2B2D33, 0xFF8C2B2B};
    private static final int COQUE = 0xFFE9ECEF, GEL = 0xFF5E93C4, BOUTON = 0xFF3A3D44;
    /** Bras tendus de celui qui tient les électrodes. */
    private static final float BRAS_X = -1.0F, BRAS_Y = -0.12F;
    /** Durée de la secousse d'un choc. */
    private static final float CHOC_MS = 520;
    /** Trajet d'une électrode de la main à la poitrine, et sa taille, pour ceux qui regardent. */
    private static final float POSE_MS = 220, GRANDE = 1.3F;
    /** Du modèle d'un joueur, en pixels, à son corps couché. */
    private static final Matrix4f MODELE = new Matrix4f().scale(-0.9375F, -0.9375F, 0.9375F).translate(0, -1.501F, 0).scale(1 / 16F);

    /** Où se collent les électrodes, en pixels du buste : sous la clavicule droite, et sur les côtes à gauche. */
    public static final Vector3f[] PLACES = {new Vector3f(-2.1F, 2.6F, -2.5F), new Vector3f(2.3F, 7.6F, -2.5F)};

    /** @param collees moment où chaque électrode a touché la poitrine, 0 si elle est encore en main */
    private record Tendu(ClientLevel level, Lien lien, long depuis, long[] collees) {}

    private static final Map<BlockPos, Tendu> LIENS = new HashMap<>();
    /** Joueur → moment de son dernier choc. */
    private static final Map<Integer, Long> CHOCS = new HashMap<>();
    /** Le clic droit doit être relâché avant de servir à nouveau. */
    private static boolean attendre;
    /** Vue d'avant le mini-jeu, qui se joue à la première personne. */
    @Nullable
    private static CameraType avant;

    private DefibrillateurClient() {}

    public static void init() {
        Defibrillateur.receveur = p -> {
            Minecraft mc = Minecraft.getInstance();
            if (p.soignant() < 0) LIENS.remove(p.pos());
            else if (mc.level != null) LIENS.put(p.pos(), new Tendu(mc.level, p, Util.getMillis(), new long[2]));
            attendre = true;
        };
        Defibrillateur.choqueur = p -> CHOCS.put(p.cible(), Util.getMillis());
    }

    /** Les électrodes que ce joueur tient ou a posées, ou null. */
    @Nullable
    private static Lien lien(@Nullable Player player) {
        if (player == null || LIENS.isEmpty()) return null;
        for (Tendu t : LIENS.values()) if (t.level == player.level() && t.lien.soignant() == player.getId()) return t.lien;
        return null;
    }

    /** Il a les électrodes en main, sans mini-jeu en cours. */
    private static boolean tient(@Nullable Player player) {
        Lien l = lien(player);
        return l != null && l.cible() < 0;
    }

    // --- Commandes --------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        Minecraft mc = Minecraft.getInstance();
        HitResult vise = mc.hitResult;
        BlockPos bloc = vise instanceof BlockHitResult b && vise.getType() == HitResult.Type.BLOCK ? b.getBlockPos() : null;
        Lien l = lien(mc.player);
        if (l == null && (!attendre || bloc == null || Defibrillateur.appareil(mc.level, bloc) == null)) return;
        event.setCanceled(true);
        event.setSwingHand(l != null && !attendre);
        if (l == null || attendre || event.getHand() != InteractionHand.MAIN_HAND) return;
        attendre = true;
        PacketDistributor.sendToServer(new Defibrillateur.Clic(l.pos().equals(bloc)));
    }

    /** Au bout du câble, on ne peut plus s'éloigner. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.keyUse.isDown()) attendre = false;
        if (!CHOCS.isEmpty()) CHOCS.values().removeIf(d -> Util.getMillis() - d > CHOC_MS);
        LIENS.values().removeIf(t -> t.level != mc.level);
        LocalPlayer p = mc.player;
        Lien l = lien(p);
        if (l != null && l.cible() >= 0) {
            if (avant == null) avant = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        } else if (avant != null) {
            mc.options.setCameraType(avant);
            avant = null;
        }
        if (l == null) return;
        Vec3 d = p.position().subtract(Vec3.atBottomCenterOf(l.pos()));
        double loin = d.length(), max = Appareil.de(l.appareil()).cable();
        if (loin <= max || d.horizontalDistanceSqr() < 1.0E-4) return;
        Vec3 n = new Vec3(d.x, 0, d.z).normalize(), v = p.getDeltaMovement();
        double dehors = v.x * n.x + v.z * n.z, tire = Math.min(0.25, (loin - max) * 0.3);
        p.setDeltaMovement(v.subtract(n.scale(Math.max(0, dehors) + tire)));
    }

    // --- Le choc ----------------------------------------------------------------------------------

    /** Force de la secousse, de 1 à 0. */
    public static float secousse(@Nullable LivingEntity e) {
        Long d = e == null || CHOCS.isEmpty() ? null : CHOCS.get(e.getId());
        if (d == null) return 0;
        float t = (Util.getMillis() - d) / CHOC_MS;
        return t >= 1 ? 0 : (1 - t) * (1 - t);
    }

    /** Le corps couché se cambre, puis retombe. À appeler une fois le corps placé. */
    public static void secouer(LivingEntity e, PoseStack stack) {
        Matrix4f saut = saut(e);
        if (saut != null) stack.mulPose(saut);
    }

    @Nullable
    private static Matrix4f saut(LivingEntity e) {
        float s = secousse(e);
        if (s <= 0) return null;
        float saut = Mth.sin(Mth.sqrt(1 - Mth.sqrt(s)) * Mth.PI);
        return new Matrix4f().translate(0, 0.751F, -0.16F * saut).rotate(Axis.XP.rotationDegrees(-9F * saut))
                .rotate(Axis.ZP.rotationDegrees(2.5F * s * Mth.sin(Util.getMillis() * 0.06F))).translate(0, -0.751F, 0);
    }

    // --- Les bras du soignant ---------------------------------------------------------------------

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (LIENS.isEmpty() || !(entity instanceof Player player) || !tient(player)) return;
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player && mc.options.getCameraType().isFirstPerson() && mc.screen == null) return;
        model.rightArm.setRotation(BRAS_X, BRAS_Y, 0);
        model.leftArm.setRotation(BRAS_X, -BRAS_Y, 0);
        if (model instanceof PlayerModel<?> pm) {
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    /** Le soignant écarte les bras du joueur couché, qui cacheraient sa poitrine. À appeler une fois sa pose placée. */
    public static void degager(HumanoidModel<?> model, LivingEntity entity) {
        if (LIENS.isEmpty()) return;
        for (Tendu t : LIENS.values()) {
            if (t.lien.cible() != entity.getId() || t.level != entity.level()) continue;
            float k = Mth.clamp((Util.getMillis() - t.depuis) / 350F, 0F, 1F);
            k = k * k * (3 - 2 * k);
            for (boolean droite : new boolean[] {true, false}) {
                ModelPart bras = droite ? model.rightArm : model.leftArm;
                bras.setRotation(Mth.lerp(k, bras.xRot, 0F), Mth.lerp(k, bras.yRot, 0F), Mth.lerp(k, bras.zRot, droite ? 0.5F : -0.5F));
                if (model instanceof PlayerModel<?> pm) (droite ? pm.rightSleeve : pm.leftSleeve).copyFrom(bras);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!tient(p)) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        for (boolean droite : new boolean[] {true, false}) {
            SearchAnimations.arm(event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(), p, droite, 0.45F);
        }
    }

    /** Pendant le mini-jeu, le nom au-dessus du joueur couché cacherait sa poitrine et les électrodes. */
    @SubscribeEvent
    public static void onNom(RenderNameTagEvent event) {
        for (Tendu t : LIENS.values()) if (t.lien.cible() == event.getEntity().getId()) event.setCanRender(TriState.FALSE);
    }

    // --- Câbles et électrodes ---------------------------------------------------------------------

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || LIENS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float partiel = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        TextureAtlasSprite s = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(TEXTURE);
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-camera.x, -camera.y, -camera.z);
        for (Tendu t : LIENS.values()) {
            if (t.level != mc.level || !(mc.level.getEntity(t.lien.soignant()) instanceof Player soignant)) continue;
            BlockState etat = mc.level.getBlockState(t.lien.pos());
            if (!etat.hasProperty(HorizontalDirectionalBlock.FACING)) continue;
            Player cible = mc.level.getEntity(t.lien.cible()) instanceof Player c ? c : null;
            for (int i = 0; i < 2; i++) {
                Matrix4f electrode = electrode(soignant, cible, i, t, partiel);
                Vec3 bout = Vec3.ZERO;
                boolean cachee = electrode == null;
                if (cachee) bout = main(soignant, i, partiel);
                else {
                    Vector3f v = electrode.transformPosition(new Vector3f(0, 0, -0.5F));
                    bout = new Vec3(v.x, v.y, v.z);
                }
                cable(ps, buffers.getBuffer(Sheets.solidBlockSheet()), s, mc.level, prise(etat, t.lien, i), bout, CABLES[i]);
                if (!cachee) dessiner(ps, buffers.getBuffer(Sheets.solidBlockSheet()), s, electrode, LevelRenderer.getLightColor(mc.level, BlockPos.containing(bout.x, bout.y + 0.1, bout.z)));
            }
        }
        ps.popPose();
        buffers.endBatch(Sheets.solidBlockSheet());
    }

    /** Où le câble sort de l'appareil. */
    private static Vec3 prise(BlockState etat, Lien l, int i) {
        // Pixels du modèle, l'avant au nord.
        double[] p = switch (Appareil.de(l.appareil())) {
            case SIMPLE -> new double[] {5 + 6 * i, 6.5, 5.9};
            case PORTABLE -> new double[] {13.9, 4 + 2 * i, 7 + 2 * i};
            case HOPITAL -> new double[] {4.5 + 7 * i, 10.6, 10.8};
        };
        double x = p[0] / 16 - 0.5, z = p[2] / 16 - 0.5;
        float a = etat.getValue(HorizontalDirectionalBlock.FACING).toYRot() * Mth.DEG_TO_RAD - Mth.PI;
        return new Vec3(l.pos().getX() + 0.5 + x * Mth.cos(a) - z * Mth.sin(a), l.pos().getY() + p[1] / 16, l.pos().getZ() + 0.5 + x * Mth.sin(a) + z * Mth.cos(a));
    }

    /** Main droite (0) ou gauche (1) de celui qui tient les électrodes. */
    private static Vec3 main(Player j, int i, float partiel) {
        double cote = i == 0 ? 1 : -1;
        if (j == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            Vec3 f = j.getViewVector(partiel), d = Vec3.directionFromRotation(0, j.getViewYRot(partiel) + 90);
            return j.getEyePosition(partiel).add(d.scale(0.3 * cote)).add(d.cross(f).scale(-0.36)).add(f.scale(0.66));
        }
        Vector3f v = bras(j, i, partiel).transformPosition(new Vector3f(0, 10.5F, 0));
        return new Vec3(v.x, v.y, v.z);
    }

    /** Du bras tendu, en pixels autour de l'épaule, au monde. */
    private static Matrix4f bras(Player j, int i, float partiel) {
        float cote = i == 0 ? 1 : -1;
        Vec3 pieds = j.getPosition(partiel);
        return new Matrix4f().translate((float) pieds.x, (float) pieds.y, (float) pieds.z)
                .mul(Impact.base(Blessures.pose(j, Mth.rotLerp(partiel, j.yBodyRotO, j.yBodyRot))))
                .translate(-5 * cote, 2, 0).rotateY(BRAS_Y * cote).rotateX(BRAS_X);
    }

    /** Place d'une électrode dans le monde : pixels, le gel vers +z ; null si le mini-jeu la dessine lui-même. */
    @Nullable
    private static Matrix4f electrode(Player soignant, @Nullable Player cible, int i, Tendu t, float partiel) {
        Minecraft mc = Minecraft.getInstance();
        boolean moi = soignant == mc.player && mc.options.getCameraType().isFirstPerson();
        if (cible != null) {
            boolean collee = SoinsAnimations.avance(soignant.getId()) * (2 + 2 * Appareil.de(t.lien.appareil()).chocs) > i + 0.85F;
            if (!collee && moi) return null;
            // Vue par les autres, elle reste dans la main du soignant jusqu'à la poitrine.
            if (collee && t.collees[i] == 0) t.collees[i] = Util.getMillis();
            float pose = collee ? Mth.clamp((Util.getMillis() - t.collees[i]) / POSE_MS, 0F, 1F) : 0;
            Matrix4f bras = moi || pose == 1 ? null : SoinsAnimations.bras(soignant, i == 0, partiel);
            if (bras != null) tenue(bras);
            if (bras != null && !collee) return bras;
            Matrix4f buste = SoinsAnimations.partie(cible, partiel, Impact.CORPS), saut = saut(cible);
            // Collée, elle se soulève avec le corps.
            if (saut != null) buste.mul(new Matrix4f(MODELE).invert()).mul(saut).mul(MODELE);
            Vec3 pieds = cible.getPosition(partiel);
            Vector3f p = PLACES[i];
            Matrix4f place = new Matrix4f().translate((float) pieds.x, (float) pieds.y, (float) pieds.z).mul(buste).translate(p.x, p.y, p.z - (collee ? 0 : 3.5F))
                    .rotateZ(i == 0 ? 0.35F : 0.5F);
            if (!moi) place.scale(GRANDE);
            return bras == null ? place : bras.lerp(place, pose);
        }
        if (moi) {
            Vec3 m = main(soignant, i, partiel);
            return new Matrix4f().translate((float) m.x, (float) m.y, (float) m.z).rotateY((180 - soignant.getViewYRot(partiel)) * Mth.DEG_TO_RAD)
                    .rotateX(-soignant.getViewXRot(partiel) * Mth.DEG_TO_RAD).rotateX(-0.9F).rotateZ(i == 0 ? 0.3F : -0.3F).scale(-0.05F, -0.05F, 0.05F);
        }
        return tenue(bras(soignant, i, partiel));
    }

    /** Au bout d'un bras tendu, le gel vers l'avant. */
    private static Matrix4f tenue(Matrix4f bras) {
        return bras.translate(0, 11, 0).rotateX(Mth.HALF_PI).scale(GRANDE);
    }

    /** Une plaque blanche, son gel bleu dessous et le bouton du câble dessus. */
    private static void dessiner(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Matrix4f m, int lum) {
        boite(ps, vc, s, m, -1.35F, -1.75F, -0.25F, 1.35F, 1.75F, 0.1F, COQUE, lum);
        boite(ps, vc, s, m, -1.1F, -1.5F, 0.1F, 1.1F, 1.5F, 0.2F, GEL, lum);
        boite(ps, vc, s, m, -0.45F, -0.45F, -0.6F, 0.45F, 0.45F, -0.25F, BOUTON, lum);
    }

    private static void boite(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2,
                              int couleur, int lum) {
        Vector3f milieu = new Vector3f((x1 + x2) / 2, (y1 + y2) / 2, (z1 + z2) / 2), demi = new Vector3f((x2 - x1) / 2, (y2 - y1) / 2, (z2 - z1) / 2);
        for (Direction d : Direction.values()) {
            Vector3f n = d.step(), u = d.getAxis() == Direction.Axis.Y ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0), w = new Vector3f(n).cross(u);
            Vector3f dehors = m.transformDirection(new Vector3f(n)).normalize();
            for (int k = 0; k < 4; k++) {
                float a = k == 0 || k == 3 ? 1 : -1, b = k < 2 ? 1 : -1;
                Vector3f q = m.transformPosition(new Vector3f(milieu.x + demi.x * (n.x + u.x * a + w.x * b), milieu.y + demi.y * (n.y + u.y * a + w.y * b),
                        milieu.z + demi.z * (n.z + u.z * a + w.z * b)));
                point(ps, vc, s, q.x, q.y, q.z, dehors.x, dehors.y, dehors.z, couleur, lum);
            }
        }
    }

    /** Un câble qui pend, et traîne au sol s'il touche. */
    private static void cable(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Level level, Vec3 a, Vec3 b, int couleur) {
        double creux = 0.35 + 0.12 * a.distanceTo(b);
        Vec3[] v = new Vec3[NOEUDS];
        for (int i = 0; i < NOEUDS; i++) {
            double t = i / (NOEUDS - 1.0);
            v[i] = a.lerp(b, t).subtract(0, creux * 4 * t * (1 - t), 0);
            if (i > 0 && i < NOEUDS - 1) v[i] = sol(level, v[i]);
        }
        Vec3[][] rond = new Vec3[NOEUDS][PANS];
        int[] lum = new int[NOEUDS];
        Vec3 u = new Vec3(0, 1, 0);
        for (int i = 0; i < NOEUDS; i++) {
            Vec3 d = v[Math.min(NOEUDS - 1, i + 1)].subtract(v[Math.max(0, i - 1)]).normalize();
            u = u.subtract(d.scale(u.dot(d)));
            u = u.lengthSqr() < 1.0E-4 ? d.cross(new Vec3(1, 0, 0.3)).normalize() : u.normalize();
            Vec3 w = d.cross(u);
            for (int k = 0; k < PANS; k++) rond[i][k] = u.scale(Mth.cos(k * Mth.TWO_PI / PANS)).add(w.scale(Mth.sin(k * Mth.TWO_PI / PANS)));
            lum[i] = LevelRenderer.getLightColor(level, BlockPos.containing(v[i].x, v[i].y + 0.1, v[i].z));
        }
        for (int i = 1; i < NOEUDS; i++) for (int k = 0; k < PANS; k++) {
            int m = (k + 1) % PANS;
            rond(ps, vc, s, v[i - 1], rond[i - 1][k], couleur, lum[i - 1]);
            rond(ps, vc, s, v[i - 1], rond[i - 1][m], couleur, lum[i - 1]);
            rond(ps, vc, s, v[i], rond[i][m], couleur, lum[i]);
            rond(ps, vc, s, v[i], rond[i][k], couleur, lum[i]);
        }
    }

    private static void rond(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vec3 c, Vec3 n, int couleur, int lum) {
        point(ps, vc, s, (float) (c.x + n.x * RAYON), (float) (c.y + n.y * RAYON), (float) (c.z + n.z * RAYON), (float) n.x, (float) n.y, (float) n.z, couleur, lum);
    }

    private static void point(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, float x, float y, float z, float nx, float ny, float nz, int couleur, int lum) {
        vc.addVertex(ps.last(), x, y, z).setColor(couleur).setUv(s.getU(0.5F), s.getV(0.5F)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(lum)
                .setNormal(ps.last(), nx, ny, nz);
    }

    /** Un point sous le dessus d'un bloc remonte dessus (deux blocs de haut au plus). */
    private static Vec3 sol(Level level, Vec3 v) {
        for (int k = 0; k < 2; k++) {
            BlockPos p = BlockPos.containing(v.x, v.y - RAYON, v.z);
            VoxelShape f = level.getBlockState(p).getCollisionShape(level, p);
            double x = v.x - p.getX(), z = v.z - p.getZ(), haut = -1;
            for (var b : f.toAabbs()) if (x >= b.minX && x <= b.maxX && z >= b.minZ && z <= b.maxZ) haut = Math.max(haut, b.maxY);
            if (haut < 0 || p.getY() + haut + RAYON <= v.y) return v;
            v = new Vec3(v.x, p.getY() + haut + RAYON + 0.001, v.z);
        }
        return v;
    }
}
