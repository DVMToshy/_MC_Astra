package fr.pandoramc.carte;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carnet.Carnet;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Où sont les autres joueurs, pour la carte du monde : un joueur ne connaît que ceux qui sont près de lui, il demande donc
 * les autres au serveur tant que sa carte est ouverte.
 */
public final class PositionsJoueurs {
    /** Temps entre deux demandes, en ticks. */
    public static final int RYTHME = 10;
    private static final Map<ServerPlayer, Integer> DERNIERE = new WeakHashMap<>();

    /** Côté client : la carte ouverte. */
    public static Consumer<List<Joueur>> recevoir = joueurs -> {};

    private PositionsJoueurs() {}

    public record Joueur(UUID id, String nom, float x, float z, float angle) {
        static final StreamCodec<FriendlyByteBuf, Joueur> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Joueur::id, ByteBufCodecs.STRING_UTF8, Joueur::nom,
                ByteBufCodecs.FLOAT, Joueur::x, ByteBufCodecs.FLOAT, Joueur::z, ByteBufCodecs.FLOAT, Joueur::angle, Joueur::new);
    }

    public record Demande() implements CustomPacketPayload {
        public static final Type<Demande> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carte_joueurs_demande"));
        public static final StreamCodec<FriendlyByteBuf, Demande> STREAM_CODEC = StreamCodec.unit(new Demande());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Reponse(List<Joueur> joueurs) implements CustomPacketPayload {
        public static final Type<Reponse> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carte_joueurs"));
        public static final StreamCodec<FriendlyByteBuf, Reponse> STREAM_CODEC =
                Joueur.STREAM_CODEC.apply(ByteBufCodecs.list()).map(Reponse::new, Reponse::joueurs);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Demande.TYPE, Demande.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer joueur) repondre(joueur);
        })).playToClient(Reponse.TYPE, Reponse.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> recevoir.accept(p.joueurs())));
    }

    private static void repondre(ServerPlayer joueur) {
        if (!Teleportation.permise(joueur)) return;
        int tick = joueur.server.getTickCount();
        Integer avant = DERNIERE.get(joueur);
        if (avant != null && tick - avant < RYTHME / 2) return;
        DERNIERE.put(joueur, tick);
        List<Joueur> autres = new ArrayList<>();
        for (ServerPlayer p : joueur.serverLevel().players()) {
            // comme en jeu, un spectateur n'est vu que par les autres spectateurs
            if (p == joueur || p.isSpectator() && !joueur.isSpectator()) continue;
            autres.add(new Joueur(p.getUUID(), Carnet.rpName(p), (float) p.getX(), (float) p.getZ(), p.getYHeadRot()));
        }
        PacketDistributor.sendToPlayer(joueur, new Reponse(autres));
    }
}
