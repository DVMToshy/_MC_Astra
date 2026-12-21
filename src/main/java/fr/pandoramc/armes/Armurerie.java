package fr.pandoramc.armes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Atelier d'armurier : on fabrique une arme à feu TaCZ à partir d'un plan et de pièces (items du serveur).
 *
 * <ul>
 *   <li>Chaque craft (réglé dans F6 › Systèmes › Craft Arme) : un nom, l'arme TaCZ obtenue, un taux de réussite de base,
 *   un temps d'assemblage, comment le plan s'obtient (connu de base, trouvé dans le loot, acheté à un PNJ) et ses pièces.
 *   Chaque pièce = un nom (« Glissière »), l'item demandé (« Tôle d'acier ») et son emplacement sur le plan bleu.</li>
 *   <li>Les pièces ont un état (Neuf, Bon, Usé, Abîmé) qui ajoute ou retire des points au taux de réussite.
 *   Un item sans état compte comme « Bon » ; celles trouvées dans le loot reçoivent un état au hasard.</li>
 *   <li>Raté : une pièce au hasard casse, les autres sont rendues.</li>
 *   <li>Plans connus : par joueur, gardés dans la sauvegarde. Un « Plan d'arme » vierge (loot) tire un plan « loot »
 *   quand on le déplie ; on l'étudie ensuite pour l'apprendre.</li>
 * </ul>
 * Tout est vérifié côté serveur (pièces dans l'inventaire, établi à portée, temps d'assemblage, plan connu).
 */
public final class Armurerie {
    public static final String[] ETATS = {"neuf", "bon", "use", "abime"};
    public static final String[] ETAT_NOMS = {"Neuf", "Bon", "Usé", "Abîmé"};
    public static final int[] ETAT_COULEURS = {0x7FD18B, 0xCFD6DF, 0xE8B65C, 0xF29A8B};
    /** Chances (sur 100) de chaque état pour une pièce trouvée dans le loot. */
    private static final int[] LOOT_POIDS = {15, 40, 30, 15};
    public static final String[] SOURCES = {"base", "loot", "pnj"};
    public static final String[] SOURCE_NOMS = {"Connu de base", "Trouvé (loot)", "Acheté (PNJ)"};
    public static final int MAX_CRAFTS = 64;
    public static final int MAX_PARTS = 16;
    /** Taille du plan bleu (les emplacements des pièces sont dans cet espace). */
    public static final int PLAN_W = 780, PLAN_H = 420;

    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    /** État d'une pièce (neuf, bon, use, abime). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> ETAT =
            COMPONENTS.registerComponentType("etat", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));
    /** Craft d'un plan d'arme (vide = plan encore plié). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> PLAN =
            COMPONENTS.registerComponentType("plan_arme", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    /** Une pièce du plan : son nom, l'item demandé, son emplacement (rectangle tourné de {@code rot} degrés). */
    public record Part(String nom, String item, int x, int y, int w, int h, int rot) {
    }

    /** Un craft d'arme. {@code gun} = identifiant TaCZ (« tacz:ak47 »). */
    public record Craft(String id, String nom, String gun, int base, int temps, String source, List<Part> parts) {
    }

    /** Tous les crafts et les points donnés par chaque état. */
    public record State(List<Craft> crafts, int[] mods) {
    }

    private static volatile State state = defaults();
    /** Côté client : plans connus du joueur. */
    private static volatile Set<String> knownClient = Set.of();
    /** Côté serveur : plans connus par joueur. */
    private static final Map<UUID, Set<String>> KNOWN = new HashMap<>();
    /** Côté serveur : assemblages en cours (début, en ticks). */
    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private record Pending(String craft, BlockPos pos, long start) {
    }

    /** Côté client, branchés par l'interface. */
    public static Runnable listener = () -> {};
    public static Consumer<BlockPos> opener = p -> {};
    public static Consumer<ResultPayload> onResult = r -> {};
    public static java.util.function.BooleanSupplier clientCreative = () -> false;

    private Armurerie() {
    }

    public static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
        modBus.addListener(Armurerie::registerPayloads);
    }

    public static State state() {
        return state;
    }

    public static Set<String> knownClient() {
        return knownClient;
    }

    public static Craft craft(String id) {
        for (Craft c : state.crafts()) if (c.id().equals(id)) return c;
        return null;
    }

    public static int etat(ItemStack stack) {
        String e = stack.get(ETAT.get());
        if (e != null) for (int i = 0; i < ETATS.length; i++) if (ETATS[i].equals(e)) return i;
        return 1;
    }

    public static int mod(int etat) {
        int[] m = state.mods();
        return etat >= 0 && etat < m.length ? m[etat] : 0;
    }

    public static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Cet item sert-il de pièce dans un craft ? */
    public static boolean isPart(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String id = itemId(stack);
        for (Craft c : state.crafts()) for (Part p : c.parts()) if (p.item().equals(id)) return true;
        return false;
    }

    /** Pièce trouvée dans le loot : un état au hasard (si elle n'en a pas déjà un). */
    public static void stampLoot(ItemStack stack, RandomSource random) {
        if (stack.has(ETAT.get()) || !isPart(stack)) return;
        int r = random.nextInt(100), acc = 0;
        for (int i = 0; i < LOOT_POIDS.length; i++) {
            acc += LOOT_POIDS[i];
            if (r < acc) {
                stack.set(ETAT.get(), ETATS[i]);
                return;
            }
        }
    }

    public static int taux(Craft c, int[] etats) {
        int t = c.base();
        for (int e : etats) t += mod(e);
        return Math.max(0, Math.min(100, t));
    }

    // ---- valeurs par défaut (les 4 armes de la maquette, faites avec les items existants) ----

    private static Part p(String nom, String item, int x, int y, int w, int h, int rot) {
        return new Part(nom, "pandoramc:" + item, x, y, w, h, rot);
    }

    private static State defaults() {
        List<Craft> list = new ArrayList<>();
        list.add(new Craft("pistolet", "Pistolet 9 mm", "tacz:glock_17", 70, 40, "base", List.of(
                p("Glissière", "tole_d_acier", 172, 32, 465, 68, 0),
                p("Canon", "canon_d_arme", 495, 100, 140, 30, 0),
                p("Ressort récupérateur", "ressort", 380, 102, 110, 18, 0),
                p("Carcasse", "plaque_de_fer", 200, 102, 170, 28, 0),
                p("Mécanisme de détente", "engrenage", 338, 140, 56, 55, 0),
                p("Poignée", "crosse_d_arme", 175, 150, 105, 200, 20),
                p("Chargeur", "chute_de_tole", 150, 330, 115, 38, 0),
                p("Vis de montage", "vis", 295, 96, 26, 18, 0))));
        list.add(new Craft("revolver", "Revolver .357", "tacz:rhino357", 66, 50, "loot", List.of(
                p("Canon", "canon_d_arme", 350, 40, 355, 118, 0),
                p("Barillet", "roulement_a_billes", 245, 52, 105, 100, 0),
                p("Carcasse", "plaque_de_fer", 180, 35, 65, 150, 0),
                p("Crosse", "crosse_d_arme", 95, 115, 115, 245, 28),
                p("Mécanisme de détente", "engrenage", 262, 172, 100, 70, 0),
                p("Ressort du chien", "ressort", 178, 22, 45, 40, 0))));
        list.add(new Craft("pompe", "Fusil à pompe", "tacz:m870", 58, 70, "loot", List.of(
                p("Crosse", "crosse_d_arme", 30, 150, 250, 120, 0),
                p("Boîte de culasse", "tole_d_acier", 300, 135, 180, 55, 0),
                p("Canon long", "canon_d_arme", 480, 138, 270, 20, 0),
                p("Pompe", "plaque_de_fer", 485, 160, 140, 30, 0),
                p("Tube magasin", "tuyau_en_metal", 630, 160, 110, 16, 0),
                p("Mécanisme de détente", "engrenage", 268, 175, 50, 40, 0))));
        list.add(new Craft("assaut", "Fusil d'assaut", "tacz:ak47", 40, 120, "pnj", List.of(
                p("Crosse", "crosse_d_arme", 30, 148, 210, 115, 0),
                p("Couvercle de culasse", "tole_d_acier", 240, 105, 175, 24, 0),
                p("Carcasse", "plaque_de_fer", 240, 130, 175, 45, 0),
                p("Tube à gaz", "tuyau_en_metal", 420, 106, 200, 14, 0),
                p("Garde-main", "crosse_d_arme", 425, 122, 135, 38, 0),
                p("Canon", "canon_d_arme", 560, 133, 190, 22, 0),
                p("Chargeur", "chute_de_tole", 365, 170, 70, 130, -25),
                p("Mécanisme de détente", "engrenage", 288, 165, 45, 35, 0))));
        return new State(List.copyOf(list), new int[]{6, 0, -7, -15});
    }

    // ---- lecture / écriture (sauvegarde et réseau) ----

    public static CompoundTag write(State s) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (Craft c : s.crafts()) {
            CompoundTag ct = new CompoundTag();
            ct.putString("Id", c.id());
            ct.putString("Nom", c.nom());
            ct.putString("Arme", c.gun());
            ct.putInt("Base", c.base());
            ct.putInt("Temps", c.temps());
            ct.putString("Source", c.source());
            ListTag parts = new ListTag();
            for (Part p : c.parts()) {
                CompoundTag pt = new CompoundTag();
                pt.putString("Nom", p.nom());
                pt.putString("Item", p.item());
                pt.putIntArray("Zone", new int[]{p.x(), p.y(), p.w(), p.h(), p.rot()});
                parts.add(pt);
            }
            ct.put("Pieces", parts);
            list.add(ct);
        }
        tag.put("Crafts", list);
        tag.putIntArray("Etats", s.mods());
        return tag;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Angle ramené entre -179 et 180 degrés. */
    public static int angle(int a) {
        a = ((a % 360) + 360) % 360;
        return a > 180 ? a - 360 : a;
    }

    private static String cut(String s, int max) {
        s = s == null ? "" : s.strip();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Lit (et nettoie) un état : valeurs bornées, identifiants uniques. */
    public static State read(CompoundTag tag) {
        List<Craft> crafts = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        ListTag list = tag.getList("Crafts", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && crafts.size() < MAX_CRAFTS; i++) {
            CompoundTag ct = list.getCompound(i);
            String id = cut(ct.getString("Id"), 40);
            if (id.isEmpty() || !ids.add(id)) continue;
            List<Part> parts = new ArrayList<>();
            ListTag pl = ct.getList("Pieces", Tag.TAG_COMPOUND);
            for (int j = 0; j < pl.size() && parts.size() < MAX_PARTS; j++) {
                CompoundTag pt = pl.getCompound(j);
                int[] z = pt.getIntArray("Zone");
                if (z.length < 5) z = new int[]{300, 150, 120, 40, 0};
                int w = clamp(z[2], 6, PLAN_W), h = clamp(z[3], 6, PLAN_H);
                parts.add(new Part(cut(pt.getString("Nom"), 40), cut(pt.getString("Item"), 120),
                        clamp(z[0], -w / 2, PLAN_W - w / 2), clamp(z[1], -h / 2, PLAN_H - h / 2), w, h, angle(z[4])));
            }
            String source = ct.getString("Source");
            if (!List.of(SOURCES).contains(source)) source = "base";
            crafts.add(new Craft(id, cut(ct.getString("Nom"), 40), cut(ct.getString("Arme"), 120),
                    clamp(ct.getInt("Base"), 0, 100), clamp(ct.getInt("Temps"), 0, 3600), source, List.copyOf(parts)));
        }
        int[] m = tag.getIntArray("Etats");
        int[] mods = new int[4];
        for (int i = 0; i < 4; i++) mods[i] = i < m.length ? clamp(m[i], -100, 100) : new int[]{6, 0, -7, -15}[i];
        return new State(List.copyOf(crafts), mods);
    }

    // ---- sauvegarde ----

    public static final class Data extends SavedData {
        private static final String NAME = "pandoramc_armurerie";
        private CompoundTag tag = new CompoundTag();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Data::new, Data::load, null), NAME);
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            d.tag = tag.copy();
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.merge(this.tag);
            return tag;
        }
    }

    private static void save(MinecraftServer server) {
        Data d = Data.get(server);
        CompoundTag tag = write(state);
        tag.putBoolean("Init", true);
        CompoundTag known = new CompoundTag();
        KNOWN.forEach((uuid, set) -> {
            ListTag l = new ListTag();
            for (String s : set) l.add(StringTag.valueOf(s));
            known.put(uuid.toString(), l);
        });
        tag.put("Connus", known);
        d.tag = tag;
        d.setDirty();
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        CompoundTag tag = Data.get(event.getServer()).tag;
        KNOWN.clear();
        PENDING.clear();
        if (tag.getBoolean("Init")) {
            state = read(tag);
            CompoundTag known = tag.getCompound("Connus");
            for (String key : known.getAllKeys()) {
                try {
                    Set<String> set = new HashSet<>();
                    ListTag l = known.getList(key, Tag.TAG_STRING);
                    for (int i = 0; i < l.size(); i++) set.add(l.getString(i));
                    KNOWN.put(UUID.fromString(key), set);
                } catch (IllegalArgumentException ignored) {
                    // clé abîmée : on l'oublie
                }
            }
        } else {
            state = defaults();
            save(event.getServer());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        state = defaults();
        KNOWN.clear();
        PENDING.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new StatePayload(write(state)));
            sendKnown(player);
        }
    }

    // ---- plans connus ----

    public static boolean knows(ServerPlayer player, Craft c) {
        return c.source().equals("base") || player.isCreative() || KNOWN.getOrDefault(player.getUUID(), Set.of()).contains(c.id());
    }

    public static boolean knowsClient(Craft c) {
        return c.source().equals("base") || clientCreative.getAsBoolean() || knownClient.contains(c.id());
    }

    private static void sendKnown(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new KnownPayload(List.copyOf(KNOWN.getOrDefault(player.getUUID(), Set.of()))));
    }

    /** Apprend un plan (étudié depuis un Plan d'arme). false s'il était déjà connu. */
    static boolean learn(ServerPlayer player, Craft c) {
        if (knows(player, c)) return false;
        KNOWN.computeIfAbsent(player.getUUID(), u -> new HashSet<>()).add(c.id());
        save(player.server);
        sendKnown(player);
        return true;
    }

    /** Plan d'arme tout prêt pour ce craft (pour un PNJ ou un coffre). */
    public static ItemStack planFor(Craft c) {
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "plan_d_arme")));
        if (stack.isEmpty()) return stack;
        name(stack, c);
        return stack;
    }

    static void name(ItemStack stack, Craft c) {
        stack.set(PLAN.get(), c.id());
        stack.set(DataComponents.ITEM_NAME, Component.literal("Plan : " + c.nom()));
    }

    /** Plan vierge déplié : un plan « loot » au hasard, de préférence un que le joueur ne connaît pas. */
    static Craft drawLootPlan(ServerPlayer player) {
        List<Craft> loot = new ArrayList<>(), unknown = new ArrayList<>();
        for (Craft c : state.crafts()) {
            if (!c.source().equals("loot")) continue;
            loot.add(c);
            if (!knows(player, c)) unknown.add(c);
        }
        List<Craft> pool = unknown.isEmpty() ? loot : unknown;
        return pool.isEmpty() ? null : pool.get(player.getRandom().nextInt(pool.size()));
    }

    // ---- ouverture de l'établi ----

    public static void open(ServerPlayer player, BlockPos pos) {
        PacketDistributor.sendToPlayer(player, new StatePayload(write(state)));
        sendKnown(player);
        PacketDistributor.sendToPlayer(player, new OpenPayload(pos));
    }

    // ---- réseau ----

    /** Serveur → client : tous les crafts et les points des états. */
    public record StatePayload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie"));
        public static final StreamCodec<FriendlyByteBuf, StatePayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, StatePayload::tag, StatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : les plans que le joueur connaît. */
    public record KnownPayload(List<String> ids) implements CustomPacketPayload {
        public static final Type<KnownPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_connus"));
        public static final StreamCodec<FriendlyByteBuf, KnownPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_CRAFTS * 4)), KnownPayload::ids, KnownPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : ouvre l'atelier de l'établi en {@code pos}. */
    public record OpenPayload(BlockPos pos) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_ouvrir"));
        public static final StreamCodec<FriendlyByteBuf, OpenPayload> STREAM_CODEC =
                StreamCodec.composite(BlockPos.STREAM_CODEC, OpenPayload::pos, OpenPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur (admin) : remplace tous les crafts. */
    public record EditPayload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<EditPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_modifier"));
        public static final StreamCodec<FriendlyByteBuf, EditPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, EditPayload::tag, EditPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur (admin) : « plan » = reçoit le plan du craft {@code arg} dans son inventaire. */
    public record ActionPayload(String action, String arg) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_action"));
        public static final StreamCodec<FriendlyByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), ActionPayload::action, ByteBufCodecs.stringUtf8(64), ActionPayload::arg, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur : assemblage. {@code phase} 0 = le joueur lance l'assemblage, 1 = le temps est écoulé.
     * {@code slots} = case d'inventaire choisie pour chaque pièce, dans l'ordre du plan.
     */
    public record AssemblePayload(String craft, BlockPos pos, int phase, List<Integer> slots) implements CustomPacketPayload {
        public static final Type<AssemblePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_assembler"));
        public static final StreamCodec<FriendlyByteBuf, AssemblePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), AssemblePayload::craft, BlockPos.STREAM_CODEC, AssemblePayload::pos,
                ByteBufCodecs.VAR_INT, AssemblePayload::phase, ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_PARTS)), AssemblePayload::slots,
                AssemblePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : résultat. {@code kind} 0 = refusé (message), 1 = lancé, 2 = réussi, 3 = raté. */
    public record ResultPayload(int kind, String text) implements CustomPacketPayload {
        public static final Type<ResultPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_resultat"));
        public static final StreamCodec<FriendlyByteBuf, ResultPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ResultPayload::kind, ByteBufCodecs.stringUtf8(256), ResultPayload::text, ResultPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1");
        r.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            state = read(p.tag());
            listener.run();
        }));
        r.playToClient(KnownPayload.TYPE, KnownPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            knownClient = Set.copyOf(p.ids());
            listener.run();
        }));
        r.playToClient(OpenPayload.TYPE, OpenPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p.pos())));
        r.playToClient(ResultPayload.TYPE, ResultPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onResult.accept(p)));
        r.playToServer(EditPayload.TYPE, EditPayload.STREAM_CODEC, Armurerie::handleEdit);
        r.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, Armurerie::handleAction);
        r.playToServer(AssemblePayload.TYPE, AssemblePayload.STREAM_CODEC, Armurerie::handleAssemble);
    }

    private static void handleEdit(EditPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les crafts d'armes."), true);
                return;
            }
            state = read(p.tag());
            save(player.server);
            PacketDistributor.sendToAllPlayers(new StatePayload(write(state)));
            player.displayClientMessage(Component.literal("Crafts d'armes mis à jour pour tout le monde"), true);
        });
    }

    private static void handleAction(ActionPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player) || !ItemEditsNetwork.canEdit(player)) return;
            if (p.action().equals("plan")) {
                Craft c = craft(p.arg());
                if (c == null) {
                    player.displayClientMessage(Component.literal("Actualise d'abord ce craft."), true);
                    return;
                }
                ItemStack plan = planFor(c);
                if (!plan.isEmpty()) player.getInventory().placeItemBackInInventory(plan);
                player.displayClientMessage(Component.literal("Plan « " + c.nom() + " » ajouté à ton inventaire"), true);
            }
        });
    }

    private static void refuse(ServerPlayer player, String text) {
        PacketDistributor.sendToPlayer(player, new ResultPayload(0, text));
    }

    /** Vérifie l'établi, le plan et les pièces ; renvoie les états des pièces, ou null (message déjà envoyé). */
    private static int[] check(ServerPlayer player, Craft c, BlockPos pos, List<Integer> slots) {
        if (c == null) {
            refuse(player, "Ce plan n'existe plus.");
            return null;
        }
        if (!(player.level().getBlockState(pos).getBlock() instanceof ArmurierBlock) || player.distanceToSqr(pos.getCenter()) > 64) {
            refuse(player, "Reste près de l'établi.");
            return null;
        }
        if (!knows(player, c)) {
            refuse(player, "Tu ne connais pas ce plan.");
            return null;
        }
        if (slots.size() != c.parts().size()) {
            refuse(player, "Pose toutes les pièces sur le plan.");
            return null;
        }
        Inventory inv = player.getInventory();
        Map<Integer, Integer> uses = new HashMap<>();
        int[] etats = new int[slots.size()];
        for (int i = 0; i < slots.size(); i++) {
            int slot = slots.get(i);
            if (slot < 0 || slot >= inv.getContainerSize()) {
                refuse(player, "Pièce introuvable.");
                return null;
            }
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty() || !itemId(stack).equals(c.parts().get(i).item())) {
                refuse(player, "Il te manque la pièce « " + c.parts().get(i).nom() + " ».");
                return null;
            }
            int n = uses.merge(slot, 1, Integer::sum);
            if (n > stack.getCount()) {
                refuse(player, "Pas assez de « " + stack.getHoverName().getString() + " ».");
                return null;
            }
            etats[i] = etat(stack);
        }
        return etats;
    }

    private static void handleAssemble(AssemblePayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            Craft c = craft(p.craft());
            int[] etats = check(player, c, p.pos(), p.slots());
            if (etats == null) {
                PENDING.remove(player.getUUID());
                return;
            }
            long now = player.server.getTickCount();
            if (p.phase() == 0) {
                PENDING.put(player.getUUID(), new Pending(c.id(), p.pos().immutable(), now));
                player.level().playSound(null, p.pos(), SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.6F, 1.2F);
                PacketDistributor.sendToPlayer(player, new ResultPayload(1, ""));
                return;
            }
            Pending pending = PENDING.remove(player.getUUID());
            if (pending == null || !pending.craft().equals(c.id()) || !pending.pos().equals(p.pos())
                    || now - pending.start() < c.temps() * 20L - 20) {
                refuse(player, "L'assemblage a été interrompu.");
                return;
            }
            finish(player, c, p.slots(), etats);
        });
    }

    private static void finish(ServerPlayer player, Craft c, List<Integer> slots, int[] etats) {
        Inventory inv = player.getInventory();
        List<ItemStack> taken = new ArrayList<>();
        for (int slot : slots) {
            ItemStack stack = inv.getItem(slot);
            taken.add(stack.copyWithCount(1));
            stack.shrink(1);
        }
        inv.setChanged();
        int taux = taux(c, etats);
        boolean ok = player.getRandom().nextInt(100) < taux;
        if (ok) {
            ItemStack gun = Tacz.loaded() ? TaczGuns.build(c.gun(), player.server.registryAccess()) : ItemStack.EMPTY;
            if (gun.isEmpty()) {
                // Arme introuvable (TaCZ absent ou pack retiré) : on rend tout.
                for (ItemStack s : taken) inv.placeItemBackInInventory(s);
                refuse(player, "L'arme « " + c.gun() + " » n'existe pas sur ce serveur.");
                return;
            }
            TaczGuns.unload(gun);
            inv.placeItemBackInInventory(gun);
            player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5F, 1.4F);
            PacketDistributor.sendToPlayer(player, new ResultPayload(2, c.nom() + " assemblé avec " + taux + " % de chances. Tu l'as avec toi."));
        } else {
            int lost = player.getRandom().nextInt(taken.size());
            for (int i = 0; i < taken.size(); i++) if (i != lost) inv.placeItemBackInInventory(taken.get(i));
            player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 0.8F, 0.8F);
            PacketDistributor.sendToPlayer(player, new ResultPayload(3, "La pièce « " + c.parts().get(lost).nom() + " » ("
                    + taken.get(lost).getHoverName().getString() + ") s'est brisée pendant le montage. Les autres pièces te reviennent."));
        }
    }
}
