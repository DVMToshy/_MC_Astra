package fr.pandoramc.station;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Paquets réseau des stations (client → serveur). */
public final class StationNetwork {
    private StationNetwork() {}

    /** Nouveau nom tapé par l'admin dans le menu de configuration. */
    public record RenamePayload(String name) implements CustomPacketPayload {
        public static final Type<RenamePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "station_rename"));
        public static final StreamCodec<ByteBuf, RenamePayload> STREAM_CODEC =
                ByteBufCodecs.stringUtf8(StationConfig.MAX_NAME_LENGTH * 4).map(RenamePayload::new, RenamePayload::name);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(RenamePayload.TYPE, RenamePayload.STREAM_CODEC, StationNetwork::handleRename);
    }

    private static void handleRename(RenamePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().hasPermissions(2) && context.player().containerMenu instanceof StationEditMenu menu) {
                menu.rename(payload.name());
            }
        });
    }
}
