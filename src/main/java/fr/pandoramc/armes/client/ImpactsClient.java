package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.armes.Impacts;
import fr.pandoramc.armes.Impacts.Impact;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Dessine les impacts gardés par le serveur : le même petit trou noir que TaCZ, une fois la braise du tir éteinte. */
public final class ImpactsClient {
    /** Même taille que chez TaCZ : un dixième de bloc. */
    private static final float DEMI = 0.05F;
    /** Moins que TaCZ (5 mm) : la braise des deux premières secondes passe devant. */
    private static final float DECOLLE = 0.003F;
    private static final RenderType TROU = RenderType.entityCutoutNoCullZOffset(ResourceLocation.withDefaultNamespace("textures/misc/white.png"));

    /** Un impact proche, prêt à dessiner. */
    private record Vu(Vec3 centre, Vector3f[] coins, Direction face, int lumiere) {}

    private static final Long2ObjectMap<List<Impact>> CHUNKS = new Long2ObjectOpenHashMap<>();
    private static List<Vu> vus = List.of();
    private static int ticks;

    private ImpactsClient() {}

    public static void init() {
        Impacts.recu = (c, l) -> CHUNKS.put(c.toLong(), new ArrayList<>(l));
        Impacts.ajoute = i -> {
            List<Impact> l = CHUNKS.computeIfAbsent(ChunkPos.asLong(i.pos()), k -> new ArrayList<>());
            l.add(i);
            while (l.size() > Impacts.max()) l.remove(0);
        };
    }

    private static void vider() {
        CHUNKS.clear();
        vus = List.of();
    }

    @SubscribeEvent
    public static void onDecharge(ChunkEvent.Unload event) {
        if (event.getLevel().isClientSide()) CHUNKS.remove(event.getChunk().getPos().toLong());
    }

    @SubscribeEvent
    public static void onMonde(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) vider();
    }

    @SubscribeEvent
    public static void onDepart(ClientPlayerNetworkEvent.LoggingOut event) {
        vider();
    }

    /** Dix fois par seconde : lesquels sont proches, pas trop vieux, et encore sur leur bloc. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (++ticks % 2 != 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || CHUNKS.isEmpty() || !Impacts.actif()) {
            vus = List.of();
            return;
        }
        Vec3 oeil = mc.gameRenderer.getMainCamera().getPosition();
        int d = Impacts.distance();
        long t = mc.level.getGameTime();
        List<Vu> l = new ArrayList<>();
        for (var e : CHUNKS.long2ObjectEntrySet()) {
            long c = e.getLongKey();
            if (Math.abs(ChunkPos.getX(c) * 16 + 8 - oeil.x) > d + 8 || Math.abs(ChunkPos.getZ(c) * 16 + 8 - oeil.z) > d + 8) continue;
            e.getValue().removeIf(i -> i.fini(t));
            for (Impact i : e.getValue()) {
                Vec3 p = new Vec3(i.pos().getX() + i.x(), i.pos().getY() + i.y(), i.pos().getZ() + i.z());
                if (p.distanceToSqr(oeil) < (double) d * d && colle(mc.level, i)) l.add(vu(mc.level, i, p));
            }
        }
        vus = l;
    }

    /** Porte ouverte, bloc cassé : le trou ne flotte pas dans le vide. */
    private static boolean colle(ClientLevel level, Impact i) {
        BlockState s = level.getBlockState(i.pos());
        if (!s.is(i.bloc())) return false;
        VoxelShape forme = s.getCollisionShape(level, i.pos());
        return !forme.isEmpty() && forme.bounds().intersects(i.x() - 0.1, i.y() - 0.1, i.z() - 0.1, i.x() + 0.1, i.y() + 0.1, i.z() + 0.1);
    }

    private static Vu vu(ClientLevel level, Impact i, Vec3 p) {
        Quaternionf q = i.face().getRotation();
        Vector3f[] coins = {new Vector3f(-DEMI, DECOLLE, -DEMI), new Vector3f(-DEMI, DECOLLE, DEMI), new Vector3f(DEMI, DECOLLE, DEMI), new Vector3f(DEMI, DECOLLE, -DEMI)};
        for (Vector3f c : coins) c.rotate(q);
        return new Vu(p, coins, i.face(), LevelRenderer.getLightColor(level, i.pos().relative(i.face())));
    }

    @SubscribeEvent
    public static void onRendu(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || vus.isEmpty()) return;
        Vec3 oeil = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer b = buffers.getBuffer(TROU);
        PoseStack.Pose pose = event.getPoseStack().last();
        for (Vu v : vus) {
            float x = (float) (v.centre.x - oeil.x), y = (float) (v.centre.y - oeil.y), z = (float) (v.centre.z - oeil.z);
            for (int k = 0; k < 4; k++) {
                Vector3f c = v.coins[k];
                b.addVertex(pose, x + c.x, y + c.y, z + c.z).setColor(0xFF000000).setUv(k < 2 ? 0 : 1, k == 0 || k == 3 ? 0 : 1)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(v.lumiere).setNormal(pose, v.face.getStepX(), v.face.getStepY(), v.face.getStepZ());
            }
        }
        buffers.endBatch(TROU);
    }
}
