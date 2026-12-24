package fr.pandoramc.armes;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Qui monte quelle arme sur quel établi : le serveur garde les pièces déjà posées et le geste en cours, et les envoie à
 * tous ceux qui voient le joueur (arme posée sur l'établi et animation, voir client.MontageClient). Rien d'autre n'en
 * dépend : la réussite du craft est décidée dans {@link Armurerie}.
 */
public final class Montage {
    /** Gestes : au travail, pose d'une pièce, serrage au tournevis, dernière vérification, fin du montage. */
    public static final int TRAVAIL = 0, POSE = 1, SERRAGE = 2, FINAL = 3, FIN = 4;

    /** {@code pieces} : un bit par pièce posée ; {@code derniere} : la dernière posée (-1 = aucune). */
    private record Seance(BlockPos pos, String craft, int pieces, int geste, int derniere) {
    }

    private static final Map<UUID, Seance> SEANCES = new HashMap<>();
    /** Côté client, branché par l'affichage. */
    public static Consumer<VuePayload> receiver = p -> {};

    private Montage() {
    }

    /** Un autre joueur monte-t-il déjà une arme sur cet établi ? */
    static boolean occupe(ServerPlayer player, BlockPos pos) {
        for (Map.Entry<UUID, Seance> e : SEANCES.entrySet()) {
            if (e.getKey().equals(player.getUUID()) || !e.getValue().pos().equals(pos)) continue;
            ServerPlayer other = player.server.getPlayerList().getPlayer(e.getKey());
            if (other != null && other.level() == player.level()) return true;
        }
        return false;
    }

    static void start(ServerPlayer player, BlockPos pos, Armurerie.Craft craft) {
        placer(player, pos);
        SEANCES.put(player.getUUID(), new Seance(pos, craft.id(), 0, TRAVAIL, -1));
        send(player);
    }

    static void stop(ServerPlayer player) {
        if (SEANCES.remove(player.getUUID()) != null) send(player);
    }

    /** Colle le joueur à l'établi, tourné vers l'arme, si la place est libre (sinon il se tourne seulement). */
    private static void placer(ServerPlayer player, BlockPos pos) {
        BlockState state = player.level().getBlockState(pos);
        if (state.getBlock() instanceof ArmurierBlock block) placer(player, state, block.poste(state, pos));
    }

    /** Pose le joueur à ce point, tourné vers la machine {@code state}. */
    public static void placer(ServerPlayer player, BlockState state, Vec3 at) {
        if (player.isPassenger()) return;
        AABB box = player.getBoundingBox().move(at.x - player.getX(), 0, at.z - player.getZ());
        boolean libre = player.level().noCollision(player, box) && !player.level().noCollision(player, box.move(0, -0.6, 0));
        player.connection.teleport(libre ? at.x : player.getX(), player.getY(), libre ? at.z : player.getZ(), ArmurierBlock.regard(state), 35F);
    }

    private static VuePayload vue(ServerPlayer player) {
        Seance s = SEANCES.get(player.getUUID());
        return s == null ? new VuePayload(player.getId(), BlockPos.ZERO, "", 0, FIN, -1)
                : new VuePayload(player.getId(), s.pos(), s.craft(), s.pieces(), s.geste(), s.derniere());
    }

    private static void send(ServerPlayer player) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, vue(player));
    }

    // ---- événements ----

    /** Un joueur en voit un autre : il reçoit ce qu'il est en train de monter. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer) {
            PacketDistributor.sendToPlayer(viewer, vue(target));
        }
    }

    /** Mort, poussé loin de l'établi ou établi cassé : le montage n'est plus affiché. */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 10 != 3) return;
        Seance s = SEANCES.get(player.getUUID());
        if (s == null) return;
        if (!player.isAlive() || player.distanceToSqr(s.pos().getCenter()) > 12
                || !(player.level().getBlockState(s.pos()).getBlock() instanceof ArmurierBlock)) stop(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SEANCES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SEANCES.clear();
    }

    // ---- réseau ----

    /** Serveur → clients : ce que fait ce joueur à l'établi ({@code geste} FIN = plus rien). */
    public record VuePayload(int entity, BlockPos pos, String craft, int pieces, int geste, int derniere) implements CustomPacketPayload {
        public static final Type<VuePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "montage_vue"));
        public static final StreamCodec<FriendlyByteBuf, VuePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, VuePayload::entity, BlockPos.STREAM_CODEC, VuePayload::pos,
                ByteBufCodecs.stringUtf8(64), VuePayload::craft, ByteBufCodecs.VAR_INT, VuePayload::pieces,
                ByteBufCodecs.VAR_INT, VuePayload::geste, ByteBufCodecs.VAR_INT, VuePayload::derniere, VuePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le geste que le joueur vient de faire ({@code piece} : la pièce posée). */
    public record GestePayload(int geste, int piece) implements CustomPacketPayload {
        public static final Type<GestePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "montage_geste"));
        public static final StreamCodec<FriendlyByteBuf, GestePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, GestePayload::geste, ByteBufCodecs.VAR_INT, GestePayload::piece, GestePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void registerPayloads(PayloadRegistrar r) {
        r.playToClient(VuePayload.TYPE, VuePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> receiver.accept(p)));
        r.playToServer(GestePayload.TYPE, GestePayload.STREAM_CODEC, Montage::handle);
    }

    private static void handle(GestePayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            Player who = ctx.player();
            if (!(who instanceof ServerPlayer player)) return;
            Seance s = SEANCES.get(player.getUUID());
            if (s == null || p.geste() < TRAVAIL || p.geste() > FIN) return;
            if (p.geste() == FIN) {
                stop(player);
                return;
            }
            int pieces = s.pieces(), derniere = s.derniere();
            if (p.geste() == POSE) {
                if (p.piece() < 0 || p.piece() >= Armurerie.MAX_PARTS) return;
                pieces |= 1 << p.piece();
                derniere = p.piece();
            }
            Seance next = new Seance(s.pos(), s.craft(), pieces, p.geste(), derniere);
            if (next.equals(s)) return;
            SEANCES.put(player.getUUID(), next);
            send(player);
        });
    }
}
