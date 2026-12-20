package fr.pandoramc.station;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Réglages du système PNJ › Marchands (menu F6 › Systèmes › PNJ), gardés dans la sauvegarde du monde :
 * de combien la péremption des aliments ralentit dans le coffre de vente des marchands de faction.
 */
public final class MerchantSettings {
    /** Ralentissement de la péremption dans le coffre de vente, en % (0 = normale, 100 = ne périme plus). */
    public static final int DEFAULT_SLOW = 50;

    private static int slowPct = DEFAULT_SLOW;
    /** Côté client : appelé quand de nouveaux réglages arrivent (l'écran se met à jour). */
    public static Runnable listener = () -> {};

    private MerchantSettings() {}

    public static int chestSlowPct() {
        return slowPct;
    }

    static class Data extends SavedData {
        int slow = DEFAULT_SLOW;

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_marchands");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            if (tag.contains("PeremptionRalentie")) data.slow = Math.clamp(tag.getInt("PeremptionRalentie"), 0, 100);
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putInt("PeremptionRalentie", slow);
            return tag;
        }
    }

    /** Serveur → client : les réglages ; client → serveur : un administrateur les change. */
    public record SettingsPayload(int slow) implements CustomPacketPayload {
        public static final Type<SettingsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "marchands_reglages"));
        public static final StreamCodec<ByteBuf, SettingsPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SettingsPayload::slow, SettingsPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playBidirectional(SettingsPayload.TYPE, SettingsPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) save(player, p.slow());
            else {
                slowPct = Math.clamp(p.slow(), 0, 100);
                listener.run();
            }
        }));
    }

    private static void save(ServerPlayer player, int slow) {
        if (!ItemEditsNetwork.canEdit(player)) {
            player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les marchands."), true);
            return;
        }
        slowPct = Math.clamp(slow, 0, 100);
        Data data = Data.get(player.server);
        data.slow = slowPct;
        data.setDirty();
        PacketDistributor.sendToAllPlayers(new SettingsPayload(slowPct));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        slowPct = Data.get(event.getServer()).slow;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        slowPct = DEFAULT_SLOW;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new SettingsPayload(slowPct));
    }
}
