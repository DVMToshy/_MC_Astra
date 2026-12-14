package fr.pandoramc.staff;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Serveur → client : grade du joueur (pour le menu F6). */
public record GradePayload(String grade) implements CustomPacketPayload {
    public static final Type<GradePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "grade"));
    public static final StreamCodec<ByteBuf, GradePayload> STREAM_CODEC =
            ByteBufCodecs.stringUtf8(32).map(GradePayload::new, GradePayload::grade);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(GradePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientStaff.grade = Grade.byId(payload.grade()));
    }
}
