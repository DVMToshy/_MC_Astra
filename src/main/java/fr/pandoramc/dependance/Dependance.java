package fr.pandoramc.dependance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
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
import org.jetbrains.annotations.Nullable;

/**
 * Types de dépendance (viande humaine, alcool, cigarette…), réglés dans Systèmes › Nourriture › Dépendance.
 * Chaque prise d'un produit fait monter le niveau du joueur (0 à 100) pour ce type. À partir d'un seuil il est dépendant :
 * s'il n'en reprend pas, il est en manque et les effets restent <b>en permanence</b> jusqu'à la prochaine prise.
 * Le temps ne guérit pas : seule une cure (plusieurs doses d'un médicament, espacées) remet le niveau à zéro.
 */
public final class Dependance {
    public static final int MAX = 100, MAX_ITEMS = 40, MAX_KINDS = 12;
    /** À partir de ce niveau, les effets du manque sont plus forts. */
    public static final int STRONG = 80;
    /** Les effets du manque sont remis avant leur fin : ils ne s'arrêtent (et ne clignotent) jamais. */
    private static final int EFFECT_TICKS = 600, EFFECT_RENEW = 300;
    /** Un rappel toutes les 3 minutes de manque. */
    private static final int REMINDER = 180 * 20;

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    /**
     * Où en est un joueur pour un type de dépendance.
     *
     * @param since   ticks depuis la dernière prise
     * @param lacking en manque (les effets sont actifs)
     * @param doses   doses de la cure déjà prises
     * @param pause   ticks avant de pouvoir prendre la dose suivante
     */
    public record State(float level, int since, boolean lacking, int doses, int pause) {
        static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.fieldOf("niveau").forGetter(State::level),
                Codec.INT.fieldOf("depuis").forGetter(State::since),
                Codec.BOOL.optionalFieldOf("manque", false).forGetter(State::lacking),
                Codec.INT.optionalFieldOf("doses", 0).forGetter(State::doses),
                Codec.INT.optionalFieldOf("attente", 0).forGetter(State::pause)).apply(i, State::new));
        static final State NONE = new State(0, 0, false, 0, 0);
    }

    /** Par type. L'ancien format (un seul niveau, pour la viande humaine) est encore lu. */
    private static final Codec<Map<String, State>> STATES_CODEC = Codec.withAlternative(
            Codec.unboundedMap(Codec.STRING, State.CODEC),
            State.CODEC.xmap(s -> Map.of(Kind.MEAT, s), m -> m.getOrDefault(Kind.MEAT, State.NONE)));

    /** Gardé à la mort : mourir ne guérit pas. */
    public static final Supplier<AttachmentType<Map<String, State>>> STATES = ATTACHMENTS.register("dependance",
            () -> AttachmentType.<Map<String, State>>builder(() -> Map.of()).serialize(STATES_CODEC).copyOnDeath().build());

    // ---- réglages ----

    /** Produits du labo, au départ. */
    public static final Map<String, Integer> POINTS_LABO = Map.of("pandoramc:sachet_seche", 6, "pandoramc:pastille_lumineuse", 10, "pandoramc:fiole_lumineuse", 18);

    /** Effets possibles du manque. */
    public enum Effect {
        FAIBLESSE("Faiblesse", MobEffects.WEAKNESS, true), LENTEUR("Lenteur", MobEffects.MOVEMENT_SLOWDOWN, true),
        FATIGUE("Fatigue", MobEffects.DIG_SLOWDOWN, true), FAIM("Faim", MobEffects.HUNGER, true),
        VERTIGES("Vertiges", MobEffects.CONFUSION, false), OBSCURITE("Vue sombre", MobEffects.DARKNESS, false);

        public final String label;
        final Holder<MobEffect> effect;
        /** Plus fort à partir de {@link #STRONG}. */
        final boolean scales;

        Effect(String label, Holder<MobEffect> effect, boolean scales) {
            this.label = label;
            this.effect = effect;
            this.scales = scales;
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Un type de dépendance.
     *
     * @param nauseaPct   chance de nausée après une prise (tant qu'on n'est pas dépendant), pendant {@code nauseaSec}
     * @param habituation la nausée baisse peu à peu avant de devenir dépendant
     * @param threshold   niveau où l'on devient dépendant
     * @param delayMin    minutes sans produit avant le manque
     * @param message     affiché quand le manque commence
     * @param items       produits : id → points de dépendance par prise
     * @param cure        médicaments de la cure
     * @param doses       doses pour guérir ({@code doseMin} minutes entre deux)
     */
    public record Kind(String id, String name, boolean active, int nauseaPct, int nauseaSec, boolean habituation, int threshold,
                       int delayMin, Set<Effect> effects, String message, Map<String, Integer> items, List<String> cure, int doses, int doseMin) {
        public static final String MEAT = "viande";
        public static final String MESSAGE = "Ton corps en redemande…";
        static final Kind MEAT_KIND = new Kind(MEAT, "Viande humaine", true, 80, 12, true, 40, 15,
                Collections.unmodifiableSet(EnumSet.of(Effect.FAIBLESSE, Effect.LENTEUR, Effect.VERTIGES)), MESSAGE, meats(),
                List.of("pandoramc:boite_de_medicaments"), 5, 10);

        private static Map<String, Integer> meats() {
            Map<String, Integer> m = new LinkedHashMap<>();
            m.put("pandoramc:viande_humaine", 12);
            m.put("pandoramc:viande_humaine_cuite", 10);
            m.put("pandoramc:roti_du_boucher", 10);
            m.put("pandoramc:ragout_du_boucher", 8);
            m.put("pandoramc:ragout_du_boucher_gamelle", 8);
            return Collections.unmodifiableMap(m);
        }

        /** Un nouveau type, sans nausée. */
        public static Kind create(String id, String name, Map<String, Integer> items, Set<Effect> effects) {
            return new Kind(id, name, true, 0, 12, true, 40, 15, effects, MESSAGE, items, MEAT_KIND.cure, 5, 10);
        }

        /** Produits du labo : la fiole rend dépendant plus vite que le sachet. */
        static final Kind DRUG_KIND = create("drogue_labo", "Drogue", POINTS_LABO,
                Collections.unmodifiableSet(EnumSet.of(Effect.FATIGUE, Effect.VERTIGES)));

        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            o.addProperty("nom", name);
            o.addProperty("actif", active);
            o.addProperty("nauseePct", nauseaPct);
            o.addProperty("nauseeSec", nauseaSec);
            o.addProperty("accoutumance", habituation);
            o.addProperty("seuil", threshold);
            o.addProperty("delaiMin", delayMin);
            JsonArray fx = new JsonArray();
            effects.forEach(e -> fx.add(e.key()));
            o.add("effets", fx);
            o.addProperty("message", message);
            JsonObject list = new JsonObject();
            items.forEach(list::addProperty);
            o.add("items", list);
            JsonArray meds = new JsonArray();
            cure.forEach(meds::add);
            o.add("cure", meds);
            o.addProperty("doses", doses);
            o.addProperty("doseMin", doseMin);
            return o;
        }

        /** {@code d} : valeurs des champs absents. */
        static Kind fromJson(JsonObject o, Kind d) {
            Map<String, Integer> items = new LinkedHashMap<>();
            if (o.has("items")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("items").entrySet()) {
                    if (ResourceLocation.tryParse(e.getKey()) == null || items.size() >= MAX_ITEMS) continue;
                    items.put(e.getKey(), Math.clamp(e.getValue().getAsInt(), 0, MAX));
                }
            } else {
                items.putAll(d.items);
            }
            Set<Effect> effects = EnumSet.noneOf(Effect.class);
            if (o.has("effets")) {
                Set<String> keys = new HashSet<>();
                o.getAsJsonArray("effets").forEach(e -> keys.add(e.getAsString()));
                for (Effect e : Effect.values()) if (keys.contains(e.key())) effects.add(e);
            } else {
                // Réglages d'avant les types : un interrupteur par effet.
                for (Effect e : Effect.values()) if (flag(o, e.key(), d.effects.contains(e))) effects.add(e);
            }
            List<String> cure = new ArrayList<>();
            if (o.has("cure")) {
                for (JsonElement e : o.getAsJsonArray("cure")) {
                    String med = e.getAsString();
                    if (ResourceLocation.tryParse(med) != null && !cure.contains(med) && cure.size() < MAX_ITEMS) cure.add(med);
                }
            } else {
                cure.addAll(d.cure);
            }
            return new Kind(text(o, "id", d.id, 40), text(o, "nom", d.name, 30), flag(o, "actif", d.active),
                    num(o, "nauseePct", d.nauseaPct, 0, 100), num(o, "nauseeSec", d.nauseaSec, 1, 120), flag(o, "accoutumance", d.habituation),
                    num(o, "seuil", d.threshold, 1, MAX), num(o, "delaiMin", d.delayMin, 1, 600), Collections.unmodifiableSet(effects),
                    text(o, "message", d.message, 60), Collections.unmodifiableMap(items), List.copyOf(cure),
                    num(o, "doses", d.doses, 1, 30), num(o, "doseMin", d.doseMin, 0, 600));
        }

        /** Le même type avec un champ changé (son nom dans le JSON), ramené dans ses limites. */
        public Kind with(String key, JsonElement value) {
            JsonObject o = toJson();
            o.add(key, value);
            return fromJson(o, this);
        }

        public Kind with(String key, int value) {
            return with(key, new JsonPrimitive(value));
        }

        public Kind with(String key, boolean value) {
            return with(key, new JsonPrimitive(value));
        }

        public Kind with(String key, String value) {
            return with(key, new JsonPrimitive(value));
        }

        public Kind flip(Effect e) {
            JsonArray fx = new JsonArray();
            for (Effect x : Effect.values()) if (effects.contains(x) != (x == e)) fx.add(x.key());
            return with("effets", fx);
        }

        /** Points d'un produit ; {@code null} le retire. */
        public Kind item(String item, @Nullable Integer points) {
            JsonObject list = toJson().getAsJsonObject("items");
            if (points == null) list.remove(item);
            else list.addProperty(item, points);
            return with("items", list);
        }

        public Kind medicine(String item, boolean add) {
            JsonArray meds = new JsonArray();
            cure.stream().filter(m -> !m.equals(item)).forEach(meds::add);
            if (add) meds.add(item);
            return with("cure", meds);
        }

        /** Chance de nausée (%) pour ce niveau : nulle une fois dépendant, elle baisse peu à peu avant avec l'accoutumance. */
        public int nauseaFor(float level) {
            if (level >= threshold) return 0;
            return habituation ? Math.round(nauseaPct * (1 - level / threshold)) : nauseaPct;
        }

        private static boolean flag(JsonObject o, String key, boolean def) {
            return o.has(key) ? o.get(key).getAsBoolean() : def;
        }

        private static int num(JsonObject o, String key, int def, int lo, int hi) {
            return o.has(key) ? Math.clamp(o.get(key).getAsInt(), lo, hi) : def;
        }

        private static String text(JsonObject o, String key, String def, int max) {
            String s = o.has(key) ? o.get(key).getAsString() : def;
            return s.length() > max ? s.substring(0, max) : s;
        }
    }

    public record Settings(List<Kind> kinds) {
        public static final Settings DEFAULT = new Settings(List.of(Kind.MEAT_KIND, Kind.DRUG_KIND));

        @Nullable
        public Kind kind(String id) {
            for (Kind k : kinds) if (k.id().equals(id)) return k;
            return null;
        }

        /** Le type où vont les objets de F6 › Systèmes › Drogue. */
        @Nullable
        private Kind drug() {
            Kind k = kind(Kind.DRUG_KIND.id());
            if (k != null) return k;
            for (Kind o : kinds) if (o.name().equalsIgnoreCase(Kind.DRUG_KIND.name())) return o;
            return null;
        }

        /** Points de dépendance de cet objet, comme drogue. */
        public int pointsDrogue(String item) {
            Kind k = drug();
            return k == null ? 0 : k.items().getOrDefault(item, 0);
        }

        public JsonObject toJson() {
            JsonArray list = new JsonArray();
            kinds.forEach(k -> list.add(k.toJson()));
            JsonObject o = new JsonObject();
            o.add("types", list);
            o.addProperty("labo", true);   // les produits du labo ont déjà été ajoutés (l'admin peut les retirer)
            return o;
        }

        /** Réglages d'avant le labo : ses produits vont dans le type « Drogue » s'il existe déjà, sinon dans un nouveau type. */
        private static void addDrugs(Map<String, Kind> kinds) {
            for (Kind k : kinds.values()) {
                if (!k.name().equalsIgnoreCase(Kind.DRUG_KIND.name())) continue;
                Kind plus = k;
                for (Map.Entry<String, Integer> e : Kind.DRUG_KIND.items().entrySet()) {
                    if (!plus.items().containsKey(e.getKey())) plus = plus.item(e.getKey(), e.getValue());
                }
                kinds.put(k.id(), plus);
                return;
            }
            if (kinds.size() < MAX_KINDS) kinds.putIfAbsent(Kind.DRUG_KIND.id(), Kind.DRUG_KIND);
        }

        public static Settings fromJson(String json) {
            if (json == null || json.isBlank()) return DEFAULT;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                // Réglages d'avant les types : ceux de la viande humaine.
                if (!o.has("types")) return new Settings(List.of(Kind.fromJson(o, Kind.MEAT_KIND), Kind.DRUG_KIND));
                Map<String, Kind> kinds = new LinkedHashMap<>();
                Kind blank = Kind.create("", "Dépendance", Map.of(), Set.of());
                for (JsonElement e : o.getAsJsonArray("types")) {
                    Kind k = Kind.fromJson(e.getAsJsonObject(), blank);
                    if (!k.id().isEmpty() && kinds.size() < MAX_KINDS) kinds.putIfAbsent(k.id(), k);
                }
                if (!o.has("labo")) addDrugs(kinds);
                return new Settings(List.copyOf(kinds.values()));
            } catch (RuntimeException e) {
                PandoraMC.LOGGER.warn("PandoraMC : réglages de dépendance illisibles", e);
                return DEFAULT;
            }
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

    private static String idOf(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /** Cet item est-il un produit ou un médicament d'un type actif ? (des deux côtés) */
    public static boolean listed(Item item) {
        String id = idOf(item);
        for (Kind k : current.kinds()) if (k.active() && (k.items().containsKey(id) || k.cure().contains(id))) return true;
        return false;
    }

    /** Pourquoi prendre cet item ne servirait à rien maintenant ; null s'il agit. */
    @Nullable
    public static String refusal(ServerPlayer player, Item item) {
        String id = idOf(item), why = "Tu n'as pas besoin de ce traitement.";
        for (Kind k : current.kinds()) {
            if (!k.active()) continue;
            if (k.items().containsKey(id)) return null;
            State s = player.getData(STATES).getOrDefault(k.id(), State.NONE);
            if (!k.cure().contains(id) || s.level() < k.threshold()) continue;
            if (s.pause() <= 0) return null;
            why = tooEarly(s);
        }
        return why;
    }

    private static String tooEarly(State s) {
        return "Trop tôt : prochaine dose dans " + Math.max(1, Math.ceilDiv(s.pause(), 1200)) + " min.";
    }

    @SubscribeEvent
    public static void onEaten(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        String text = take(player, event.getItem().getItem());
        if (text != null) say(player, text);
    }

    /** Le joueur vient de prendre cet item (mangé, bu, fumé, injecté…) : dépendance et cure. Renvoie ce qu'il ressent, ou null. */
    @Nullable
    public static String take(ServerPlayer player, Item item) {
        String id = idOf(item), text = null;
        Map<String, State> states = new LinkedHashMap<>(player.getData(STATES));
        boolean changed = false;
        for (Kind k : current.kinds()) {
            if (!k.active()) continue;
            State old = states.getOrDefault(k.id(), State.NONE);
            Integer points = k.items().get(id);
            if (points != null) {
                if (player.getRandom().nextInt(100) < k.nauseaFor(old.level())) {
                    player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, k.nauseaSec() * 20, 0, false, false, true));
                    text = "Ton estomac se retourne…";
                }
                float level = Math.min(MAX, old.level() + points);
                // « lacking » reste vrai jusqu'au prochain passage de onTick, qui retire les effets.
                states.put(k.id(), new State(level, 0, old.lacking(), 0, 0));
                changed = true;
                if (old.doses() > 0) text = "Rechute : la cure est à recommencer.";
                else if (old.lacking()) text = "Le manque s'apaise.";
                else if (old.level() < k.threshold() && level >= k.threshold()) text = "Tu ne pourras plus t'en passer.";
            } else if (k.cure().contains(id) && old.level() >= k.threshold()) {
                if (old.pause() > 0) {
                    if (text == null) text = tooEarly(old);
                    continue;
                }
                int doses = old.doses() + 1;
                changed = true;
                if (doses >= k.doses()) {
                    states.put(k.id(), new State(0, 0, old.lacking(), 0, 0));
                    text = "La cure est finie : le corps ne réclame plus rien.";
                } else {
                    states.put(k.id(), new State(old.level(), old.since(), old.lacking(), doses, k.doseMin() * 1200));
                    text = "Cure : dose " + doses + " sur " + k.doses() + (k.doseMin() > 0 ? ". La suivante dans " + k.doseMin() + " min." : ".");
                }
            }
        }
        if (changed) player.setData(STATES, Collections.unmodifiableMap(states));
        return text;
    }

    /** Une fois par seconde : le temps passe, et les effets du manque restent actifs tant que le joueur n'a rien repris. */
    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 13) return;
        Map<String, State> states = player.getData(STATES);
        if (states.isEmpty() || player.isDeadOrDying()) return;
        boolean immune = player.isCreative() || player.isSpectator();
        Map<String, State> next = new LinkedHashMap<>();
        Map<Effect, Integer> wanted = new EnumMap<>(Effect.class);
        Set<Effect> ended = EnumSet.noneOf(Effect.class);
        // Un type supprimé n'est pas recopié : le joueur l'oublie.
        for (Kind k : current.kinds()) {
            State old = states.get(k.id());
            if (old == null) continue;
            int delay = k.delayMin() * 1200;
            int since = Math.min(old.since() + 20, Integer.MAX_VALUE - 20);
            boolean lacking = k.active() && !immune && old.level() >= k.threshold() && since >= delay;
            if (old.level() > 0) next.put(k.id(), new State(old.level(), since, lacking, old.doses(), Math.max(0, old.pause() - 20)));
            if (!lacking) {
                if (old.lacking()) ended.addAll(k.effects());
                continue;
            }
            boolean strong = old.level() >= STRONG;
            for (Effect e : k.effects()) wanted.merge(e, strong && e.scales ? 1 : 0, Math::max);
            if (!old.lacking()) announce(player, k);
            else if ((since - delay) % REMINDER < 20) say(player, strong ? "Tu ne penses plus qu'à ça. " + k.message() : k.message());
        }
        player.setData(STATES, Collections.unmodifiableMap(next));
        for (Effect e : ended) if (!wanted.containsKey(e)) player.removeEffect(e.effect);
        wanted.forEach((e, power) -> {
            MobEffectInstance now = player.getEffect(e.effect);
            if (now == null || now.getAmplifier() < power || !now.isInfiniteDuration() && now.getDuration() <= EFFECT_RENEW) {
                player.addEffect(new MobEffectInstance(e.effect, EFFECT_TICKS, power, false, false, true));
            }
        });
    }

    /** Le manque commence : le message au milieu de l'écran, et de quoi il s'agit au-dessus de la barre d'objets. */
    private static void announce(ServerPlayer player, Kind k) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 80, 20));
        player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(k.message())));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.empty()));
        say(player, "En manque : " + k.name());
    }

    /** Les dépendances d'un joueur, pour F6 › Profils des joueurs. */
    public static ListTag resume(ServerPlayer player) {
        return resume(player.getData(STATES));
    }

    /** Pareil pour un joueur absent ; {@code data} : ce que son fichier garde sous « dependance ». */
    public static ListTag resume(@Nullable Tag data) {
        return data == null ? new ListTag() : resume(STATES_CODEC.parse(NbtOps.INSTANCE, data).result().orElse(Map.of()));
    }

    private static ListTag resume(Map<String, State> states) {
        ListTag out = new ListTag();
        for (Kind k : current.kinds()) {
            State s = states.getOrDefault(k.id(), State.NONE);
            if (!k.active() || s.level() <= 0) continue;
            CompoundTag t = new CompoundTag();
            t.putString("nom", k.name());
            t.putInt("niveau", Math.round(s.level()));
            t.putInt("seuil", k.threshold());
            t.putBoolean("dependant", s.level() >= k.threshold());
            t.putBoolean("manque", s.lacking());
            t.putInt("depuis", s.since() / 1200);
            t.putInt("prises", s.doses());
            t.putInt("doses", k.doses());
            out.add(t);
        }
        return out;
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
                ByteBufCodecs.stringUtf8(1 << 17), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les réglages. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = Dependance.type("dependance_actualiser");
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 17), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur demande le niveau des joueurs pour un type ({@code player} vide), ou change celui de l'un d'eux. */
    public record PlayerPayload(String kind, String player, int level) implements CustomPacketPayload {
        public static final Type<PlayerPayload> TYPE = Dependance.type("dependance_joueur");
        public static final StreamCodec<ByteBuf, PlayerPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), PlayerPayload::kind, ByteBufCodecs.stringUtf8(64), PlayerPayload::player, ByteBufCodecs.VAR_INT, PlayerPayload::level, PlayerPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : niveau des joueurs connectés pour un type, pour le menu. */
    public record PlayersPayload(String kind, String json) implements CustomPacketPayload {
        public static final Type<PlayersPayload> TYPE = Dependance.type("dependance_joueurs");
        public static final StreamCodec<ByteBuf, PlayersPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), PlayersPayload::kind, ByteBufCodecs.stringUtf8(1 << 17), PlayersPayload::json, PlayersPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Un joueur connecté, vu du menu. */
    public record Row(String id, String name, int level, boolean lacking, int doses) {}

    /** Côté client : derniers joueurs reçus, et le type demandé. */
    public static volatile String clientKind = "";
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
                rows.add(new Row(o.get("id").getAsString(), o.get("nom").getAsString(), o.get("niveau").getAsInt(), o.get("manque").getAsBoolean(),
                        o.get("doses").getAsInt()));
            }
            clientKind = p.kind();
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
            apply(player.server, Settings.fromJson(payload.json()));
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les réglages de dépendance", player.getGameProfile().getName());
        });
    }

    private static void apply(MinecraftServer server, Settings settings) {
        current = settings;
        String json = settings.toJson().toString();
        Data data = Data.get(server);
        data.json = json;
        data.setDirty();
        PacketDistributor.sendToAllPlayers(new AllPayload(json));
    }

    /** Points réglés dans F6 › Systèmes › Drogue (0 = ne rend pas dépendant) ; les autres produits du type ne bougent pas. */
    public static void pointsDrogues(MinecraftServer server, Map<String, Integer> points) {
        Settings s = current;
        Kind old = s.drug(), k = old == null ? Kind.DRUG_KIND.with("items", new JsonObject()) : old;
        for (Map.Entry<String, Integer> e : points.entrySet()) k = k.item(e.getKey(), e.getValue() > 0 ? e.getValue() : null);
        if (old == null ? k.items().isEmpty() || s.kinds().size() >= MAX_KINDS : k.items().equals(old.items())) return;
        List<Kind> kinds = new ArrayList<>(s.kinds());
        if (old == null) kinds.add(k);
        else kinds.set(kinds.indexOf(old), k);
        apply(server, new Settings(List.copyOf(kinds)));
    }

    private static void handlePlayer(PlayerPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer admin) || !ItemEditsNetwork.canEdit(admin)) return;
            if (!payload.player().isEmpty()) {
                try {
                    ServerPlayer target = admin.server.getPlayerList().getPlayer(UUID.fromString(payload.player()));
                    if (target != null && current.kind(payload.kind()) != null) {
                        Map<String, State> states = new LinkedHashMap<>(target.getData(STATES));
                        State old = states.getOrDefault(payload.kind(), State.NONE);
                        states.put(payload.kind(), new State(Math.clamp(payload.level(), 0, MAX), old.since(), old.lacking(), 0, 0));
                        target.setData(STATES, Collections.unmodifiableMap(states));
                    }
                } catch (IllegalArgumentException e) {
                    return;
                }
            }
            JsonArray list = new JsonArray();
            for (ServerPlayer p : admin.server.getPlayerList().getPlayers()) {
                State state = p.getData(STATES).getOrDefault(payload.kind(), State.NONE);
                JsonObject o = new JsonObject();
                o.addProperty("id", p.getStringUUID());
                o.addProperty("nom", p.getGameProfile().getName());
                o.addProperty("niveau", (int) Math.ceil(state.level()));
                o.addProperty("manque", state.lacking());
                o.addProperty("doses", state.doses());
                list.add(o);
            }
            PacketDistributor.sendToPlayer(admin, new PlayersPayload(payload.kind(), list.toString()));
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
