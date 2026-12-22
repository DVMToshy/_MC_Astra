package fr.pandoramc.flore;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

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
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Réglages des champignons et plantes (Systèmes › Flore) : temps de repousse, difficulté du mini-jeu de cueillette et poison de la vesse. */
public final class FloreReglages {
    /** Une semaine de vrai temps, au plus. */
    public static final int MINUTES_MAX = 7 * 24 * 60;

    /**
     * repousse : la plante repousse de ses racines ; champignonsMin / plantesMin : temps de pousse en minutes ;
     * racinesSiRate : les racines restent aussi quand la tige casse. miniJeu : sans lui, un clic droit suffit ;
     * zone, vitesse, resistance : en % ; craquements : à ce nombre la tige casse ; temps : secondes pour y arriver.
     * poison : les plantes toxiques empoisonnent à {@code rayon} blocs, avec la {@code force} (1 à 3) et la durée données ;
     * murs : le poison passe à travers les murs.
     */
    public record Settings(boolean repousse, int champignonsMin, int plantesMin, boolean racinesSiRate,
                           boolean miniJeu, int zone, int vitesse, int resistance, int craquements, int temps,
                           boolean poison, int rayon, int force, int poisonSec, boolean murs) {
        public static final Settings DEFAULT = new Settings(true, 15, 20, true, true, 100, 100, 100, 3, 30,
                true, 4, 1, 5, false);

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("repousse", repousse);
            o.addProperty("champignonsMin", champignonsMin);
            o.addProperty("plantesMin", plantesMin);
            o.addProperty("racinesSiRate", racinesSiRate);
            o.addProperty("miniJeu", miniJeu);
            o.addProperty("zone", zone);
            o.addProperty("vitesse", vitesse);
            o.addProperty("resistance", resistance);
            o.addProperty("craquements", craquements);
            o.addProperty("temps", temps);
            o.addProperty("poison", poison);
            o.addProperty("rayon", rayon);
            o.addProperty("force", force);
            o.addProperty("poisonSec", poisonSec);
            o.addProperty("murs", murs);
            return o;
        }

        public static Settings fromJson(String json) {
            if (json == null || json.isBlank()) return DEFAULT;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Settings d = DEFAULT;
                return new Settings(flag(o, "repousse", d.repousse), num(o, "champignonsMin", d.champignonsMin, 1, MINUTES_MAX),
                        num(o, "plantesMin", d.plantesMin, 1, MINUTES_MAX), flag(o, "racinesSiRate", d.racinesSiRate),
                        flag(o, "miniJeu", d.miniJeu), num(o, "zone", d.zone, 40, 200), num(o, "vitesse", d.vitesse, 40, 200),
                        num(o, "resistance", d.resistance, 30, 400), num(o, "craquements", d.craquements, 1, 9), num(o, "temps", d.temps, 10, 120),
                        flag(o, "poison", d.poison), num(o, "rayon", d.rayon, 1, 16), num(o, "force", d.force, 1, 3),
                        num(o, "poisonSec", d.poisonSec, 2, 60), flag(o, "murs", d.murs));
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages de la flore illisibles", e);
                return DEFAULT;
            }
        }

        private static boolean flag(JsonObject o, String key, boolean def) {
            return o.has(key) ? o.get(key).getAsBoolean() : def;
        }

        private static int num(JsonObject o, String key, int def, int lo, int hi) {
            return o.has(key) ? Math.clamp(o.get(key).getAsInt(), lo, hi) : def;
        }
    }

    private static volatile Settings current = Settings.DEFAULT;
    /** Côté client : appelé quand de nouveaux réglages arrivent (menu ouvert). */
    public static Runnable listener = () -> {};

    private FloreReglages() {}

    public static Settings get() {
        return current;
    }

    /** 90 → « 1 h 30 ». */
    public static String duree(int minutes) {
        if (minutes < 60) return minutes + " min";
        int d = minutes / 1440, h = minutes / 60 % 24, m = minutes % 60;
        return ((d > 0 ? d + " j " : "") + (h > 0 ? h + " h " : "") + (m > 0 ? (m < 10 ? "0" : "") + m : "")).trim();
    }

    // ---- sauvegarde ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_flore");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.json = tag.getString("Reglages");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Reglages", json);
            return tag;
        }
    }

    // ---- réseau ----

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path));
    }

    /** Serveur → client : les réglages. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = id("flore_reglages");
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(4096), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les réglages. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = id("flore_actualiser");
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(4096), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            current = Settings.fromJson(p.json());
            listener.run();
        }));
        r.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, FloreReglages::handleSave);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier la flore."), true);
                return;
            }
            current = Settings.fromJson(payload.json());
            Data data = Data.get(player.server);
            data.json = current.toJson().toString();
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages de la flore", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(data.json));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = Settings.fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = Settings.DEFAULT;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(current.toJson().toString()));
    }
}
