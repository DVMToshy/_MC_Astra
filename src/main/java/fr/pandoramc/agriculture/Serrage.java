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
 * Resserrer un tuyau qui fuit avec la clé à molette : le joueur tourne la clé à la souris (voir SerrageClient) et envoie où en est
 * la vis. Le serveur vérifie la distance, l'outil et la vitesse, et montre la vis qui s'enfonce aux autres joueurs.
 */
public final class Serrage {
    public static final String CLE = "cle_a_molette";
    public static final double PORTEE = 6;
    /** Un tour de clé ne peut pas aller plus vite, en ticks. */
    private static final float TOUR = 8;
    /** Sans nouvelles pendant une minute, un autre joueur peut prendre la place. */
    private static final int OUBLI = 1200;

    private record Essai(ServerLevel level, BlockPos pos, long heure) {}

    private static final Map<UUID, Essai> ESSAIS = new HashMap<>();
    /** Côté client : approche la caméra de la vis (branché par SerrageClient). */
    public static Consumer<BlockPos> ouvreur = p -> {};

    private Serrage() {}

    /** Tours de clé pour serrer une vis à fond. */
    public static int tours() {
        return Math.max(1, AgriReglages.v("arrosage", TuyauBlock.FICHE, "tours"));
    }

    static void commencer(ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        if (!AgriReglages.oui("arrosage", TuyauBlock.FICHE, "serrage")) {
            Gestes.geste(p, Gestes.Type.SERRER);
            reparer(level, pos);
            return;
        }
        long h = level.getGameTime();
        for (Map.Entry<UUID, Essai> e : ESSAIS.entrySet()) {
            if (e.getKey().equals(p.getUUID()) || e.getValue().level != level || !e.getValue().pos.equals(pos) || h - e.getValue().heure > OUBLI) continue;
            p.displayClientMessage(Component.literal("Quelqu’un resserre déjà cette vis"), true);
            return;
        }
        ESSAIS.put(p.getUUID(), new Essai(level, pos.immutable(), h));
        Gestes.montrer(p, Gestes.Type.SERRER, true);
        PacketDistributor.sendToPlayer(p, new Ouvre(pos));
    }

    private static void reparer(ServerLevel level, BlockPos pos) {
        TuyauBlock.fuite(level, pos, false);
        level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7F, 1.5F);
    }

    /** {@code serre} : 0 à 100, ou négatif si le joueur s'en va. */
    private static void tourner(ServerPlayer p, int serre) {
        Essai e = ESSAIS.get(p.getUUID());
        if (e == null) return;
        boolean valide = serre >= 0 && p.isAlive() && p.serverLevel() == e.level && p.getEyePosition().distanceTo(Vec3.atCenterOf(e.pos)) <= PORTEE
                && ArrosoirItem.est(p.getMainHandItem(), CLE) && e.level.isLoaded(e.pos) && TuyauBlock.fuit(e.level.getBlockState(e.pos));
        if (!valide || !(e.level.getBlockEntity(e.pos) instanceof FuiteBlockEntity f)) {
            finir(p);
            return;
        }
        long h = e.level.getGameTime();
        // Plus vite que la main ne peut tourner : la vis n'avance que de ce qui est possible.
        int avance = Math.round(Math.min(60, h - e.heure + 3) * 100 / (TOUR * tours())), avant = f.serre();
        int n = Math.min(Math.min(serre, 100), avant + avance);
        ESSAIS.put(p.getUUID(), new Essai(e.level, e.pos, h));
        if (n == avant) return;
        f.serrer(n);
        if (n / 10 != avant / 10) e.level.playSound(p, e.pos, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 0.6F, 0.7F + n * 0.006F);
        if (n < 100) return;
        finir(p);
        reparer(e.level, e.pos);
    }

    private static void finir(ServerPlayer p) {
        ESSAIS.remove(p.getUUID());
        Gestes.montrer(p, Gestes.Type.SERRER, false);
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

    /** Client → serveur : où en est la vis, 0 à 100 ; négatif : le joueur arrête. */
    public record Tourne(int serre) implements CustomPacketPayload {
        public static final Type<Tourne> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_serrage_tourne"));
        public static final StreamCodec<ByteBuf, Tourne> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Tourne::serre, Tourne::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Ouvre.TYPE, Ouvre.STREAM_CODEC, (o, ctx) -> ctx.enqueueWork(() -> ouvreur.accept(o.pos())))
                .playToServer(Tourne.TYPE, Tourne.STREAM_CODEC, (c, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer p) tourner(p, c.serre());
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
