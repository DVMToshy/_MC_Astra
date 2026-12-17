package fr.pandoramc.cuisine;

import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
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
 * Mini-jeux de cuisine (QTE) : touiller la marmite, faire sauter la poêle, découper sur la planche.
 * Le serveur demande au joueur d'ouvrir le mini-jeu, le joueur renvoie s'il a réussi.
 */
public final class Qte {
    public static final int MARMITE = 0, POELE = 1, PLANCHE = 2;

    /** Côté client : ouvre l'écran du mini-jeu (branché par le client). */
    public static Consumer<Start> opener = p -> {};

    private Qte() {}

    /** Serveur → client : lance le mini-jeu sur l'ustensile à cette position. */
    public record Start(BlockPos pos, int kind) implements CustomPacketPayload {
        public static final Type<Start> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "cuisine_qte"));
        public static final StreamCodec<ByteBuf, Start> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Start::pos, ByteBufCodecs.VAR_INT, Start::kind, Start::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : le mini-jeu est fini (réussi ou non). */
    public record Result(BlockPos pos, boolean ok) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "cuisine_qte_fin"));
        public static final StreamCodec<ByteBuf, Result> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Result::pos, ByteBufCodecs.BOOL, Result::ok, Result::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(Start.TYPE, Start.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p)));
        registrar.playToServer(Result.TYPE, Result.STREAM_CODEC, Qte::handleResult);
    }

    static void start(ServerPlayer player, BlockPos pos, int kind) {
        PacketDistributor.sendToPlayer(player, new Start(pos, kind));
    }

    private static void handleResult(Result payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            BlockPos pos = payload.pos();
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 100) return;
            if (player.level().getBlockEntity(pos) instanceof PotBlockEntity pot) pot.qteResult(player, payload.ok());
        });
    }
}
