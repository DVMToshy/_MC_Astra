package fr.pandoramc.generateur;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.laptop.LaptopNetwork;
import fr.pandoramc.money.Money;
import fr.pandoramc.station.MerchantNpc;
import fr.pandoramc.station.StationConfig;
import fr.pandoramc.station.StationRecipe;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Ressources des bases : PNJ marchands reliés à une base (ils vendent ce que ses membres déposent dans leur réserve),
 * ventes suivies (par article, par jour, journal) et caisse de la base où va l'argent des ventes.
 * L'appli Gestion des terminaux affiche tout ça ; les PNJ peuvent être dans un coin du monde non chargé, donc
 * on garde ici une copie de leurs articles, mise à jour à chaque vente, réapprovisionnement ou réglage.
 */
public final class Ressources {
    public static final int MAX_SALES = 300, DAYS = 7;

    private Ressources() {}

    // --- Données -----------------------------------------------------------------------------

    static final class Art {
        String label = "";
        long price;
        int stock;
    }

    static final class Npc {
        String base = "";
        String name = "", dim = "";
        int x, y, z;
        List<Art> articles = new ArrayList<>();
        /** Ventes par article (libellé) : [quantité, recette en centimes]. */
        Map<String, long[]> totals = new LinkedHashMap<>();
    }

    static final class Sale {
        long t;
        String base = "";
        String npc = "", buyer = "", article = "";
        int qty;
        long amount;
    }

    static final class State {
        Map<String, Npc> npcs = new LinkedHashMap<>();
        /** Caisse de chaque base (centimes). */
        Map<String, Long> caisse = new HashMap<>();
        /** Recette par jour (jour depuis 1970 → centimes), par base. */
        Map<String, Map<Long, Long>> days = new HashMap<>();
        List<Sale> sales = new ArrayList<>();
    }

    private static final Gson GSON = new Gson();

    static final class Data extends SavedData {
        State state = new State();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_ressources");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            try {
                State s = GSON.fromJson(tag.getString("Bases"), State.class);
                if (s != null) {
                    if (s.npcs == null) s.npcs = new LinkedHashMap<>();
                    if (s.caisse == null) s.caisse = new HashMap<>();
                    if (s.days == null) s.days = new HashMap<>();
                    if (s.sales == null) s.sales = new ArrayList<>();
                    d.state = s;
                }
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : ressources des bases illisibles", e);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Bases", GSON.toJson(state));
            return tag;
        }
    }

    private static Data data(MerchantNpc npc) {
        return npc.getServer() == null ? null : Data.get(npc.getServer());
    }

    /** Nom affiché d'un article : le premier item donné (× quantité), « + … » s'il y en a d'autres. */
    public static String label(StationRecipe r) {
        if (r.outputs.isEmpty()) return "?";
        ItemStack first = r.outputs.get(0);
        String s = first.getHoverName().getString() + (first.getCount() > 1 ? " ×" + first.getCount() : "");
        return r.outputs.size() > 1 ? s + " + " + (r.outputs.size() - 1) : s;
    }

    // --- Appelé par les PNJ ---------------------------------------------------------------------

    /** Met à jour la copie du PNJ (nom, place, articles, stock), ou l'oublie s'il n'a plus de base. */
    public static void touch(MerchantNpc npc) {
        Data d = data(npc);
        if (d == null) return;
        StationConfig c = npc.config();
        String id = npc.getStringUUID();
        if (c.base.isEmpty()) {
            if (d.state.npcs.remove(id) != null) d.setDirty();
            return;
        }
        npc.refreshStock();
        Npc n = d.state.npcs.computeIfAbsent(id, k -> new Npc());
        n.base = c.base;
        n.name = c.name;
        n.dim = npc.level().dimension().location().toString();
        n.x = npc.getBlockX();
        n.y = npc.getBlockY();
        n.z = npc.getBlockZ();
        n.articles = new ArrayList<>();
        for (StationRecipe r : c.recipes) {
            if (!r.isUsable()) continue;
            Art a = new Art();
            a.label = label(r);
            a.price = r.price;
            a.stock = r.stock;
            n.articles.add(a);
        }
        d.setDirty();
    }

    /** PNJ retiré pour de bon : on l'oublie (ses ventes restent dans le journal et les totaux par jour). */
    public static void forget(MerchantNpc npc) {
        Data d = data(npc);
        if (d != null && d.state.npcs.remove(npc.getStringUUID()) != null) d.setDirty();
    }

    /** Vente faite par un PNJ de base : statistiques, journal, et l'argent va dans la caisse. */
    public static void sold(MerchantNpc npc, StationRecipe r, int qty, long amount, ServerPlayer buyer) {
        Data d = data(npc);
        if (d == null || qty <= 0) return;
        StationConfig c = npc.config();
        String root = c.base;
        if (root.isEmpty()) return;
        touch(npc);
        Npc n = d.state.npcs.get(npc.getStringUUID());
        String label = label(r);
        if (n != null) {
            long[] t = n.totals.computeIfAbsent(label, k -> new long[2]);
            t[0] += qty;
            t[1] += amount;
        }
        if (amount > 0) {
            d.state.caisse.merge(root, amount, (a, b) -> Math.min(Money.MAX, a + b));
            d.state.days.computeIfAbsent(root, k -> new HashMap<>()).merge(LocalDate.now().toEpochDay(), amount, Long::sum);
        } else {
            d.state.days.computeIfAbsent(root, k -> new HashMap<>()).putIfAbsent(LocalDate.now().toEpochDay(), 0L);
        }
        Sale s = new Sale();
        s.t = System.currentTimeMillis();
        s.base = root;
        s.npc = c.name;
        s.buyer = buyer.getGameProfile().getName();
        s.article = label;
        s.qty = qty;
        s.amount = amount;
        d.state.sales.add(s);
        while (d.state.sales.size() > MAX_SALES) d.state.sales.remove(0);
        // On ne garde que les 60 derniers jours.
        long old = LocalDate.now().toEpochDay() - 60;
        for (Map<Long, Long> m : d.state.days.values()) m.keySet().removeIf(day -> day < old);
        d.setDirty();
    }

    /** Peut ouvrir la réserve de ce PNJ : membre de sa base (s'est connecté à un de ses terminaux), ou admin. */
    public static boolean mayStock(ServerPlayer player, MerchantNpc npc) {
        String base = npc.config().base;
        if (base.isEmpty()) return false;
        if (player.hasPermissions(2) || fr.pandoramc.staff.Staff.shown(player) == fr.pandoramc.staff.Grade.ADMINISTRATEUR
                || Bases.member(player.server, base, player.getStringUUID())) return true;
        player.displayClientMessage(Component.literal("Réserve réservée aux membres de " + Bases.name(player.server, base) + "."), true);
        return false;
    }

    // --- Appli Gestion des terminaux ---------------------------------------------------------------

    public record ActionPayload(BlockPos pos, String json) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(rl("gestion_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ActionPayload::pos, ByteBufCodecs.stringUtf8(1024), ActionPayload::json, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record StatePayload(String json, String msg) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(rl("gestion_etat"));
        public static final StreamCodec<ByteBuf, StatePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), StatePayload::json, ByteBufCodecs.stringUtf8(512), StatePayload::msg, StatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Côté client : nouvel état reçu (branché par le client). */
    public static java.util.function.Consumer<StatePayload> onState = p -> {};

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, Ressources::handle);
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
            Data d = Data.get(player.server);
            String msg = null;
            String base = Bases.baseOf(player.serverLevel(), payload.pos());
            String op = o.has("op") ? o.get("op").getAsString() : "";
            if (op.equals("retirer") && !base.isEmpty()) {
                long want;
                try {
                    want = o.get("montant").getAsLong();
                } catch (Exception e) {
                    want = 0;
                }
                long have = d.state.caisse.getOrDefault(base, 0L);
                want = Math.min(want, have);
                long bank = Money.get(player, true);
                want = Math.min(want, Money.MAX - bank);
                if (want <= 0) msg = "La caisse est vide.";
                else {
                    d.state.caisse.put(base, have - want);
                    Money.set(player, true, bank + want);
                    d.setDirty();
                    msg = Money.format(want) + " versés sur ton compte en banque.";
                }
            } else if (op.equals("renommer") && !base.isEmpty()) {
                Bases.rename(player.server, base, o.has("nom") ? o.get("nom").getAsString() : "");
                msg = "Base renommée.";
            }
            send(player, payload.pos(), d.state, msg == null ? "" : msg);
        });
    }

    private static void send(ServerPlayer player, BlockPos pos, State s, String msg) {
        ServerLevel level = player.serverLevel();
        JsonObject o = new JsonObject();
        // Générateur de la base (appli Générateur).
        BlockPos gen = Bases.nearest(level, pos);
        GeneratorBlock.Etat etat = Bases.etat(level, gen);
        JsonObject g = new JsonObject();
        g.addProperty("present", gen != null);
        if (gen != null) {
            g.addProperty("etat", etat == null ? "?" : etat.name().toLowerCase(java.util.Locale.ROOT));
            g.addProperty("pos", gen.getX() + " " + gen.getY() + " " + gen.getZ());
            g.addProperty("distance", (int) Math.round(Math.sqrt(gen.distSqr(pos))));
        }
        o.add("generateur", g);
        String main = gen == null ? "" : Bases.key(level, gen);
        o.addProperty("faction", main.isEmpty() ? "" : Bases.name(player.server, main));
        if (main.isEmpty()) {
            PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
            return;
        }
        o.addProperty("membres", Bases.memberCount(player.server, main));
        o.addProperty("color", 0xE8A33D);
        o.addProperty("emblem", "\u26A1");
        o.addProperty("voir", true);
        o.addProperty("retirer", true);
        o.addProperty("caisse", s.caisse.getOrDefault(main, 0L));
        o.addProperty("stock", true);
        // 7 derniers jours (du plus ancien à aujourd'hui).
        Map<Long, Long> days = s.days.getOrDefault(main, Map.of());
        long today = LocalDate.now().toEpochDay();
        JsonArray week = new JsonArray();
        for (long day = today - DAYS + 1; day <= today; day++) {
            JsonObject v = new JsonObject();
            v.addProperty("jour", LocalDate.ofEpochDay(day).getDayOfWeek().getValue());
            v.addProperty("montant", days.getOrDefault(day, 0L));
            week.add(v);
        }
        o.add("semaine", week);
        JsonArray npcs = new JsonArray();
        for (Map.Entry<String, Npc> e : s.npcs.entrySet()) {
            Npc n = e.getValue();
            if (!main.equals(n.base)) continue;
            JsonObject v = new JsonObject();
            v.addProperty("nom", n.name);
            v.addProperty("groupe", "");
            v.addProperty("pos", n.x + " " + n.y + " " + n.z);
            JsonArray arts = new JsonArray();
            for (Art a : n.articles) {
                JsonObject av = new JsonObject();
                av.addProperty("nom", a.label);
                av.addProperty("prix", a.price);
                av.addProperty("stock", a.stock);
                long[] t = n.totals.getOrDefault(a.label, new long[2]);
                av.addProperty("vendus", t[0]);
                av.addProperty("recette", t[1]);
                arts.add(av);
            }
            v.add("articles", arts);
            npcs.add(v);
        }
        o.add("pnj", npcs);
        JsonArray sales = new JsonArray();
        for (int i = s.sales.size() - 1; i >= 0 && sales.size() < 60; i--) {
            Sale x = s.sales.get(i);
            if (!main.equals(x.base)) continue;
            JsonObject v = new JsonObject();
            v.addProperty("t", x.t);
            v.addProperty("pnj", x.npc);
            v.addProperty("acheteur", x.buyer);
            v.addProperty("article", x.article);
            v.addProperty("qte", x.qty);
            v.addProperty("montant", x.amount);
            sales.add(v);
        }
        o.add("ventes", sales);
        PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
    }
}
