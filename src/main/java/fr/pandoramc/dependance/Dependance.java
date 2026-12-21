package fr.pandoramc.dependance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Dépendance à certains aliments (la viande humaine), réglée dans Systèmes › Nourriture › Dépendance.
 * Chaque bouchée donne la nausée et fait monter le niveau du joueur (0 à 100). Plus il monte, plus le corps
 * s'habitue (moins de nausée), mais à partir d'un seuil le joueur est dépendant : s'il n'en remange pas,
 * il est en manque (faiblesse, lenteur…) jusqu'à ce que son niveau redescende.
 */
public final class Dependance {
    public static final int MAX = 100, MAX_ITEMS = 64;
    /** À partir de ce niveau, les effets du manque sont plus forts. */
    public static final int STRONG = 80;
    private static final int DAY = 24000;

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    /** Niveau de dépendance d'un joueur, et ticks passés depuis la dernière bouchée. */
    public record State(float level, int since) {
        static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.fieldOf("niveau").forGetter(State::level),
                Codec.INT.fieldOf("depuis").forGetter(State::since)).apply(i, State::new));
        static final State NONE = new State(0, 0);
    }

    /** Gardé à la mort : mourir ne guérit pas. */
    public static final Supplier<AttachmentType<State>> STATE = ATTACHMENTS.register("dependance",
            () -> AttachmentType.builder(() -> State.NONE).serialize(State.CODEC).copyOnDeath().build());

    // ---- réglages ----

    /** Items de départ : id → points de dépendance par bouchée. */
    private static final Map<String, Integer> DEFAULT_ITEMS = defaults();

    private static Map<String, Integer> defaults() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("pandoramc:viande_humaine", 12);
        m.put("pandoramc:viande_humaine_cuite", 10);
        m.put("pandoramc:roti_du_boucher", 10);
        m.put("pandoramc:ragout_du_boucher", 8);
        m.put("pandoramc:ragout_du_boucher_gamelle", 8);
        return java.util.Collections.unmodifiableMap(m);
    }

    /**
     * nauseaPct / nauseaSec : nausée après une bouchée (indépendante de {@code active}) ; threshold : niveau où l'on
     * devient dépendant ; delayMin : minutes sans en manger avant le manque ; decay : points perdus par jour de jeu
     * (20 min) une fois ce délai passé ; puis les effets du manque.
     */
    public record Settings(boolean active, int nauseaPct, int nauseaSec, boolean habituation, int threshold, int delayMin, int decay,
                           boolean weakness, boolean slowness, boolean hunger, boolean dizzy, Map<String, Integer> items) {
        public static final Settings DEFAULT = new Settings(true, 80, 12, true, 40, 15, 10, true, true, false, true, DEFAULT_ITEMS);

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("actif", active);
            o.addProperty("nauseePct", nauseaPct);
            o.addProperty("nauseeSec", nauseaSec);
            o.addProperty("accoutumance", habituation);
            o.addProperty("seuil", threshold);
            o.addProperty("delaiMin", delayMin);
            o.addProperty("baisse", decay);
            o.addProperty("faiblesse", weakness);
            o.addProperty("lenteur", slowness);
            o.addProperty("faim", hunger);
            o.addProperty("vertiges", dizzy);
            JsonObject list = new JsonObject();
            items.forEach(list::addProperty);
            o.add("items", list);
            return o;
        }

        public static Settings fromJson(String json) {
            if (json == null || json.isBlank()) return DEFAULT;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Settings d = DEFAULT;
                Map<String, Integer> items = new LinkedHashMap<>();
                if (o.has("items")) {
                    for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("items").entrySet()) {
                        if (ResourceLocation.tryParse(e.getKey()) == null || items.size() >= MAX_ITEMS) continue;
                        items.put(e.getKey(), Math.clamp(e.getValue().getAsInt(), 0, MAX));
                    }
                } else {
                    items.putAll(DEFAULT_ITEMS);
                }
                return new Settings(flag(o, "actif", d.active), num(o, "nauseePct", d.nauseaPct, 0, 100), num(o, "nauseeSec", d.nauseaSec, 1, 120),
                        flag(o, "accoutumance", d.habituation), num(o, "seuil", d.threshold, 1, MAX), num(o, "delaiMin", d.delayMin, 1, 600),
                        num(o, "baisse", d.decay, 0, MAX), flag(o, "faiblesse", d.weakness), flag(o, "lenteur", d.slowness),
                        flag(o, "faim", d.hunger), flag(o, "vertiges", d.dizzy), java.util.Collections.unmodifiableMap(items));
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages de dépendance illisibles", e);
                return DEFAULT;
            }
        }

        private static boolean flag(JsonObject o, String key, boolean def) {
            return o.has(key) ? o.get(key).getAsBoolean() : def;
        }

        private static int num(JsonObject o, String key, int def, int lo, int hi) {
            return o.has(key) ? Math.clamp(o.get(key).getAsInt(), lo, hi) : def;
        }

        /** Chance de nausée (%) pour ce niveau : nulle une fois dépendant, elle baisse peu à peu avant avec l'accoutumance. */
        public int nauseaFor(float level) {
            if (active && level >= threshold) return 0;
            float end = active ? threshold : MAX;
            return habituation ? Math.round(nauseaPct * (1 - Math.min(end, level) / end)) : nauseaPct;
        }
    }

    private static volatile Settings current = Settings.DEFAULT;
    /** Côté client : appelé quand de nouveaux réglages arrivent (menu ouvert). */
    public static Runnable listener = () -> {};

    private Dependance() {}

    public static Settings get() {
        return current;
    }

    public static void register(IEventBus modEventBus) {
        ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(Dependance::registerPayloads);
    }

    // ---- en jeu ----

    @SubscribeEvent
    public static void onEaten(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Settings s = current;
        Integer points = s.items().get(BuiltInRegistries.ITEM.getKey(event.getItem().getItem()).toString());
        if (points == null) return;
        State old = player.getData(STATE);
        if (player.getRandom().nextInt(100) < s.nauseaFor(old.level())) {
            player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, s.nauseaSec() * 20, 0, false, false, true));
            say(player, "Ton estomac se retourne…");
        }
        if (!s.active()) return;
        boolean lacking = lacking(old, s);
        float level = Math.min(MAX, old.level() + points);
        player.setData(STATE, new State(level, 0));
        if (lacking) say(player, "Le manque s'apaise.");
        else if (old.level() < s.threshold() && level >= s.threshold()) say(player, "Ce goût ne te quitte plus. Il t'en faudra encore.");
    }

    private static boolean lacking(State state, Settings s) {
        return state.level() >= s.threshold() && state.since() >= s.delayMin() * 1200;
    }

    /** Une fois par seconde : le temps passe, le niveau redescend, et les effets du manque s'appliquent. */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 13) return;
        Settings s = current;
        State old = player.getData(STATE);
        if (!s.active() || old.level() <= 0 || player.isDeadOrDying() || player.isSpectator()) return;
        int delay = s.delayMin() * 1200;
        int since = Math.min(old.since() + 20, Integer.MAX_VALUE - 20);
        float level = since > delay ? Math.max(0, old.level() - s.decay() * 20F / DAY) : old.level();
        State now = level <= 0 ? State.NONE : new State(level, since);
        player.setData(STATE, now);
        if (old.level() >= s.threshold() && level < s.threshold()) {
            say(player, "Tu respires mieux. L'envie t'a enfin lâché.");
            return;
        }
        if (!lacking(now, s) || player.isCreative()) return;
        int second = (since - delay) / 20;
        if (second % 180 == 0) say(player, level >= STRONG ? "Tu ne penses plus qu'à ça. Il t'en faut, maintenant." : "Tes mains tremblent. Il t'en faut encore.");
        if (second % 5 != 0) return;
        int power = level >= STRONG ? 1 : 0;
        if (s.weakness()) effect(player, MobEffects.WEAKNESS, 140, power);
        if (s.slowness()) effect(player, MobEffects.MOVEMENT_SLOWDOWN, 140, power);
        if (s.hunger()) effect(player, MobEffects.HUNGER, 140, power);
        if (s.dizzy() && second % 90 == 0) effect(player, MobEffects.CONFUSION, 160, 0);
    }

    private static void effect(ServerPlayer player, Holder<MobEffect> effect, int ticks, int amplifier) {
        player.addEffect(new MobEffectInstance(effect, ticks, amplifier, false, false, true));
    }

    private static void say(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    // ---- sauvegarde ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_dependance");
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

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path));
    }

    /** Serveur → client : les réglages. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = Dependance.type("dependance_reglages");
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 15), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les réglages. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = Dependance.type("dependance_actualiser");
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 15), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur demande la liste des joueurs ({@code player} vide) ou change le niveau de l'un d'eux. */
    public record PlayerPayload(String player, int level) implements CustomPacketPayload {
        public static final Type<PlayerPayload> TYPE = Dependance.type("dependance_joueur");
        public static final StreamCodec<ByteBuf, PlayerPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), PlayerPayload::player, ByteBufCodecs.VAR_INT, PlayerPayload::level, PlayerPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : niveau des joueurs connectés, pour le menu. */
    public record PlayersPayload(String json) implements CustomPacketPayload {
        public static final Type<PlayersPayload> TYPE = Dependance.type("dependance_joueurs");
        public static final StreamCodec<ByteBuf, PlayersPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 17), PlayersPayload::json, PlayersPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Un joueur connecté, vu du menu. */
    public record Row(String id, String name, int level, boolean lacking) {}

    /** Côté client : derniers joueurs reçus. */
    public static volatile List<Row> clientPlayers = List.of();

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            current = Settings.fromJson(p.json());
            listener.run();
        }));
        registrar.playToClient(PlayersPayload.TYPE, PlayersPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            List<Row> rows = new ArrayList<>();
            for (JsonElement e : JsonParser.parseString(p.json()).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                rows.add(new Row(o.get("id").getAsString(), o.get("nom").getAsString(), o.get("niveau").getAsInt(), o.get("manque").getAsBoolean()));
            }
            clientPlayers = List.copyOf(rows);
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, Dependance::handleSave);
        registrar.playToServer(PlayerPayload.TYPE, PlayerPayload.STREAM_CODEC, Dependance::handlePlayer);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                say(player, "Seuls les administrateurs peuvent modifier la dépendance.");
                return;
            }
            current = Settings.fromJson(payload.json());
            String json = current.toJson().toString();
            Data data = Data.get(player.server);
            data.json = json;
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages de dépendance", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(json));
        });
    }

    private static void handlePlayer(PlayerPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer admin) || !ItemEditsNetwork.canEdit(admin)) return;
            if (!payload.player().isEmpty()) {
                try {
                    ServerPlayer target = admin.server.getPlayerList().getPlayer(UUID.fromString(payload.player()));
                    if (target != null) {
                        int level = Math.clamp(payload.level(), 0, MAX);
                        target.setData(STATE, level == 0 ? State.NONE : new State(level, target.getData(STATE).since()));
                    }
                } catch (IllegalArgumentException e) {
                    return;
                }
            }
            JsonArray list = new JsonArray();
            for (ServerPlayer p : admin.server.getPlayerList().getPlayers()) {
                State state = p.getData(STATE);
                JsonObject o = new JsonObject();
                o.addProperty("id", p.getStringUUID());
                o.addProperty("nom", p.getGameProfile().getName());
                o.addProperty("niveau", (int) Math.ceil(state.level()));
                o.addProperty("manque", current.active() && lacking(state, current));
                list.add(o);
            }
            PacketDistributor.sendToPlayer(admin, new PlayersPayload(list.toString()));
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
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AllPayload(current.toJson().toString()));
        }
    }
}
