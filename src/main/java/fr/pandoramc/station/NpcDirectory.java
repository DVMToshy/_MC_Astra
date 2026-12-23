package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Annuaire de tous les PNJ posés sur le serveur (menu F6 › Systèmes › PNJ) : nom, dimension, coordonnées, faction et
 * type, gardés dans la sauvegarde du monde pour que la liste montre aussi les PNJ des endroits déchargés.
 * Chaque PNJ s'y inscrit quand il est chargé (et se met à jour s'il change de nom, de place ou de faction) ;
 * il en sort quand il est retiré pour de bon. Les administrateurs peuvent s'y téléporter.
 */
public final class NpcDirectory {
    /** Une ligne de la liste envoyée au client. */
    public record Row(String id, String name, String type, String faction, int color, String dim, int x, int y, int z,
                      boolean dead, boolean missing) {}

    /** Côté client : dernière liste reçue, et ce qu'il faut rafraîchir quand elle arrive. */
    public static List<Row> clientRows = List.of();
    public static Runnable listener = () -> {};

    private NpcDirectory() {}

    private static final class Entry {
        String name = "", type = "merchant", base = "", dim = "minecraft:overworld";
        int x, y, z;
        float yaw;
        boolean dead;

        boolean same(Entry o) {
            return name.equals(o.name) && type.equals(o.type) && base.equals(o.base) && dim.equals(o.dim)
                    && x == o.x && y == o.y && z == o.z && dead == o.dead && Math.abs(yaw - o.yaw) < 1F;
        }
    }

    static final class Data extends SavedData {
        final Map<UUID, Entry> npcs = new LinkedHashMap<>();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_pnj");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            ListTag list = tag.getList("Pnj", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                if (!t.hasUUID("Id")) continue;
                Entry e = new Entry();
                e.name = t.getString("Nom");
                e.type = t.getString("Type");
                e.base = t.getString("Base");
                e.dim = t.getString("Dim");
                e.x = t.getInt("X");
                e.y = t.getInt("Y");
                e.z = t.getInt("Z");
                e.yaw = t.getFloat("Yaw");
                e.dead = t.getBoolean("Mort");
                data.npcs.put(t.getUUID("Id"), e);
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (var en : npcs.entrySet()) {
                Entry e = en.getValue();
                CompoundTag t = new CompoundTag();
                t.putUUID("Id", en.getKey());
                t.putString("Nom", e.name);
                t.putString("Type", e.type);
                t.putString("Base", e.base);
                t.putString("Dim", e.dim);
                t.putInt("X", e.x);
                t.putInt("Y", e.y);
                t.putInt("Z", e.z);
                t.putFloat("Yaw", e.yaw);
                t.putBoolean("Mort", e.dead);
                list.add(t);
            }
            tag.put("Pnj", list);
            return tag;
        }
    }

    /** Le PNJ est là (appelé régulièrement par le PNJ lui-même) : on note son nom, sa place et sa faction. */
    static void seen(MerchantNpc npc, boolean dead) {
        seen(npc, npc.config().name == null ? "" : npc.config().name, npc.syncType(), npc.config().base, dead);
    }

    /** Pareil pour un autre PNJ (ex. bandit : type « bandit », sans faction). */
    public static void seen(net.minecraft.world.entity.LivingEntity npc, String type, String base, boolean dead) {
        seen(npc, npc.hasCustomName() ? npc.getCustomName().getString() : "", type, base, dead);
    }

    private static void seen(net.minecraft.world.entity.LivingEntity npc, String name, String type, String base, boolean dead) {
        MinecraftServer server = npc.getServer();
        if (server == null) return;
        Entry e = new Entry();
        e.name = name;
        e.type = type;
        e.base = base == null ? "" : base;
        e.dim = npc.level().dimension().location().toString();
        BlockPos p = npc.blockPosition();
        if (npc instanceof fr.pandoramc.mob.Bandit b && dead && b.home() != null) p = b.home();
        e.x = p.getX();
        e.y = p.getY();
        e.z = p.getZ();
        e.yaw = npc.getYRot();
        e.dead = dead;
        Data data = Data.get(server);
        Entry old = data.npcs.get(npc.getUUID());
        if (old != null && old.same(e)) return;
        data.npcs.put(npc.getUUID(), e);
        data.setDirty();
    }

    /** Retiré pour de bon : il sort de la liste. */
    public static void forget(Entity npc) {
        MinecraftServer server = npc.getServer();
        if (server == null) return;
        Data data = Data.get(server);
        if (data.npcs.remove(npc.getUUID()) != null) data.setDirty();
    }

    private static String typeLabel(String type) {
        return switch (type) {
            case "merchant" -> "Marchand";
            case "bandit" -> "Bandit";
            default -> type.isEmpty() ? "PNJ" : Character.toUpperCase(type.charAt(0)) + type.substring(1);
        };
    }

    private static String dimLabel(String dim) {
        return switch (dim) {
            case "minecraft:overworld" -> "Monde";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> dim.contains(":") ? dim.substring(dim.indexOf(':') + 1) : dim;
        };
    }

    private static List<Row> rows(MinecraftServer server) {
        List<String> factions = fr.pandoramc.generateur.Bases.factions(server);
        List<Row> rows = new ArrayList<>();
        for (var en : Data.get(server).npcs.entrySet()) {
            Entry e = en.getValue();
            boolean inFaction = !e.base.isEmpty() && factions.contains(e.base);
            String faction = inFaction ? fr.pandoramc.generateur.Bases.name(server, e.base) : "";
            int color = inFaction ? fr.pandoramc.generateur.Bases.color(server, e.base) & 0xFFFFFF : 0;
            String shown = !e.name.isBlank() ? e.name : e.type.equals("bandit") ? "Bandit" : "Sans nom";
            rows.add(new Row(en.getKey().toString(), shown, typeLabel(e.type), faction, color,
                    dimLabel(e.dim), e.x, e.y, e.z, e.dead, missing(server, en.getKey(), e)));
        }
        // Rangés par faction (les PNJ sans faction à la fin), puis par nom.
        rows.sort(java.util.Comparator.comparing((Row r) -> r.faction().isEmpty())
                .thenComparing(Row::faction, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Row::name, String.CASE_INSENSITIVE_ORDER));
        return rows;
    }

    // --- Réseau ------------------------------------------------------------------------

    /** Client → serveur : demande la liste. */
    public record RequestPayload() implements CustomPacketPayload {
        public static final Type<RequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "pnj_liste_demande"));
        public static final StreamCodec<FriendlyByteBuf, RequestPayload> STREAM_CODEC = StreamCodec.unit(new RequestPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : la liste des PNJ posés. */
    public record ListPayload(List<Row> rows) implements CustomPacketPayload {
        public static final Type<ListPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "pnj_liste"));
        public static final StreamCodec<FriendlyByteBuf, ListPayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
            buf.writeVarInt(p.rows().size());
            for (Row r : p.rows()) {
                buf.writeUtf(r.id(), 64);
                buf.writeUtf(r.name(), 256);
                buf.writeUtf(r.type(), 64);
                buf.writeUtf(r.faction(), 256);
                buf.writeInt(r.color());
                buf.writeUtf(r.dim(), 256);
                buf.writeVarInt(r.x());
                buf.writeVarInt(r.y());
                buf.writeVarInt(r.z());
                buf.writeBoolean(r.dead());
                buf.writeBoolean(r.missing());
            }
        }, buf -> {
            int n = Math.min(buf.readVarInt(), 100000);
            List<Row> rows = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                rows.add(new Row(buf.readUtf(64), buf.readUtf(256), buf.readUtf(64), buf.readUtf(256), buf.readInt(), buf.readUtf(256),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean()));
            }
            return new ListPayload(rows);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur veut se téléporter à ce PNJ. */
    public record TeleportPayload(String id) implements CustomPacketPayload {
        public static final Type<TeleportPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "pnj_teleporter"));
        public static final StreamCodec<FriendlyByteBuf, TeleportPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeUtf(p.id(), 64), buf -> new TeleportPayload(buf.readUtf(64)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un PNJ absent de la map est recréé à sa place ({@link #RECREATE}) ou retiré de la liste ({@link #FORGET}). */
    public record ActionPayload(String id, int action) implements CustomPacketPayload {
        public static final int RECREATE = 0, FORGET = 1;
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "pnj_absent"));
        public static final StreamCodec<FriendlyByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.id(), 64);
                    buf.writeVarInt(p.action());
                }, buf -> new ActionPayload(buf.readUtf(64), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur ouvre le menu de ce PNJ depuis la liste (même s'il est loin). */
    public record OpenPayload(String id) implements CustomPacketPayload {
        public static final Type<OpenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "pnj_ouvrir"));
        public static final StreamCodec<FriendlyByteBuf, OpenPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeUtf(p.id(), 64), buf -> new OpenPayload(buf.readUtf(64)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // --- Menu d'un PNJ ouvert de loin ---------------------------------------------------

    /** Garde chargée la zone d'un PNJ dont un admin a ouvert le menu de loin (15 s, renouvelé tant qu'il sert). */
    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> TICKET =
            net.minecraft.server.level.TicketType.create("pandoramc_pnj", java.util.Comparator.comparingLong(
                    net.minecraft.world.level.ChunkPos::toLong), 300);

    /**
     * Menu ouvert (ou en train de s'ouvrir) de loin : joueur → PNJ, sa zone, jusqu'à quand attendre qu'il se charge
     * ({@code waitUntil} &gt; 0 tant qu'il n'est pas ouvert) et quand l'admin s'en est servi pour la dernière fois.
     */
    private static final class Session {
        final UUID npc;
        final ServerLevel level;
        final net.minecraft.world.level.ChunkPos chunk;
        long waitUntil, lastUse;

        Session(UUID npc, ServerLevel level, net.minecraft.world.level.ChunkPos chunk) {
            this.npc = npc;
            this.level = level;
            this.chunk = chunk;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new java.util.concurrent.ConcurrentHashMap<>();
    /** Un menu de bandit ouvert de loin reste chargé 5 minutes après la dernière action de l'admin. */
    private static final long BANDIT_IDLE = 20 * 60 * 5;

    /** Vrai si ce joueur a ouvert de loin le menu de ce PNJ (il peut le régler sans être à côté). */
    public static boolean remote(ServerPlayer player, Entity npc) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null || !s.npc.equals(npc.getUUID())) return false;
        s.lastUse = player.server.getTickCount();
        return true;
    }

    private static void openMenu(ServerPlayer player, String id) {
        if (!ItemEditsNetwork.canEdit(player)) {
            player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent ouvrir le menu des PNJ."), true);
            return;
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            return;
        }
        MinecraftServer server = player.server;
        Entry e = Data.get(server).npcs.get(uuid);
        ServerLevel level = e == null ? null : level(server, e);
        if (level == null) {
            player.displayClientMessage(Component.literal("Ce PNJ n'existe plus."), true);
            send(player);
            return;
        }
        Entity npc = level.getEntity(uuid);
        if (npc != null && !npc.isAlive()) {
            // Cadavre encore au sol : il bloquerait la réapparition, on l'enlève.
            if (npc instanceof fr.pandoramc.mob.Bandit) npc.discard();
            else if (npc instanceof MerchantNpc) npc.remove(Entity.RemovalReason.KILLED);
            npc = null;
        }
        BlockPos at = BlockPos.containing(e.x, e.y, e.z);
        boolean reviving = false;
        if (npc == null && e.dead) {
            // Mort, en attente de réapparition : il revient tout de suite pour qu'on ouvre son menu.
            BlockPos home = MerchantRespawns.reviveNow(level, uuid);
            if (home == null) home = fr.pandoramc.mob.BanditRespawns.reviveNow(level, uuid);
            if (home != null) {
                at = home;
                reviving = true;
            }
        }
        net.minecraft.world.level.ChunkPos chunk = npc != null ? npc.chunkPosition() : new net.minecraft.world.level.ChunkPos(at);
        Session s = new Session(uuid, level, chunk);
        s.lastUse = server.getTickCount();
        SESSIONS.put(player.getUUID(), s);
        level.getChunkSource().addRegionTicket(TICKET, chunk, 2, chunk);
        if (npc != null) open(player, s, npc);
        else {
            // Zone pas chargée (ou PNJ mort qui revient) : on la charge et on ouvre le menu dès qu'il est là (10 s max).
            s.waitUntil = server.getTickCount() + 200;
            player.displayClientMessage(Component.literal(reviving ? "Le PNJ réapparaît…" : "Chargement du PNJ…"), true);
        }
    }

    private static void open(ServerPlayer player, Session s, Entity npc) {
        s.waitUntil = 0;
        if (npc instanceof MerchantNpc merchant) {
            merchant.refreshStock();
            EditMenu.open(player, merchant, true);
        } else if (npc instanceof fr.pandoramc.mob.Bandit bandit) {
            fr.pandoramc.mob.BanditAdmin.open(player, bandit);
        } else {
            SESSIONS.remove(player.getUUID());
            player.displayClientMessage(Component.literal("Ce PNJ n'a pas de menu."), true);
        }
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (SESSIONS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        for (var it = SESSIONS.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Session s = en.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(en.getKey());
            if (player == null) {
                it.remove();
                continue;
            }
            Entity npc = s.level.getEntity(s.npc);
            if (npc != null && !npc.isAlive()) {
                // Cadavre chargé avec sa zone : on l'enlève pour qu'il puisse réapparaître.
                if (s.waitUntil > 0 && npc instanceof fr.pandoramc.mob.Bandit) npc.discard();
                else if (s.waitUntil > 0 && npc instanceof MerchantNpc) {
                    npc.remove(Entity.RemovalReason.KILLED);
                    MerchantRespawns.reviveNow(s.level, s.npc);
                }
                npc = null;
            }
            if (s.waitUntil > 0) {
                if (npc != null) open(player, s, npc);
                else if (now > s.waitUntil) {
                    it.remove();
                    player.displayClientMessage(Component.literal("Le PNJ n'est pas là pour l'instant, réessaie dans un moment."), true);
                }
                continue;
            }
            if (now % 100 != 0) continue;
            boolean inUse = player.containerMenu instanceof EditMenu menu && menu.remote() && npc != null && menu.host() == npc
                    || npc instanceof fr.pandoramc.mob.Bandit && now - s.lastUse < BANDIT_IDLE;
            if (!inUse || npc == null || !npc.isAlive()) it.remove();
            else s.level.getChunkSource().addRegionTicket(TICKET, s.chunk, 2, s.chunk);
        }
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        SESSIONS.clear();
    }

    static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(OpenPayload.TYPE, OpenPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) openMenu(player, p.id());
        }));
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) absent(player, p.id(), p.action());
        }));
        registrar.playToServer(RequestPayload.TYPE, RequestPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) send(player);
        }));
        registrar.playToClient(ListPayload.TYPE, ListPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            clientRows = List.copyOf(p.rows());
            listener.run();
        }));
        registrar.playToServer(TeleportPayload.TYPE, TeleportPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) teleport(player, p.id());
        }));
    }

    private static void send(ServerPlayer player) {
        if (!ItemEditsNetwork.canEdit(player)) {
            player.displayClientMessage(Component.literal("Seuls les administrateurs voient la liste des PNJ."), true);
            return;
        }
        PacketDistributor.sendToPlayer(player, new ListPayload(rows(player.server)));
    }

    private static ServerLevel level(MinecraftServer server, Entry e) {
        ResourceLocation dim = ResourceLocation.tryParse(e.dim);
        return dim == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
    }

    /**
     * Le PNJ n'est plus sur la map : sa place est chargée mais il n'y est pas (et il n'attend pas de réapparaître).
     * Arrive si sa sauvegarde a été perdue (ex. bug de la v0.1.245 où les marchands ne pouvaient plus être chargés).
     */
    private static boolean missing(MinecraftServer server, UUID uuid, Entry e) {
        if (e.dead) return false;
        ServerLevel level = level(server, e);
        if (level == null) return true;
        BlockPos pos = new BlockPos(e.x, e.y, e.z);
        return level.isPositionEntityTicking(pos) && level.getEntity(uuid) == null;
    }

    /** Recrée un PNJ absent à sa place (nom, orientation, faction ; articles et tenue à refaire), ou l'oublie. */
    private static void absent(ServerPlayer player, String id, int action) {
        if (!ItemEditsNetwork.canEdit(player)) return;
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            return;
        }
        MinecraftServer server = player.server;
        Data data = Data.get(server);
        Entry e = data.npcs.get(uuid);
        if (e == null) {
            send(player);
            return;
        }
        if (action == ActionPayload.FORGET) {
            data.npcs.remove(uuid);
            data.setDirty();
            player.displayClientMessage(Component.literal("« " + (e.name.isBlank() ? "Sans nom" : e.name) + " » retiré de la liste."), true);
            send(player);
            return;
        }
        if (action != ActionPayload.RECREATE) return;
        ServerLevel level = level(server, e);
        if (level == null || !missing(server, uuid, e)) {
            player.displayClientMessage(Component.literal(level == null ? "La dimension de ce PNJ n'existe pas."
                    : "Ce PNJ est déjà là, ou sa zone n'est pas chargée (téléporte-toi d'abord)."), true);
            send(player);
            return;
        }
        if (e.type.equals("bandit")) {
            fr.pandoramc.mob.Bandit bandit = fr.pandoramc.mob.Mobs.BANDIT.get().create(level);
            if (bandit == null) return;
            bandit.setUUID(uuid);
            bandit.moveTo(e.x + 0.5, e.y, e.z + 0.5, e.yaw, 0F);
            bandit.equipRandom();
            bandit.setHome(new BlockPos(e.x, e.y, e.z));
            boolean ok = level.addFreshEntity(bandit);
            player.displayClientMessage(Component.literal(ok ? "Bandit recréé à sa place (équipement à refaire)." : "Impossible de recréer ce bandit ici."), true);
            send(player);
            return;
        }
        Entity created = StationRegistry.MERCHANT.get().create(level);
        if (!(created instanceof MerchantNpc npc)) return;
        npc.setUUID(uuid);
        npc.moveTo(e.x + 0.5, e.y, e.z + 0.5, e.yaw, 0F);
        npc.setYHeadRot(e.yaw);
        npc.setYBodyRot(e.yaw);
        if (!e.name.isBlank()) npc.rename(e.name);
        if (!e.base.isEmpty() && fr.pandoramc.generateur.Bases.factions(server).contains(e.base)) {
            npc.config().base = e.base;
            npc.config().baseName = fr.pandoramc.generateur.Bases.name(server, e.base);
        }
        if (level.addFreshEntity(npc)) {
            seen(npc, false);
            player.displayClientMessage(Component.literal("« " + (e.name.isBlank() ? "Sans nom" : e.name) + " » recréé à sa place."), true);
        } else {
            player.displayClientMessage(Component.literal("Impossible de recréer ce PNJ ici."), true);
        }
        send(player);
    }

    private static void teleport(ServerPlayer player, String id) {
        if (!ItemEditsNetwork.canEdit(player)) {
            player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent se téléporter aux PNJ."), true);
            return;
        }
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            return;
        }
        MinecraftServer server = player.server;
        Entry e = Data.get(server).npcs.get(uuid);
        if (e == null) {
            player.displayClientMessage(Component.literal("Ce PNJ n'existe plus."), true);
            send(player);
            return;
        }
        ResourceLocation dim = ResourceLocation.tryParse(e.dim);
        ServerLevel level = dim == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (level == null) {
            player.displayClientMessage(Component.literal("La dimension de ce PNJ n'existe pas."), true);
            return;
        }
        // PNJ chargé : on prend sa vraie place ; sinon celle notée dans l'annuaire.
        double x = e.x + 0.5, y = e.y, z = e.z + 0.5;
        float yaw = e.yaw;
        Entity npc = level.getEntity(uuid);
        if (npc != null) {
            x = npc.getX();
            y = npc.getY();
            z = npc.getZ();
            yaw = npc.getYRot();
        }
        // On arrive face à lui, à deux blocs devant.
        double fx = -Mth.sin(yaw * Mth.DEG_TO_RAD), fz = Mth.cos(yaw * Mth.DEG_TO_RAD);
        double tx = x + fx * 2, tz = z + fz * 2;
        BlockPos at = BlockPos.containing(tx, y, tz);
        boolean free = level.isLoaded(at) && level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
        if (!free) {
            tx = x;
            tz = z;
        }
        player.teleportTo(level, tx, y, tz, Mth.wrapDegrees(yaw + 180F), 0F);
        player.displayClientMessage(Component.literal("Téléporté à « " + (e.name.isBlank() ? "Sans nom" : e.name) + " »."), true);
    }

}
