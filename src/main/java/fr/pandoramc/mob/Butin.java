package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Butin des mobs du mod (Systèmes › Mob › Butin et cadavre) : pour chaque mob, les items qu'il lâche
 * à sa mort ou qu'on récupère en le dépeçant au couteau, combien de temps son cadavre reste au sol
 * et combien de coupes demande le dépeçage. Vaut pour toutes les entrées de {@link Mobs#DEFS}.
 * Gardé dans la sauvegarde du monde (« pandoramc_butin »), à part des autres réglages.
 */
public final class Butin {
    /** Valeurs de base : cadavre 30 s, 4 coupes ; items de départ seulement pour les mobs de {@link #BASE}. */
    public static final int CORPS_DEF = 30, CORPS_MAX = 600, COUPES_DEF = 4, COUPES_MIN = 1, COUPES_MAX = 10;
    public static final int MAX_DROPS = 16, COUNT_MAX = 64;

    /** Quand on a l'item : lâché à la mort, au dépeçage (couteau), ou à la découpe de la carcasse (hache de boucher). */
    public static final int MORT = 0, DEPECAGE = 1, DECOUPE = 2;
    /** Ce qu'on enlève au couteau ; le reste (viande, os, tendons…) se découpe à la hache. */
    private static final String[] PEAUX = {"peau", "cuir", "leather", "laine", "wool", "feather", "plume", "poils"};

    static boolean peau(String item) {
        for (String p : PEAUX) if (item.contains(p)) return true;
        return false;
    }

    /** Un item du butin ; {@code quand} : {@link #MORT}, {@link #DEPECAGE} ou {@link #DECOUPE}. */
    public record Drop(String item, int min, int max, int chance, int quand) {
        public Drop(String item, int min, int max, int chance, boolean skin) {
            this(item, min, max, chance, !skin ? MORT : peau(item) ? DEPECAGE : DECOUPE);
        }

        /** Pris sur le corps, au couteau ou à la hache (sinon lâché à la mort). */
        public boolean skin() {
            return quand != MORT;
        }

        public Drop {
            quand = Math.clamp(quand, MORT, DECOUPE);
            min = Math.max(1, Math.min(COUNT_MAX, min));
            max = Math.max(min, Math.min(COUNT_MAX, max));
            chance = Math.max(1, Math.min(100, chance));
        }

        /** Tire l'item au sort ; vide si la chance n'est pas passée ou si l'item n'existe plus. */
        public ItemStack roll(RandomSource random) {
            if (random.nextInt(100) >= chance) return ItemStack.EMPTY;
            ResourceLocation rl = ResourceLocation.tryParse(item);
            if (rl == null) return ItemStack.EMPTY;
            Item it = BuiltInRegistries.ITEM.get(rl);
            if (it == Items.AIR) return ItemStack.EMPTY;
            return new ItemStack(it, min + random.nextInt(max - min + 1));
        }
    }

    /** Réglages d'un mob : durée du cadavre (s), coupes au dépeçage, items. */
    public record Entry(int corps, int coupes, List<Drop> drops) {
        public Entry {
            corps = Math.max(0, Math.min(CORPS_MAX, corps));
            coupes = Math.max(COUPES_MIN, Math.min(COUPES_MAX, coupes));
            drops = List.copyOf(drops.size() > MAX_DROPS ? drops.subList(0, MAX_DROPS) : drops);
        }

        public boolean hasSkin() {
            for (Drop d : drops) if (d.skin()) return true;
            return false;
        }
    }

    public static final Entry DEFAULT = new Entry(CORPS_DEF, COUPES_DEF, List.of());

    private static volatile Map<String, Entry> values = Map.of();

    /** Appelé quand les réglages changent (écran Mob ouvert). */
    public static Runnable listener = () -> {};

    private Butin() {}

    public static Entry of(String mob) {
        Entry e = values.get(mob);
        return e != null ? e : base(mob);
    }

    /** Butin de départ d'un mob (bouton « Butin de base » du menu). */
    public static Entry base(String mob) {
        Entry base = BASE.get(mob);
        if (base == null) base = Elevage.butin(mob);
        if (base == null) base = GIBIER.get(mob);
        return base == null ? DEFAULT : base;
    }

    static Drop skin(String item, int min, int max, int chance) {
        return new Drop(PandoraMC.MODID + ":" + item, min, max, chance, true);
    }

    /** Graisse des animaux bien gras (sanglier, castor, ours, porc) : on la découpe avec la viande et elle sert à cuisiner. */
    static final Drop GRAISSE = skin("graisse_animale", 1, 3, 80);

    /** Dépeçage d'un humain (bandits). */
    private static final List<Drop> HUMAN = List.of(skin("viande_humaine", 1, 3, 100), skin("os", 1, 2, 60));

    /** Butin de départ des mobs qui ont leurs items de dépeçage (cuir, viande, os, œil, tendons) ; modifiable en jeu. */
    /** Parties du corps propres à chaque animal (ajoutées une fois aux réglages déjà enregistrés). */
    private static final Map<String, List<Drop>> PARTS = Map.ofEntries(
            Map.entry(Fossoyeur.ID, List.of(skin("griffe_de_fossoyeur", 1, 3, 60), skin("croc_de_fossoyeur", 1, 2, 50))),
            Map.entry(Veilleur.ID, List.of(skin("doigt_de_veilleur", 1, 2, 60), skin("machoire_de_veilleur", 1, 1, 25))),
            Map.entry(Rat.ID, List.of(skin("queue_de_rat", 1, 1, 70), skin("incisives_de_rat", 1, 1, 40))),
            Map.entry(Mulot.ID, List.of(skin("queue_de_mulot", 1, 1, 70))),
            Map.entry(RatMutant.ID, List.of(skin("queue_de_rat", 1, 2, 70), skin("incisives_de_rat", 1, 1, 50))),
            Map.entry(RatonLaveur.ID, List.of(skin("peau_de_raton_laveur", 1, 1, 100), skin("queue_de_raton_laveur", 1, 1, 80),
                    skin("patte_de_raton_laveur", 1, 2, 50))),
            Map.entry(Loup.ID, List.of(skin("peau_de_loup", 1, 1, 100), skin("croc_de_loup", 1, 2, 60))),
            Map.entry(Loup.MUTANT, List.of(skin("croc_de_loup", 1, 3, 70))),
            Map.entry(Ours.ID, List.of(skin("peau_d_ours", 1, 1, 100), skin("griffe_d_ours", 1, 3, 70))),
            Map.entry(Ours.MUTANT, List.of(skin("griffe_d_ours", 2, 4, 80))),
            Map.entry(Chenille.ID, List.of(skin("poils_urticants", 1, 3, 80), skin("filaments_de_chenille", 1, 2, 80), skin("epines_de_chenille", 1, 2, 80),
                    skin("glande_luisante", 1, 1, 80), skin("corne_de_chenille", 1, 2, 80))));

    /** Items qui ne viennent que d'une variante de chenille (ex. la corne, de la cornue). */
    private static final Map<String, String> VARIANTES = Map.of(
            PandoraMC.MODID + ":poils_urticants", "ourson", PandoraMC.MODID + ":filaments_de_chenille", "rayee",
            PandoraMC.MODID + ":epines_de_chenille", "epineuse", PandoraMC.MODID + ":glande_luisante", "luisante",
            PandoraMC.MODID + ":corne_de_chenille", "cornue");

    /** Faux si cet item vient d'une autre variante que celle de cette chenille ; toujours vrai pour les autres mobs. */
    static boolean fits(LivingEntity entity, Drop drop) {
        if (!(entity instanceof Chenille c)) return true;
        String variant = VARIANTES.get(drop.item());
        return variant == null || variant.equals(Chenille.COLORS[c.getVariant()]);
    }

    private static List<Drop> withParts(String mob, List<Drop> drops) {
        List<Drop> out = new ArrayList<>(drops);
        for (Drop p : PARTS.getOrDefault(mob, List.of()))
            if (out.size() < MAX_DROPS && out.stream().noneMatch(d -> d.item().equals(p.item()))) out.add(p);
        return List.copyOf(out);
    }

    private static final Map<String, Entry> BASE = Map.ofEntries(
            Map.entry(Fossoyeur.ID, new Entry(CORPS_DEF, COUPES_DEF, withParts(Fossoyeur.ID, List.of(skin("cuir_fossoyeur", 1, 2, 100), skin("viande_de_fossoyeur", 2, 3, 100),
                    skin("os", 1, 2, 70), skin("oeil", 1, 2, 40), skin("tendons", 1, 2, 50))))),
            Map.entry(Veilleur.ID, new Entry(CORPS_DEF, 5, withParts(Veilleur.ID, List.of(skin("cuir_veilleur", 1, 2, 100), skin("viande_de_veilleur", 2, 4, 100),
                    skin("os", 1, 3, 80), skin("oeil", 1, 2, 40), skin("tendons", 1, 3, 60))))),
            Map.entry(Rat.ID, new Entry(CORPS_DEF, 2, withParts(Rat.ID, List.of(skin("peau_de_rat", 1, 1, 100), skin("viande_de_rat", 1, 1, 100), skin("os", 1, 1, 30))))),
            Map.entry(Mulot.ID, new Entry(CORPS_DEF, 2, withParts(Mulot.ID, List.of(skin("peau_de_mulot", 1, 1, 100), skin("viande_de_mulot", 1, 1, 100), skin("os", 1, 1, 20))))),
            Map.entry(RatonLaveur.ID, new Entry(CORPS_DEF, 3, withParts(RatonLaveur.ID, List.of(skin("viande_de_raton_laveur", 1, 2, 100), skin("os", 1, 1, 50))))),
            Map.entry(Chenille.ID, new Entry(CORPS_DEF, 2, withParts(Chenille.ID, List.of(skin("chair_de_chenille", 1, 2, 100), skin("soie_de_chenille", 1, 2, 60))))),
            Map.entry(Loup.ID, new Entry(CORPS_DEF, 3, withParts(Loup.ID, List.of(skin("viande_de_loup", 1, 3, 100), skin("os", 1, 2, 60), skin("tendons", 1, 1, 40))))),
            Map.entry(Loup.MUTANT, new Entry(CORPS_DEF, 4, withParts(Loup.MUTANT, List.of(skin("viande_mutante", 1, 3, 100), skin("os", 1, 2, 60), skin("oeil", 1, 2, 40), skin("tendons", 1, 2, 40))))),
            Map.entry(Ours.ID, new Entry(CORPS_DEF, 5, withParts(Ours.ID, List.of(skin("viande_d_ours", 3, 5, 100), GRAISSE, skin("os", 2, 3, 80), skin("tendons", 1, 3, 60))))),
            Map.entry(Ours.MUTANT, new Entry(CORPS_DEF, 6, withParts(Ours.MUTANT, List.of(skin("viande_mutante", 3, 6, 100), skin("os", 2, 4, 80), skin("oeil", 1, 2, 50), skin("tendons", 1, 3, 60))))),
            Map.entry(RatMutant.ID, new Entry(CORPS_DEF, 3, withParts(RatMutant.ID, List.of(skin("viande_mutante", 1, 2, 100), skin("os", 1, 1, 50), skin("oeil", 1, 1, 30))))),
            Map.entry(Bandit.ID, new Entry(CORPS_DEF, COUPES_DEF, HUMAN)),
            Map.entry(Chien.ID, new Entry(CORPS_DEF, 3, List.of(skin("os", 1, 2, 80), skin("tendons", 1, 1, 40)))),
            Map.entry(Chat.ID, new Entry(CORPS_DEF, 2, List.of(skin("os", 1, 1, 50)))),
            Map.entry(ChienMutant.ID, new Entry(CORPS_DEF, COUPES_DEF, List.of(skin("viande_mutante", 2, 3, 100), skin("os", 1, 3, 80), skin("oeil", 1, 1, 40), skin("tendons", 1, 2, 50)))),
            Map.entry(ChatMutant.ID, new Entry(CORPS_DEF, 3, List.of(skin("viande_mutante", 1, 2, 100), skin("os", 1, 2, 60), skin("oeil", 1, 3, 50)))));

    /** Cerf, biche, sanglier, castor, lièvre et leurs mutants. */
    private static final Map<String, Entry> GIBIER = Gibier.butins();

    public static Map<String, Entry> all() {
        return values;
    }

    // ---- JSON ----

    public static void load(String json) {
        Map<String, Entry> all = new LinkedHashMap<>();
        if (json != null && !json.isBlank()) {
            try {
                JsonObject root = JsonParser.parseString(json).getAsJsonObject();
                JsonObject mobs = root.has("mobs") && root.get("mobs").isJsonObject() ? root.getAsJsonObject("mobs") : new JsonObject();
                // Sauvegardes d'avant les items de dépeçage (v1) : un mob resté sans butin reçoit celui de départ.
                boolean old = num(root, "v", 1) < 2;
                for (Map.Entry<String, JsonElement> m : mobs.entrySet()) {
                    if (Mobs.def(m.getKey()) == null || !m.getValue().isJsonObject()) continue;
                    Entry entry = entry(m.getValue().getAsJsonObject());
                    if (old && entry.drops().isEmpty()) entry = new Entry(entry.corps(), entry.coupes(), base(m.getKey()).drops());
                    all.put(m.getKey(), entry);
                }
                // Réglages enregistrés avant la viande humaine : les bandits reçoivent leur butin de dépeçage s'ils n'en ont pas.
                Entry bandit = all.get(Bandit.ID);
                if (!root.has("humain") && bandit != null && !bandit.hasSkin()) {
                    List<Drop> drops = new ArrayList<>(bandit.drops());
                    drops.addAll(HUMAN);
                    all.put(Bandit.ID, new Entry(bandit.corps(), bandit.coupes(), drops));
                }
                // Réglages enregistrés avant les parties du corps : chaque mob les reçoit une fois.
                if (!root.has("parties"))
                    for (Map.Entry<String, Entry> e : all.entrySet())
                        e.setValue(new Entry(e.getValue().corps(), e.getValue().coupes(), withParts(e.getKey(), e.getValue().drops())));
                // Réglages enregistrés avant le butin des chenilles : elles le reçoivent une fois.
                Entry chenille = all.get(Chenille.ID);
                if (!root.has("chenille") && chenille != null && chenille.drops().isEmpty())
                    all.put(Chenille.ID, new Entry(chenille.corps(), base(Chenille.ID).coupes(), base(Chenille.ID).drops()));
                // Réglages enregistrés avant la graisse animale : les animaux gras la reçoivent une fois.
                if (!root.has("graisse"))
                    for (Map.Entry<String, Entry> e : all.entrySet()) {
                        Entry x = e.getValue();
                        if (x.drops().isEmpty() || x.drops().size() >= MAX_DROPS || !base(e.getKey()).drops().contains(GRAISSE)) continue;
                        List<Drop> drops = new ArrayList<>(x.drops());
                        drops.add(GRAISSE);
                        e.setValue(new Entry(x.corps(), x.coupes(), drops));
                    }
            } catch (Exception ignored) {
                // JSON abîmé : réglages de base plutôt que de planter.
            }
        }
        values = Map.copyOf(all);
    }

    /** Réglages d'un mob lus dans un objet JSON (cadavre, coupes, items). */
    private static Entry entry(JsonObject o) {
        List<Drop> drops = new ArrayList<>();
        if (o.has("drops") && o.get("drops").isJsonArray()) {
            for (JsonElement el : o.getAsJsonArray("drops")) {
                if (!el.isJsonObject()) continue;
                JsonObject d = el.getAsJsonObject();
                String item = str(d, "item");
                if (item.isEmpty()) continue;
                Drop drop = new Drop(item, num(d, "min", 1), num(d, "max", 1), num(d, "chance", 100),
                        d.has("depecage") && d.get("depecage").getAsBoolean());
                // Réglages enregistrés avant la hache de boucher : la viande passe à la découpe.
                drops.add(d.has("quand") ? new Drop(item, drop.min(), drop.max(), drop.chance(), num(d, "quand", drop.quand())) : drop);
            }
        }
        return new Entry(num(o, "corps", CORPS_DEF), num(o, "coupes", COUPES_DEF), drops);
    }

    /** Le butin d'un seul mob (ex. un bandit réglé à part) en texte JSON, et retour. */
    public static String entryJson(Entry e) {
        return entryObject(e).toString();
    }

    public static @org.jetbrains.annotations.Nullable Entry parseEntry(String json) {
        try {
            JsonElement el = JsonParser.parseString(json);
            return el.isJsonObject() ? entry(el.getAsJsonObject()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Butin de ce mob-là : le sien s'il a été réglé à part (bandit), sinon celui de son espèce. */
    public static Entry of(LivingEntity entity, String id) {
        if (entity instanceof Bandit b && b.loot() != null) return b.loot();
        return of(id);
    }

    private static String str(JsonObject o, String key) {
        try {
            return o.has(key) ? o.get(key).getAsString() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static int num(JsonObject o, String key, int def) {
        try {
            return o.has(key) ? (int) Math.round(o.get(key).getAsDouble()) : def;
        } catch (Exception e) {
            return def;
        }
    }

    public static String json() {
        return toJson(values);
    }

    public static String toJson(Map<String, Entry> all) {
        JsonObject mobs = new JsonObject();
        for (Map.Entry<String, Entry> m : all.entrySet()) {
            mobs.add(m.getKey(), entryObject(m.getValue()));
        }
        JsonObject root = new JsonObject();
        root.addProperty("v", 2);
        root.addProperty("humain", true);
        root.addProperty("parties", true);
        root.addProperty("chenille", true);
        root.addProperty("graisse", true);
        root.add("mobs", mobs);
        return root.toString();
    }

    private static JsonObject entryObject(Entry e) {
        JsonObject o = new JsonObject();
        o.addProperty("corps", e.corps());
        o.addProperty("coupes", e.coupes());
        JsonArray drops = new JsonArray();
        for (Drop d : e.drops()) {
            JsonObject j = new JsonObject();
            j.addProperty("item", d.item());
            j.addProperty("min", d.min());
            j.addProperty("max", d.max());
            j.addProperty("chance", d.chance());
            j.addProperty("depecage", d.skin());
            j.addProperty("quand", d.quand());
            drops.add(j);
        }
        o.add("drops", drops);
        return o;
    }

    // ---- butin à la mort ----

    /** À la mort d'un mob du mod : il lâche les items « à la mort » de son butin. */
    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        LivingEntity entity = event.getEntity();
        String id = Corps.id(entity);
        if (id == null) return;
        Entry e = of(entity, id);
        for (Drop d : e.drops()) {
            if (d.skin() || !fits(entity, d)) continue;
            ItemStack stack = d.roll(entity.getRandom());
            if (stack.isEmpty()) continue;
            ItemEntity drop = new ItemEntity(entity.level(), entity.getX(), entity.getY() + 0.3, entity.getZ(), stack);
            drop.setDefaultPickUpDelay();
            event.getDrops().add(drop);
        }
    }

    // ---- réseau ----

    /** Serveur → client : tout le butin. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "butin_reglages"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise le butin. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "butin_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            load(p.json());
            listener.run();
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, Butin::handleSave);
        Corps.register(registrar);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier le butin des mobs."), true);
                return;
            }
            load(payload.json());
            Data.get(player.server).store(json());
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé le butin des mobs", player.getGameProfile().getName());
            PacketDistributor.sendToAllPlayers(new AllPayload(json()));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        load(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        load("");
        Corps.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PacketDistributor.sendToPlayer(player, new AllPayload(json()));
    }

    /** Sauvegarde du butin dans le monde. */
    static final class Data extends SavedData {
        private static final String NAME = "pandoramc_butin";
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), NAME);
        }

        void store(String state) {
            json = state;
            setDirty();
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.json = tag.getString("Butin");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Butin", json);
            return tag;
        }
    }
}
