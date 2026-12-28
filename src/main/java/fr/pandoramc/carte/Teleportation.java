package fr.pandoramc.carte;

import java.util.Map;
import java.util.WeakHashMap;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Clic droit sur la carte du monde : le serveur pose le joueur à la surface, à cet endroit. */
public final class Teleportation {
    private static final int ATTENTE = 10;
    private static final Map<ServerPlayer, Integer> DERNIERE = new WeakHashMap<>();

    private Teleportation() {}

    /** La carte du monde est un outil de construction : créatif et spectateur seulement. */
    public static boolean permise(Player joueur) {
        return joueur.isCreative() || joueur.isSpectator();
    }

    public record Aller(int x, int z) implements CustomPacketPayload {
        public static final Type<Aller> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carte_aller"));
        public static final StreamCodec<FriendlyByteBuf, Aller> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, Aller::x, ByteBufCodecs.INT, Aller::z, Aller::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Aller.TYPE, Aller.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer joueur) aller(joueur, p.x(), p.z());
        }));
    }

    private static void aller(ServerPlayer joueur, int x, int z) {
        ServerLevel monde = joueur.serverLevel();
        if (!permise(joueur) || monde.dimensionType().hasCeiling()) return;
        int tick = joueur.server.getTickCount();
        Integer avant = DERNIERE.get(joueur);
        if (avant != null && tick - avant < ATTENTE) return;
        DERNIERE.put(joueur, tick);
        if (!monde.getWorldBorder().isWithinBounds(new BlockPos(x, 0, z))) {
            joueur.displayClientMessage(Component.translatable("pandoramc.carte_monde.bordure"), true);
            return;
        }
        monde.getChunk(x >> 4, z >> 4);
        int y = monde.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        joueur.stopRiding();
        // au-dessus du vide (End), on garde sa hauteur
        joueur.teleportTo(monde, x + 0.5, y <= monde.getMinBuildHeight() ? joueur.getY() : y, z + 0.5, joueur.getYRot(), joueur.getXRot());
    }
}
