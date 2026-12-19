package fr.pandoramc.faction;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.faction.FactionModel.Faction;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Ressources des factions : PNJ marchands reliés à une faction (stock limité, réapprovisionné par ses membres),
 * ventes suivies (par article, par jour, journal) et caisse de la faction principale où va l'argent des ventes.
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
        int faction;
        String name = "", dim = "";
        int x, y, z;
        List<Art> articles = new ArrayList<>();
        /** Ventes par article (libellé) : [quantité, recette en centimes]. */
        Map<String, long[]> totals = new LinkedHashMap<>();
    }

    static final class Sale {
        long t;
        int faction;
        String npc = "", buyer = "", article = "";
        int qty;
        long amount;
    }

    static final class State {
        Map<String, Npc> npcs = new LinkedHashMap<>();
        /** Caisse de chaque faction principale (centimes). */
        Map<Integer, Long> caisse = new HashMap<>();
        /** Recette par jour (jour depuis 1970 → centimes), par faction principale. */
        Map<Integer, Map<Long, Long>> days = new HashMap<>();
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
                State s = GSON.fromJson(tag.getString("Ressources"), State.class);
                if (s != null) {
                    if (s.npcs == null) s.npcs = new LinkedHashMap<>();
                    if (s.caisse == null) s.caisse = new HashMap<>();
                    if (s.days == null) s.days = new HashMap<>();
                    if (s.sales == null) s.sales = new ArrayList<>();
                    d.state = s;
                }
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : ressources des factions illisibles", e);
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Ressources", GSON.toJson(state));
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

    /** Met à jour la copie du PNJ (nom, place, articles, stock), ou l'oublie s'il n'a plus de faction. */
    public static void touch(MerchantNpc npc) {
        Data d = data(npc);
        if (d == null) return;
        StationConfig c = npc.config();
        String id = npc.getStringUUID();
        if (c.faction == 0 || Factions.byId(c.faction) == null) {
            if (d.state.npcs.remove(id) != null) d.setDirty();
            return;
        }
        Npc n = d.state.npcs.computeIfAbsent(id, k -> new Npc());
        n.faction = c.faction;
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

    /** Vente faite par un PNJ de faction : statistiques, journal, et l'argent va dans la caisse. */
    public static void sold(MerchantNpc npc, StationRecipe r, int qty, long amount, ServerPlayer buyer) {
        Data d = data(npc);
        if (d == null || qty <= 0) return;
        StationConfig c = npc.config();
        Faction root = Factions.root(Factions.byId(c.faction));
        if (root == null) return;
        touch(npc);
        Npc n = d.state.npcs.get(npc.getStringUUID());
        String label = label(r);
        if (n != null) {
            long[] t = n.totals.computeIfAbsent(label, k -> new long[2]);
            t[0] += qty;
            t[1] += amount;
        }
        if (amount > 0) {
            d.state.caisse.merge(root.id, amount, (a, b) -> Math.min(Money.MAX, a + b));
            d.state.days.computeIfAbsent(root.id, k -> new HashMap<>()).merge(LocalDate.now().toEpochDay(), amount, Long::sum);
        } else {
            d.state.days.computeIfAbsent(root.id, k -> new HashMap<>()).putIfAbsent(LocalDate.now().toEpochDay(), 0L);
        }
        Sale s = new Sale();
        s.t = System.currentTimeMillis();
        s.faction = root.id;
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

    /**
     * Maj + clic droit sur un PNJ de faction avec un item en main : un membre de la faction remet en stock
     * l'article qui donne cet item. Les items sont pris dans son inventaire (sauf en créatif).
     * @return vrai si le clic a été utilisé
     */
    public static boolean restock(ServerPlayer player, MerchantNpc npc) {
        StationConfig c = npc.config();
        ItemStack held = player.getMainHandItem();
        if (c.faction == 0 || held.isEmpty()) return false;
        Faction f = Factions.byId(c.faction);
        boolean admin = player.hasPermissions(2) || Factions.canAdmin(player);
        if (f == null || !admin && !Factions.member(f, player.getStringUUID())) {
            player.displayClientMessage(Component.literal("Seuls les membres de " + (f == null ? "la faction" : f.name) + " peuvent le réapprovisionner."), true);
            return true;
        }
        StationRecipe target = null;
        for (StationRecipe r : c.recipes) {
            if (r.isUsable() && StationRecipe.same(r.outputs.get(0), held)) {
                target = r;
                break;
            }
        }
        if (target == null) {
            player.displayClientMessage(Component.literal(c.name + " ne vend pas cet item."), true);
            return true;
        }
        boolean free = player.getAbilities().instabuild;
        int units = 0;
        if (free) units = Math.max(1, held.getCount() / Math.max(1, target.outputs.get(0).getCount()));
        else {
            List<ItemStack> items = player.getInventory().items;
            // Autant d'articles complets que l'inventaire en contient (tous les items de l'article).
            while (units < 10000 && StationRecipe.canAfford(target.outputs, items)) {
                StationRecipe.consume(target.outputs, items);
                units++;
            }
        }
        if (units == 0) {
            player.displayClientMessage(Component.literal("Il faut " + label(target) + " pour un article."), true);
            return true;
        }
        target.stock = Math.min(1_000_000, target.stock + units);
        npc.markChanged();
        touch(npc);
        player.getInventory().setChanged();
        npc.level().playSound(null, npc.blockPosition(), SoundEvents.BUNDLE_INSERT, SoundSource.NEUTRAL, 0.8F, 1.0F);
        player.displayClientMessage(Component.literal("+" + units + " en stock : " + label(target) + " (" + target.stock + ")"), true);
        return true;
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

    static void registerPayloads(PayloadRegistrar registrar) {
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
            String me = player.getStringUUID();
            Faction main = Factions.mainFaction(me);
            if (o.has("op") && o.get("op").getAsString().equals("retirer") && main != null) {
                long want;
                try {
                    want = o.get("montant").getAsLong();
                } catch (Exception e) {
                    want = 0;
                }
                if (!Factions.has(main, me, "ressources")) msg = "Accès refusé.";
                else {
                    long have = d.state.caisse.getOrDefault(main.id, 0L);
                    want = Math.min(want, have);
                    long bank = Money.get(player, true);
                    want = Math.min(want, Money.MAX - bank);
                    if (want <= 0) msg = "La caisse est vide.";
                    else {
                        d.state.caisse.put(main.id, have - want);
                        Money.set(player, true, bank + want);
                        d.setDirty();
                        msg = Money.format(want) + " versés sur ton compte en banque.";
                    }
                }
            }
            send(player, d.state, msg == null ? "" : msg);
        });
    }

    private static void send(ServerPlayer player, State s, String msg) {
        String me = player.getStringUUID();
        JsonObject o = new JsonObject();
        Faction main = Factions.mainFaction(me);
        if (main == null) {
            o.addProperty("faction", "");
            PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
            return;
        }
        o.addProperty("faction", main.name);
        o.addProperty("color", main.color);
        o.addProperty("emblem", main.emblem);
        boolean see = Factions.has(main, me, "ressources.voir") || Factions.has(main, me, "ressources");
        o.addProperty("voir", see);
        o.addProperty("retirer", Factions.has(main, me, "ressources"));
        if (!see) {
            PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
            return;
        }
        Set<Integer> ids = new HashSet<>();
        ids.add(main.id);
        for (Faction sub : Factions.state.children(main.id)) ids.add(sub.id);
        o.addProperty("caisse", s.caisse.getOrDefault(main.id, 0L));
        o.addProperty("stock", true);
        // 7 derniers jours (du plus ancien à aujourd'hui).
        Map<Long, Long> days = s.days.getOrDefault(main.id, Map.of());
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
            if (!ids.contains(n.faction)) continue;
            Faction f = Factions.byId(n.faction);
            JsonObject v = new JsonObject();
            v.addProperty("nom", n.name);
            v.addProperty("groupe", f == null ? "" : f.name);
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
            if (x.faction != main.id) continue;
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
