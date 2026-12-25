package fr.pandoramc.agriculture;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Resserrer un tuyau qui fuit avec la clé à molette : {@link #TOURS} clics quand l'aiguille passe dans le vert. Le serveur compte
 * les tours et vérifie la distance et l'outil ; les autres joueurs voient le bras tourner et entendent la clé.
 */
public final class Serrage {
    public static final String CLE = "cle_a_molette";
    public static final int TOURS = 3;
    public static final double PORTEE = 6;
    /** Deux tours ne peuvent pas être plus rapprochés, en ticks. */
    private static final int MINIMUM = 3;

    private record Essai(ServerLevel level, BlockPos pos, int tours, long heure) {}

    private static final Map<UUID, Essai> ESSAIS = new HashMap<>();
    /** Côté client : commence le mini-jeu (branché par SerrageClient). */
    public static Consumer<BlockPos> ouvreur = p -> {};

    private Serrage() {}

    static void commencer(ServerPlayer p, BlockPos pos) {
        if (!AgriReglages.oui("arrosage", TuyauBlock.FICHE, "serrage")) {
            Gestes.geste(p, Gestes.Type.SERRER);
            reparer(p, p.serverLevel(), pos);
            return;
        }
        ESSAIS.put(p.getUUID(), new Essai(p.serverLevel(), pos.immutable(), 0, p.level().getGameTime()));
        Gestes.montrer(p, Gestes.Type.SERRER, true);
        PacketDistributor.sendToPlayer(p, new Ouvre(pos));
    }

    private static void reparer(ServerPlayer p, ServerLevel level, BlockPos pos) {
        TuyauBlock.fuite(level, pos, false);
        level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7F, 1.5F);
        p.displayClientMessage(Component.literal("Boulons resserrés, le tuyau ne fuit plus"), true);
    }

    private static void coup(ServerPlayer p, boolean reussi) {
        Essai e = ESSAIS.get(p.getUUID());
        if (e == null) return;
        long h = e.level.getGameTime();
        if (reussi && h - e.heure < MINIMUM) return;
        boolean valide = reussi && p.isAlive() && p.serverLevel() == e.level && p.getEyePosition().distanceTo(Vec3.atCenterOf(e.pos)) <= PORTEE
                && ArrosoirItem.est(p.getMainHandItem(), CLE) && e.level.isLoaded(e.pos) && TuyauBlock.fuit(e.level.getBlockState(e.pos));
        int tours = e.tours + 1;
        if (valide && tours < TOURS) {
            ESSAIS.put(p.getUUID(), new Essai(e.level, e.pos, tours, h));
            e.level.playSound(null, e.pos, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 0.8F, 0.8F + tours * 0.2F);
            return;
        }
        ESSAIS.remove(p.getUUID());
        Gestes.montrer(p, Gestes.Type.SERRER, false);
        if (valide) reparer(p, e.level, e.pos);
    }

    /** Serveur → client : à toi de serrer. */
    public record Ouvre(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Ouvre> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_serrage"));
        public static final StreamCodec<ByteBuf, Ouvre> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Ouvre::pos, Ouvre::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un tour réussi, ou le geste abandonné. */
    public record Coup(boolean reussi) implements CustomPacketPayload {
        public static final Type<Coup> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_serrage_coup"));
        public static final StreamCodec<ByteBuf, Coup> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, Coup::reussi, Coup::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Ouvre.TYPE, Ouvre.STREAM_CODEC, (o, ctx) -> ctx.enqueueWork(() -> ouvreur.accept(o.pos())))
                .playToServer(Coup.TYPE, Coup.STREAM_CODEC, (c, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer p) coup(p, c.reussi());
                }));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        ESSAIS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ESSAIS.clear();
    }
}
