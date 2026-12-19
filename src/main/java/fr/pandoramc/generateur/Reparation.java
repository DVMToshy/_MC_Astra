package fr.pandoramc.generateur;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Réparation du groupe électrogène en panne : clic droit avec le tournevis = mini-jeu
 * (dévisser le capot, rebrancher les fils, relancer le moteur au bon moment).
 * Le serveur ouvre le mini-jeu chez le joueur ; le joueur renvoie s'il a réussi.
 */
public final class Reparation {
    /** Côté client : ouvre l'écran du mini-jeu (branché par le client). */
    public static Consumer<Start> opener = p -> {};

    /** Qui répare quel générateur, et jusqu'à quand (ticks du jeu). */
    private record Pending(UUID player, long until) {}
    private static final Map<GlobalPos, Pending> PENDING = new HashMap<>();
    /** Durée max d'une réparation (le mini-jeu dure 75 s au plus). */
    private static final long MAX_TICKS = 20 * 95;

    private Reparation() {}

    public record Start(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Start> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "generateur_reparer"));
        public static final StreamCodec<ByteBuf, Start> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Start::pos, Start::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** ok = réparé ; shock = le joueur s'est pris une décharge (mauvais fil, moteur qui cale). */
    public record Result(BlockPos pos, boolean ok, boolean shock) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "generateur_reparer_fin"));
        public static final StreamCodec<ByteBuf, Result> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Result::pos, ByteBufCodecs.BOOL, Result::ok, ByteBufCodecs.BOOL, Result::shock, Result::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(Start.TYPE, Start.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p)));
        registrar.playToServer(Result.TYPE, Result.STREAM_CODEC, Reparation::handleResult);
    }

    /** Lance le mini-jeu ; false si quelqu'un d'autre est déjà en train de réparer ce générateur. */
    static boolean start(ServerPlayer player, BlockPos pos) {
        GlobalPos key = GlobalPos.of(player.level().dimension(), pos.immutable());
        long now = player.level().getGameTime();
        Pending p = PENDING.get(key);
        if (p != null && now < p.until() && !p.player().equals(player.getUUID())) {
            player.displayClientMessage(Component.literal("Quelqu'un est déjà en train de le réparer."), true);
            return false;
        }
        PENDING.put(key, new Pending(player.getUUID(), now + MAX_TICKS));
        PacketDistributor.sendToPlayer(player, new Start(pos.immutable()));
        return true;
    }

    private static void handleResult(Result payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            BlockPos pos = payload.pos();
            GlobalPos key = GlobalPos.of(player.level().dimension(), pos);
            Pending p = PENDING.remove(key);
            if (p == null || !p.player().equals(player.getUUID()) || player.level().getGameTime() > p.until()) return;
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 100) return;
            var state = player.level().getBlockState(pos);
            if (!(state.getBlock() instanceof GeneratorBlock gen)) return;
            if (payload.ok()) gen.repaired(player.level(), pos, state, player);
            else gen.failed(player.level(), pos, player, payload.shock());
        });
    }
}
