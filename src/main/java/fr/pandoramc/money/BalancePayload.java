package fr.pandoramc.money;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Serveur → client : soldes du joueur, en centimes (en poche, en banque). */
public record BalancePayload(long cash, long bank) implements CustomPacketPayload {
    public static final Type<BalancePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "balance"));
    public static final StreamCodec<ByteBuf, BalancePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, BalancePayload::cash,
            ByteBufCodecs.VAR_LONG, BalancePayload::bank,
            BalancePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BalancePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ClientMoney.cash = payload.cash();
            ClientMoney.bank = payload.bank();
        });
    }
}
