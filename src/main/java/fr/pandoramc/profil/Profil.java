package fr.pandoramc.profil;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.personnage.Personnage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Profil du joueur (touche F7). Pour l'instant, seule la fiche d'identité est vraie : le joueur demande la sienne
 * au serveur. Les compétences et les quêtes ne sont que des écrans, remplis d'exemples (voir assets/pandoramc/profil).
 */
public final class Profil {
    private Profil() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(Profil::registerPayloads);
    }

    /** Client → serveur : « donne-moi ma fiche ». */
    public record DemandePayload() implements CustomPacketPayload {
        public static final Type<DemandePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "profil_demande"));
        public static final StreamCodec<FriendlyByteBuf, DemandePayload> STREAM_CODEC = StreamCodec.unit(new DemandePayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : prénom, nom, âge, ville et histoire du joueur (vide = personnage pas encore créé). */
    public record FichePayload(CompoundTag data) implements CustomPacketPayload {
        public static final Type<FichePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "profil_fiche"));
        public static final StreamCodec<FriendlyByteBuf, FichePayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeNbt(p.data()), buf -> {
                    CompoundTag tag = buf.readNbt();
                    return new FichePayload(tag == null ? new CompoundTag() : tag);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(DemandePayload.TYPE, DemandePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new FichePayload(fiche(player)));
        }));
        registrar.playToClient(FichePayload.TYPE, FichePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(
                () -> fr.pandoramc.profil.client.ProfilScreen.fiche = p.data()));
    }

    private static CompoundTag fiche(ServerPlayer player) {
        CompoundTag data = player.getData(Personnage.DATA);
        CompoundTag out = new CompoundTag();
        for (String cle : new String[]{"prenom", "nom", "ville", "histoire"}) out.putString(cle, data.getString(cle));
        out.putInt("age", data.getInt("age"));
        return out;
    }
}
