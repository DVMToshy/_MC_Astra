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
 * de combien la péremption des aliments ralentit dans le coffre de vente des marchands de faction, et combien de
 * courant ce coffre prend au générateur de la faction quand il contient des aliments (comme un frigo).
 */
public final class MerchantSettings {
    /** Ralentissement de la péremption dans le coffre de vente, en % (0 = normale, 100 = ne périme plus). */
    public static final int DEFAULT_SLOW = 50;

    /** Courant pris au générateur par un coffre de vente qui contient des aliments, en dixièmes de L/h. */
    public static final int DEFAULT_LOAD = 10, MAX_LOAD = 100;

    private static int slowPct = DEFAULT_SLOW;
    private static int load = DEFAULT_LOAD;
    /** Coffres de vente en marche (avec des aliments et du courant) : PNJ → [générateur, dernier tick vu]. */
    private static final java.util.Map<java.util.UUID, Object[]> RUNNING = new java.util.concurrent.ConcurrentHashMap<>();
    /** Côté client : appelé quand de nouveaux réglages arrivent (l'écran se met à jour). */
    public static Runnable listener = () -> {};

    private MerchantSettings() {}

    public static int chestSlowPct() {
        return slowPct;
    }

    /** Consommation d'un coffre de vente en marche, en dixièmes de L/h. */
    public static int chestLoad() {
        return load;
    }

    /** Un PNJ dit chaque seconde si son coffre de vente tourne sur ce générateur (null = non). */
    public static void running(java.util.UUID npc, String genKey, long tick) {
        if (genKey == null || genKey.isEmpty()) RUNNING.remove(npc);
        else RUNNING.put(npc, new Object[] {genKey, tick});
    }

    /**
     * Litres par heure que les coffres de vente en marche ajoutent à ce générateur. Un PNJ qui ne s'est pas
     * manifesté depuis 5 secondes (endroit déchargé) ne compte plus.
     */
    public static double load(MinecraftServer server, String genKey) {
        if (load <= 0 || RUNNING.isEmpty()) return 0;
        long now = server.overworld().getGameTime();
        int count = 0;
        for (var it = RUNNING.entrySet().iterator(); it.hasNext(); ) {
            Object[] e = it.next().getValue();
            if (Math.abs(now - (long) e[1]) > 100) {
                it.remove();
                continue;
            }
            if (genKey.equals(e[0])) count++;
        }
        return count * load / 10.0;
    }

    /**
     * Détail pour l'appli Générateur : chaque coffre de vente en marche sur ce générateur
     * (nom du PNJ, position, litres par heure).
     */
    public static void consumers(MinecraftServer server, String genKey, net.minecraft.core.BlockPos genPos, com.google.gson.JsonArray out) {
        if (load <= 0) return;
        long now = server.overworld().getGameTime();
        for (var en : RUNNING.entrySet()) {
            Object[] e = en.getValue();
            if (!genKey.equals(e[0]) || Math.abs(now - (long) e[1]) > 100) continue;
            net.minecraft.world.entity.Entity npc = null;
            for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                npc = level.getEntity(en.getKey());
                if (npc != null) break;
            }
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            o.addProperty("type", "coffre_vente");
            o.addProperty("nom", npc == null ? "" : npc.getName().getString());
            if (npc != null) {
                net.minecraft.core.BlockPos p = npc.blockPosition();
                o.addProperty("pos", p.getX() + " " + p.getY() + " " + p.getZ());
                o.addProperty("distance", (int) Math.round(Math.sqrt(p.distSqr(genPos))));
            }
            o.addProperty("lh", load / 10.0);
            out.add(o);
        }
    }

    static class Data extends SavedData {
        int slow = DEFAULT_SLOW;
        int load = DEFAULT_LOAD;

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_marchands");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            if (tag.contains("PeremptionRalentie")) data.slow = Math.clamp(tag.getInt("PeremptionRalentie"), 0, 100);
            if (tag.contains("Conso")) data.load = Math.clamp(tag.getInt("Conso"), 0, MAX_LOAD);
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putInt("PeremptionRalentie", slow);
            tag.putInt("Conso", load);
            return tag;
        }
    }

    /** Serveur → client : les réglages ; client → serveur : un administrateur les change. */
    public record SettingsPayload(int slow, int load) implements CustomPacketPayload {
        public static final Type<SettingsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "marchands_reglages"));
        public static final StreamCodec<ByteBuf, SettingsPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SettingsPayload::slow, ByteBufCodecs.VAR_INT, SettingsPayload::load, SettingsPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playBidirectional(SettingsPayload.TYPE, SettingsPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) save(player, p.slow(), p.load());
            else {
                slowPct = Math.clamp(p.slow(), 0, 100);
                load = Math.clamp(p.load(), 0, MAX_LOAD);
                listener.run();
            }
        }));
    }

    private static void save(ServerPlayer player, int slow, int newLoad) {
        if (!ItemEditsNetwork.canEdit(player)) {
            player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les marchands."), true);
            return;
        }
        slowPct = Math.clamp(slow, 0, 100);
        load = Math.clamp(newLoad, 0, MAX_LOAD);
        Data data = Data.get(player.server);
        data.slow = slowPct;
        data.load = load;
        data.setDirty();
        PacketDistributor.sendToAllPlayers(new SettingsPayload(slowPct, load));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        slowPct = Data.get(event.getServer()).slow;
        load = Data.get(event.getServer()).load;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        slowPct = DEFAULT_SLOW;
        load = DEFAULT_LOAD;
        RUNNING.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new SettingsPayload(slowPct, load));
    }
}
