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
        /** Items demandés en troc (« 2 × Terre »), vide sans troc. */
        String troc = "";
    }

    static final class Npc {
        String base = "";
        String name = "", dim = "";
        int x, y, z;
        List<Art> articles = new ArrayList<>();
        /** Ventes par article (libellé) : [quantité, recette en centimes, dont trocs]. */
        Map<String, long[]> totals = new LinkedHashMap<>();
    }

    static final class Sale {
        long t;
        String base = "";
        String npc = "", buyer = "", article = "";
        int qty;
        long amount;
        /** Payé en troc : ce que l'acheteur a donné. */
        boolean troc;
        String recu = "";
    }

    static final class State {
        Map<String, Npc> npcs = new LinkedHashMap<>();
        /** Caisse de chaque base (centimes). */
        Map<String, Long> caisse = new HashMap<>();
        /** Recette par jour (jour depuis 1970 → centimes), par base. */
        Map<String, Map<Long, Long>> days = new HashMap<>();
        List<Sale> sales = new ArrayList<>();
        /** Trocs : items reçus (base → libellé → quantité) et nombre de trocs par jour (base → jour → nombre). */
        Map<String, Map<String, Long>> recus = new HashMap<>();
        Map<String, Map<Long, Long>> trocDays = new HashMap<>();
        /** Attaques subies par les PNJ marchands (les plus anciennes d'abord). */
        List<Incident> incidents = new ArrayList<>();
    }

    /** Une attaque contre un PNJ marchand : les coups d'un même agresseur à moins d'une minute d'écart sont regroupés. */
    static final class Incident {
        long t, fin;
        String base = "", npcId = "", npc = "";
        int x, y, z;
        /** Jour en jeu (1 = premier jour du monde). */
        int jour;
        /** Nom affiché de l'agresseur, sa clé (uuid) et son genre : joueur, monstre, creature. */
        String who = "", whoId = "", kind = "", arme = "";
        int coups;
        float degats;
        boolean tue;
    }

    private static final Gson GSON = new Gson();

    /** Faction supprimée : on oublie ses statistiques. */
    static void forget(MinecraftServer server, String key) {
        Data d = Data.get(server);
        d.state.caisse.remove(key);
        d.state.days.remove(key);
        d.state.recus.remove(key);
        d.state.trocDays.remove(key);
        d.setDirty();
    }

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
                    if (s.recus == null) s.recus = new HashMap<>();
                    if (s.trocDays == null) s.trocDays = new HashMap<>();
                    if (s.incidents == null) s.incidents = new ArrayList<>();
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
        Npc n = d.state.npcs.computeIfAbsent(id, k -> new Npc());
        n.base = c.base;
        n.name = c.name;
        n.dim = npc.level().dimension().location().toString();
        n.x = npc.getBlockX();
        n.y = npc.getBlockY();
        n.z = npc.getBlockZ();
        n.articles = new ArrayList<>();
        for (StationRecipe r : npc.shopConfig().recipes) {
            if (!r.isUsable()) continue;
            Art a = new Art();
            a.label = label(r);
            a.price = r.price;
            a.stock = r.stock;
            a.troc = r.hasTroc() ? items(r.inputs) : "";
            n.articles.add(a);
        }
        d.setDirty();
    }

    /** PNJ retiré pour de bon : on l'oublie (ses ventes restent dans le journal et les totaux par jour). */
    public static void forget(MerchantNpc npc) {
        Data d = data(npc);
        if (d != null && d.state.npcs.remove(npc.getStringUUID()) != null) d.setDirty();
    }

    /** Vente faite par un PNJ de base : statistiques et journal (l'argent est dans le coffre de vente du PNJ). */
    public static void sold(MerchantNpc npc, StationRecipe r, int qty, long amount, ServerPlayer buyer, boolean troc) {
        Data d = data(npc);
        if (d == null || qty <= 0) return;
        StationConfig c = npc.config();
        String root = c.base;
        if (root.isEmpty()) return;
        touch(npc);
        Npc n = d.state.npcs.get(npc.getStringUUID());
        String label = label(r);
        if (n != null) {
            long[] t = totals(n, label);
            t[0] += qty;
            t[1] += amount;
            if (troc) t[2] += qty;
        }
        String recu = "";
        if (troc) {
            // Troc : pas d'argent, mais on compte les items reçus et le nombre de trocs du jour.
            Map<String, Long> got = d.state.recus.computeIfAbsent(root, k -> new HashMap<>());
            for (ItemStack in : r.inputs) {
                if (in.isEmpty()) continue;
                got.merge(in.getHoverName().getString(), (long) in.getCount() * qty, Long::sum);
            }
            d.state.trocDays.computeIfAbsent(root, k -> new HashMap<>()).merge(LocalDate.now().toEpochDay(), (long) qty, Long::sum);
            recu = items(r.inputs);
        }
        if (amount > 0) {
            // L'argent va dans le coffre de vente du PNJ (voir TradeMenu) ; ici on ne garde que les statistiques.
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
        s.troc = troc;
        s.recu = recu;
        d.state.sales.add(s);
        while (d.state.sales.size() > MAX_SALES) d.state.sales.remove(0);
        // On ne garde que les 60 derniers jours.
        long old = LocalDate.now().toEpochDay() - 60;
        for (Map<Long, Long> m : d.state.days.values()) m.keySet().removeIf(day -> day < old);
        for (Map<Long, Long> m : d.state.trocDays.values()) m.keySet().removeIf(day -> day < old);
        d.setDirty();
    }

    public static final int MAX_INCIDENTS = 200;
    /** Coups du même agresseur regroupés en un seul incident s'ils sont à moins de 60 s d'écart. */
    private static final long MERGE_MS = 60_000L;

    /**
     * Un PNJ de faction a été attaqué (appelé depuis {@link MerchantNpc#hurt}) : on note qui, quand et où, pour l'onglet
     * Incidents de l'appli Gestion. Seules les attaques d'un être vivant (joueur, monstre, animal) comptent, même si le PNJ
     * est immortel et ne perd rien.
     */
    public static void attacked(MerchantNpc npc, net.minecraft.world.damagesource.DamageSource source, float lost, boolean killed) {
        if (!(source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker) || attacker == npc) return;
        Data d = data(npc);
        if (d == null) return;
        String root = npc.config().base;
        if (root.isEmpty()) return;
        long now = System.currentTimeMillis();
        String npcId = npc.getStringUUID(), whoId = attacker.getStringUUID();
        Incident inc = null;
        for (int i = d.state.incidents.size() - 1; i >= 0; i--) {
            Incident x = d.state.incidents.get(i);
            if (now - x.fin > MERGE_MS) break;
            if (x.npcId.equals(npcId) && x.whoId.equals(whoId) && !x.tue) {
                inc = x;
                break;
            }
        }
        if (inc == null) {
            inc = new Incident();
            inc.t = now;
            inc.base = root;
            inc.npcId = npcId;
            inc.whoId = whoId;
            inc.jour = (int) (npc.level().getDayTime() / 24000L) + 1;
            if (attacker instanceof ServerPlayer p) {
                String rp = fr.pandoramc.station.LedgerRoutine.rpName(p), mc = p.getGameProfile().getName();
                inc.who = rp.equals(mc) ? mc : rp + " (" + mc + ")";
                inc.kind = "joueur";
            } else {
                String type = attacker.getType().getDescription().getString();
                inc.who = attacker.hasCustomName() ? attacker.getCustomName().getString() + " (" + type + ")" : type;
                inc.kind = attacker instanceof net.minecraft.world.entity.monster.Enemy ? "monstre" : "creature";
            }
            d.state.incidents.add(inc);
            while (d.state.incidents.size() > MAX_INCIDENTS) d.state.incidents.remove(0);
        }
        inc.fin = now;
        inc.npc = npc.config().name;
        inc.x = npc.getBlockX();
        inc.y = npc.getBlockY();
        inc.z = npc.getBlockZ();
        inc.arme = weapon(attacker, source);
        inc.coups++;
        inc.degats += Math.max(0, lost);
        if (killed) inc.tue = true;
        d.setDirty();
    }

    /**
     * Avec quoi : l'item en main (pistolet, arc, couteau…), même pour un tir, car le projectile (balle TaCZ, flèche) n'a
     * souvent pas de nom traduit. Sans rien en main, le nom du projectile s'il en a un.
     */
    private static String weapon(net.minecraft.world.entity.LivingEntity attacker, net.minecraft.world.damagesource.DamageSource source) {
        ItemStack hand = attacker.getMainHandItem();
        if (!hand.isEmpty()) return hand.getHoverName().getString();
        net.minecraft.world.entity.Entity direct = source.getDirectEntity();
        if (direct != null && direct != attacker) return readable(direct.getType().getDescription().getString(),
                direct.getType().builtInRegistryHolder().key().location().getPath());
        return "";
    }

    /** Un nom non traduit (« entity.tacz.bullet ») devient « Arme à feu » ou « Projectile ». */
    static String readable(String name, String id) {
        if (name == null || name.isEmpty()) return "";
        if (!name.contains(" ") && name.matches("[a-z0-9_]+(\\.[a-z0-9_]+)+")) {
            String low = (id + " " + name).toLowerCase(java.util.Locale.ROOT);
            return low.contains("bullet") || low.contains("balle") || low.contains("shot") ? "Arme à feu" : "Projectile";
        }
        return name;
    }

    /** Totaux d'un article (anciens enregistrements à 2 cases agrandis). */
    private static long[] totals(Npc n, String label) {
        long[] t = n.totals.get(label);
        if (t == null || t.length < 3) {
            long[] bigger = new long[3];
            if (t != null) System.arraycopy(t, 0, bigger, 0, t.length);
            t = bigger;
            n.totals.put(label, t);
        }
        return t;
    }

    /** « 3 × Fer, 1 × Pain » */
    private static String items(List<ItemStack> stacks) {
        StringBuilder b = new StringBuilder();
        for (ItemStack in : stacks) {
            if (in.isEmpty()) continue;
            if (b.length() > 0) b.append(", ");
            b.append(in.getCount()).append(" × ").append(in.getHoverName().getString());
        }
        return b.toString();
    }

    /** Peut ouvrir la réserve de ce PNJ : membre de sa base (s'est connecté à un de ses terminaux), ou admin. */
    public static boolean mayStock(ServerPlayer player, MerchantNpc npc) {
        String base = npc.config().base;
        if (base.isEmpty()) return false;
        if (fr.pandoramc.staff.Staff.isOp(player) || fr.pandoramc.staff.Staff.shown(player) == fr.pandoramc.staff.Grade.ADMINISTRATEUR
                || Comptes.hasByPlayer(player.server, base, player.getStringUUID(), "reserve")) return true;
        player.displayClientMessage(Component.literal("Réserve réservée aux membres (droit « réserve ») de " + Bases.name(player.server, base) + "."), true);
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
            if (op.equals("retirer") && !base.isEmpty() && !Comptes.has(player, payload.pos(), "caisse")) {
                msg = "Accès refusé : ton grade ne peut pas retirer l'argent de la caisse.";
            } else if (op.equals("retirer") && !base.isEmpty()) {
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
            Carburant.describe(player.server, Bases.key(level, gen), g);
        }
        o.add("generateur", g);
        String main = gen == null ? "" : Bases.key(level, gen);
        o.addProperty("faction", main.isEmpty() ? "" : Bases.name(player.server, main));
        if (main.isEmpty()) {
            PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
            return;
        }
        o.addProperty("membres", Bases.memberCount(player.server, main));
        o.addProperty("color", Bases.color(player.server, main));
        o.addProperty("emblem", "\u26A1");
        boolean voir = Comptes.has(player, pos, "gestion");
        o.addProperty("voir", voir);
        o.addProperty("retirer", Comptes.has(player, pos, "caisse"));
        if (!voir) {
            PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
            return;
        }
        o.addProperty("caisse", s.caisse.getOrDefault(main, 0L));
        o.addProperty("stock", true);
        // 7 derniers jours (du plus ancien à aujourd'hui).
        Map<Long, Long> days = s.days.getOrDefault(main, Map.of());
        Map<Long, Long> trocs = s.trocDays.getOrDefault(main, Map.of());
        long today = LocalDate.now().toEpochDay();
        JsonArray week = new JsonArray();
        for (long day = today - DAYS + 1; day <= today; day++) {
            JsonObject v = new JsonObject();
            v.addProperty("jour", LocalDate.ofEpochDay(day).getDayOfWeek().getValue());
            v.addProperty("montant", days.getOrDefault(day, 0L));
            v.addProperty("trocs", trocs.getOrDefault(day, 0L));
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
                av.addProperty("demande", a.troc == null ? "" : a.troc);
                long[] t = n.totals.getOrDefault(a.label, new long[3]);
                av.addProperty("vendus", t[0]);
                av.addProperty("recette", t[1]);
                av.addProperty("trocs", t.length > 2 ? t[2] : 0);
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
            v.addProperty("troc", x.troc);
            v.addProperty("recu", x.recu == null ? "" : x.recu);
            sales.add(v);
        }
        o.add("ventes", sales);
        // Items reçus en troc (les plus nombreux d'abord).
        List<Map.Entry<String, Long>> got = new ArrayList<>(s.recus.getOrDefault(main, Map.of()).entrySet());
        got.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        JsonArray recus = new JsonArray();
        for (int i = 0; i < Math.min(40, got.size()); i++) {
            JsonObject v = new JsonObject();
            v.addProperty("nom", got.get(i).getKey());
            v.addProperty("qte", got.get(i).getValue());
            recus.add(v);
        }
        o.add("recus", recus);
        // Incidents : attaques contre les PNJ de la faction (les plus récentes d'abord).
        JsonArray incidents = new JsonArray();
        for (int i = s.incidents.size() - 1; i >= 0 && incidents.size() < MAX_INCIDENTS; i--) {
            Incident x = s.incidents.get(i);
            if (!main.equals(x.base)) continue;
            JsonObject v = new JsonObject();
            v.addProperty("t", x.t);
            v.addProperty("fin", x.fin);
            v.addProperty("jour", x.jour);
            v.addProperty("pnj", x.npc);
            v.addProperty("pnjId", x.npcId == null ? "" : x.npcId);
            v.addProperty("pos", x.x + " " + x.y + " " + x.z);
            v.addProperty("qui", x.who);
            v.addProperty("genre", x.kind);
            v.addProperty("arme", x.arme == null ? "" : readable(x.arme, ""));
            v.addProperty("coups", x.coups);
            v.addProperty("degats", Math.round(x.degats * 10) / 10.0);
            v.addProperty("tue", x.tue);
            incidents.add(v);
        }
        o.add("incidents", incidents);
        PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
    }
}
