package fr.pandoramc.document;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.imprimante.Printers;
import fr.pandoramc.laptop.LaptopNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Appli « Document » des terminaux de faction : le joueur écrit des quêtes et des annonces (brouillons gardés côté
 * serveur), les finalise (elles ne bougent plus et deviennent des documents de sa faction), puis les imprime sur
 * l'imprimante reliée en Bluetooth au terminal. Une impression = un item « document » qui garde le texte et qu'on
 * lit au clic droit (ou qu'on punaise sur un tableau). Cartouche d'encre = 20 pages.
 */
public final class Documents {
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);

    /** Le texte d'un document imprimé. */
    public record Doc(String type, String title, String body, String reward, String place, String author, String faction,
                      int color, String emblem, int seal) {
        public static final Codec<Doc> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("type").forGetter(Doc::type),
                Codec.STRING.fieldOf("titre").forGetter(Doc::title),
                Codec.STRING.fieldOf("texte").forGetter(Doc::body),
                Codec.STRING.optionalFieldOf("recompense", "").forGetter(Doc::reward),
                Codec.STRING.optionalFieldOf("lieu", "").forGetter(Doc::place),
                Codec.STRING.optionalFieldOf("auteur", "").forGetter(Doc::author),
                Codec.STRING.optionalFieldOf("faction", "").forGetter(Doc::faction),
                Codec.INT.optionalFieldOf("couleur", 0x8A8E95).forGetter(Doc::color),
                Codec.STRING.optionalFieldOf("embleme", "").forGetter(Doc::emblem),
                Codec.INT.optionalFieldOf("sceau", 0).forGetter(Doc::seal)
        ).apply(i, Doc::new));
        public static final StreamCodec<ByteBuf, Doc> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

        /** Avis d'expulsion d'un logement : imprimé depuis l'appli Immobilier, à coller sur la sonnette. */
        public static final String EXPULSION = "expulsion";

        public boolean expulsion() {
            return type.equals(EXPULSION);
        }

        public boolean quest() {
            return type.equals("quete");
        }
    }

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Doc>> DOC =
            COMPONENTS.registerComponentType("document", b -> b.persistent(Doc.CODEC).networkSynchronized(Doc.STREAM_CODEC));

    public static final DeferredItem<Item> CARTOUCHE =
            PandoraMC.ITEMS.register("cartouche_encre", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<DocumentItem> DOCUMENT =
            PandoraMC.ITEMS.register("document", () -> new DocumentItem(new Item.Properties().stacksTo(16)));

    /** Côté client : ouvre la lecture d'un document (branché par le client). */
    public static Consumer<ItemStack> openDoc = stack -> {};

    /** Couleurs de sceau proposées dans l'appli (RGB). 0 = pas de sceau (anciens documents). */
    public static final int[] SEALS = {0xA8231E, 0x6E1423, 0xC8641E, 0xC9A227, 0x2F7D3A, 0x1F4E9E, 0x5B2C83, 0x2A2A2A};

    public static final int MAX_PER_PLAYER = 30, MAX_TITLE = 40, MAX_BODY = 600, MAX_EXTRA = 60, MAX_COPIES = 8;

    private Documents() {}

    /** À appeler avant l'enregistrement des items du mod. */
    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        modEventBus.addListener(Documents::registerPayloads);
        modEventBus.addListener(Documents::creativeTab);
    }

    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(CARTOUCHE.get());
    }

    // --- Sauvegarde --------------------------------------------------------------------------------

    /** Un document écrit sur un terminal (brouillon ou finalisé). */
    static final class Entry {
        int id;
        String owner = "", ownerName = "";
        /** Base (générateur) du terminal où le document a été finalisé, ou "". */
        String base = "";
        String type = "annonce", title = "", body = "", reward = "", place = "";
        /** Couleur du sceau (RGB). */
        int seal = SEALS[0];
        boolean fin;
        long date;
    }

    static final class State {
        int nextId = 1;
        List<Entry> docs = new ArrayList<>();

        Entry get(int id) {
            for (Entry e : docs) if (e.id == id) return e;
            return null;
        }
    }

    private static final Gson GSON = new Gson();

    static final class Data extends SavedData {
        State state = new State();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_documents");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            try {
                State s = GSON.fromJson(tag.getString("Documents"), State.class);
                if (s != null && s.docs != null) d.state = s;
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : documents illisibles", e);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Documents", GSON.toJson(state));
            return tag;
        }
    }

    // --- Réseau ------------------------------------------------------------------------------------

    public record ActionPayload(BlockPos pos, String json) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(rl("document_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ActionPayload::pos, ByteBufCodecs.stringUtf8(4096), ActionPayload::json, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record StatePayload(String json, String msg) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(rl("document_etat"));
        public static final StreamCodec<ByteBuf, StatePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), StatePayload::json, ByteBufCodecs.stringUtf8(512), StatePayload::msg, StatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Côté client : nouvel état reçu (branché par le client). */
    public static Consumer<StatePayload> onState = p -> {};

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, Documents::handle);
        registrar.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onState.accept(p)));
    }

    private static void handle(ActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!LaptopNetwork.usingTerminal(player, payload.pos())) return;
            JsonObject o;
            try {
                o = JsonParser.parseString(payload.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            Data data = Data.get(player.server);
            JsonObject reply = new JsonObject();
            String msg;
            try {
                msg = act(player, payload.pos(), data.state, str(o, "op"), o, reply);
            } catch (Exception e) {
                msg = "Opération impossible.";
            }
            if (!str(o, "op").equals("etat")) data.setDirty();
            send(player, payload.pos(), data.state, msg == null ? "" : msg, reply);
        });
    }

    private static String act(ServerPlayer player, BlockPos pos, State s, String op, JsonObject o, JsonObject reply) {
        String me = player.getStringUUID();
        ServerLevel level = player.serverLevel();
        Entry e = s.get(integer(o, "id", 0));
        // Droits du compte de faction connecté : écrire / imprimer, supprimer les documents des autres.
        if ((op.equals("creer") || op.equals("maj") || op.equals("finaliser") || op.equals("imprimer"))
                && !fr.pandoramc.generateur.Comptes.has(player, pos, "documents")) return "Ton grade ne permet pas d'écrire ou d'imprimer.";
        if (op.equals("supprimer") && e != null && !e.owner.equals(me) && !fr.pandoramc.generateur.Comptes.has(player, pos, "documents.gerer")) {
            return "Ton grade ne permet pas de supprimer les documents des autres.";
        }
        switch (op) {
            case "etat" -> {
                return null;
            }
            case "creer" -> {
                long mine = s.docs.stream().filter(d -> d.owner.equals(me)).count();
                if (mine >= MAX_PER_PLAYER) return "Trop de documents : supprimes-en avant d'en écrire d'autres.";
                Entry d = new Entry();
                d.id = s.nextId++;
                d.owner = me;
                d.ownerName = player.getGameProfile().getName();
                d.type = str(o, "type").equals("quete") ? "quete" : "annonce";
                d.date = System.currentTimeMillis();
                s.docs.add(d);
                reply.addProperty("sel", d.id);
                return null;
            }
            case "maj" -> {
                if (e == null || !e.owner.equals(me)) return null;
                if (e.fin) return "Ce document est finalisé : il ne peut plus être modifié.";
                e.title = clean(str(o, "titre"), MAX_TITLE);
                e.body = clean(str(o, "texte"), MAX_BODY);
                e.reward = clean(str(o, "recompense"), MAX_EXTRA);
                e.place = clean(str(o, "lieu"), MAX_EXTRA);
                return str(o, "silencieux").isEmpty() ? "Brouillon enregistré." : null;
            }
            case "sceau" -> {
                if (e == null || !e.owner.equals(me) || e.fin) return null;
                int c = integer(o, "couleur", SEALS[0]);
                for (int v : SEALS) if (v == c) e.seal = c;
                return null;
            }
            case "finaliser" -> {
                if (e == null || !e.owner.equals(me) || e.fin) return null;
                if (e.title.isBlank()) return "Donne un titre au document avant de le finaliser.";
                if (e.body.isBlank()) return "Le document est vide.";
                e.fin = true;
                e.base = Bases.baseOf(level, pos);
                e.date = System.currentTimeMillis();
                return "Document finalisé : prêt à imprimer.";
            }
            case "supprimer" -> {
                if (e == null || !canManage(e, me, Bases.baseOf(level, pos))) return null;
                s.docs.remove(e);
                return "Document supprimé.";
            }
            case "imprimer" -> {
                if (e == null || !canManage(e, me, Bases.baseOf(level, pos))) return null;
                if (!e.fin) return "Finalise le document avant de l'imprimer.";
                int copies = Math.max(1, Math.min(MAX_COPIES, integer(o, "copies", 1)));
                String err = Printers.print(level, pos, stack(e, player.server), copies);
                return err != null ? err : copies == 1 ? "Impression lancée." : "Impression de " + copies + " pages lancée.";
            }
            case "deconnecter" -> {
                return Printers.disconnect(level, pos) ? "Imprimante déconnectée." : "Aucune imprimante reliée.";
            }
            default -> {
                return null;
            }
        }
    }

    /** Peut lire, imprimer, supprimer : l'auteur, ou qui se connecte à un terminal de la base du document. */
    private static boolean canManage(Entry e, String me, String base) {
        if (e.owner.equals(me)) return true;
        return e.fin && e.base != null && !e.base.isEmpty() && e.base.equals(base);
    }

    /** L'item imprimé. */
    static ItemStack stack(Entry e, MinecraftServer server) {
        ItemStack stack = new ItemStack(DOCUMENT.get());
        String name = e.base == null || e.base.isEmpty() ? "" : Bases.name(server, e.base);
        stack.set(DOC.get(), new Doc(e.type, e.title, e.body, e.reward, e.place, e.ownerName,
                name, name.isEmpty() ? 0x8A8E95 : Bases.color(server, e.base), name.isEmpty() ? "" : "\u26A1", e.seal == 0 ? SEALS[0] : e.seal));
        return stack;
    }

    private static JsonObject view(Entry e, boolean manage) {
        JsonObject v = new JsonObject();
        v.addProperty("id", e.id);
        v.addProperty("type", e.type);
        v.addProperty("titre", e.title);
        v.addProperty("texte", e.body);
        v.addProperty("recompense", e.reward);
        v.addProperty("lieu", e.place);
        v.addProperty("auteur", e.ownerName);
        v.addProperty("fin", e.fin);
        v.addProperty("date", e.date);
        v.addProperty("gerer", manage);
        v.addProperty("sceau", e.seal == 0 ? SEALS[0] : e.seal);
        return v;
    }

    private static void send(ServerPlayer player, BlockPos pos, State s, String msg, JsonObject reply) {
        String me = player.getStringUUID();
        JsonObject o = reply;
        JsonArray mine = new JsonArray(), faction = new JsonArray();
        String base = Bases.baseOf(player.serverLevel(), pos);
        boolean manage = fr.pandoramc.generateur.Comptes.has(player, pos, "documents.gerer");
        for (int i = s.docs.size() - 1; i >= 0; i--) {
            Entry e = s.docs.get(i);
            if (e.owner.equals(me)) mine.add(view(e, true));
            if (e.fin && !base.isEmpty() && base.equals(e.base)) faction.add(view(e, e.owner.equals(me) || manage));
        }
        o.add("mine", mine);
        o.add("faction", faction);
        o.addProperty("factionName", base.isEmpty() ? "" : Bases.name(player.server, base));
        o.addProperty("gerer", manage);
        o.add("printer", Printers.status(player.serverLevel(), pos));
        PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int integer(JsonObject o, String k, int def) {
        try {
            return o.has(k) ? o.get(k).getAsInt() : def;
        } catch (Exception e) {
            return def;
        }
    }

    /** Garde le texte (retours à la ligne compris), sans caractères de contrôle, coupé à {@code max}. */
    private static String clean(String text, int max) {
        StringBuilder b = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '\n' || c >= 32 && c != 127 && c != '§') b.append(c);
            if (b.length() >= max) break;
        }
        return b.toString().strip();
    }
}
