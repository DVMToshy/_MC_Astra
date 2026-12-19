package fr.pandoramc.faction;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.faction.FactionModel.Faction;
import fr.pandoramc.faction.FactionModel.Member;
import fr.pandoramc.faction.FactionModel.Territory;
import fr.pandoramc.faction.FactionModel.Title;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Échanges du système de factions. Chaque demande d'un client est revérifiée ici : le menu admin n'agit que pour
 * un gestionnaire ({@link Factions#canAdmin}), l'appli des terminaux seulement selon le titre du joueur.
 */
public final class FactionNetwork {
    private FactionNetwork() {}

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    /** Client → serveur : une action du menu admin (JSON avec « op »). */
    public record AdminActionPayload(String json) implements CustomPacketPayload {
        public static final Type<AdminActionPayload> TYPE = new Type<>(rl("faction_admin_action"));
        public static final StreamCodec<ByteBuf, AdminActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 14), AdminActionPayload::json, AdminActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : toutes les données pour le menu admin, et un message (vide = rien à dire). */
    public record AdminStatePayload(String json, String msg) implements CustomPacketPayload {
        public static final Type<AdminStatePayload> TYPE = new Type<>(rl("faction_admin_etat"));
        public static final StreamCodec<ByteBuf, AdminStatePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 21), AdminStatePayload::json, ByteBufCodecs.stringUtf8(512), AdminStatePayload::msg,
                AdminStatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : une action de l'appli Faction d'un terminal (position du terminal + JSON avec « op »). */
    public record PcActionPayload(BlockPos pos, String json) implements CustomPacketPayload {
        public static final Type<PcActionPayload> TYPE = new Type<>(rl("faction_pc_action"));
        public static final StreamCodec<ByteBuf, PcActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, PcActionPayload::pos, ByteBufCodecs.stringUtf8(4096), PcActionPayload::json, PcActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : ce que le joueur peut voir de sa faction sur le terminal, et un message. */
    public record PcStatePayload(String json, String msg) implements CustomPacketPayload {
        public static final Type<PcStatePayload> TYPE = new Type<>(rl("faction_pc_etat"));
        public static final StreamCodec<ByteBuf, PcStatePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), PcStatePayload::json, ByteBufCodecs.stringUtf8(512), PcStatePayload::msg,
                PcStatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(AdminActionPayload.TYPE, AdminActionPayload.STREAM_CODEC, FactionNetwork::handleAdmin);
        registrar.playToClient(AdminStatePayload.TYPE, AdminStatePayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.pandoramc.faction.client.FactionClient.admin(p.json(), p.msg())));
        Ressources.registerPayloads(registrar);
        registrar.playToServer(PcActionPayload.TYPE, PcActionPayload.STREAM_CODEC, FactionNetwork::handlePc);
        registrar.playToClient(PcStatePayload.TYPE, PcStatePayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.pandoramc.faction.client.FactionClient.pc(p.json(), p.msg())));
    }

    // --- Menu admin -------------------------------------------------------------------------------

    static void sendAdmin(ServerPlayer player, String msg) {
        JsonObject o = new JsonObject();
        o.add("state", FactionModel.GSON.toJsonTree(Factions.state));
        JsonArray online = new JsonArray();
        for (ServerPlayer p : player.server.getPlayerList().getPlayers()) {
            JsonArray e = new JsonArray();
            e.add(p.getStringUUID());
            e.add(p.getGameProfile().getName());
            online.add(e);
        }
        o.add("online", online);
        PacketDistributor.sendToPlayer(player, new AdminStatePayload(o.toString(), msg));
    }

    /** Envoie les données à jour à tous les gestionnaires connectés (pour leur menu et le délimiteur). */
    static void broadcastAdmin() {
        if (Factions.server == null) return;
        for (ServerPlayer p : Factions.server.getPlayerList().getPlayers()) if (Factions.canAdmin(p)) sendAdmin(p, "");
    }

    private static void handleAdmin(AdminActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!Factions.canAdmin(player)) {
                // Un joueur classique ne reçoit rien : même pas la liste des factions.
                PacketDistributor.sendToPlayer(player, new AdminStatePayload("", "Accès réservé aux administrateurs."));
                return;
            }
            JsonObject o;
            try {
                o = JsonParser.parseString(payload.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            String op = str(o, "op");
            String msg;
            try {
                msg = admin(player, op, o);
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : action faction « {} » refusée", op, e);
                msg = "Action impossible.";
            }
            if (!op.equals("etat")) {
                Factions.save();
                PandoraMC.LOGGER.info("PandoraMC : {} — factions : {}", player.getGameProfile().getName(), op);
                for (ServerPlayer p : player.server.getPlayerList().getPlayers()) {
                    if (p != player && Factions.canAdmin(p)) sendAdmin(p, "");
                }
            }
            sendAdmin(player, msg == null ? "" : msg);
        });
    }

    /** Applique une action du menu admin ; renvoie le message à afficher (ou null). */
    private static String admin(ServerPlayer player, String op, JsonObject o) {
        FactionModel.State s = Factions.state;
        Faction f = s.faction(integer(o, "faction", integer(o, "id", 0)));
        switch (op) {
            case "etat" -> {
                return null;
            }
            case "faction.creer" -> {
                if (s.factions.size() >= Factions.MAX_FACTIONS) return "Trop de factions.";
                int parent = integer(o, "parent", 0);
                Faction p = parent == 0 ? null : s.faction(parent);
                if (parent != 0 && (p == null || p.parent != 0)) return "Faction principale introuvable.";
                String name = Factions.clean(str(o, "nom"), Factions.MAX_NAME);
                Faction made = Factions.create(name.isEmpty() ? (p == null ? "Nouvelle faction" : "Nouvelle sous-faction") : name, parent);
                return "Créée : " + made.name;
            }
            case "faction.maj" -> {
                if (f == null) return "Faction introuvable.";
                if (o.has("nom")) {
                    String name = Factions.clean(str(o, "nom"), Factions.MAX_NAME);
                    if (!name.isEmpty()) f.name = name;
                }
                if (o.has("couleur")) f.color = integer(o, "couleur", f.color) & 0xFFFFFF;
                if (o.has("embleme")) {
                    String e = str(o, "embleme");
                    for (String allowed : FactionModel.EMBLEMS) if (allowed.equals(e)) f.emblem = e;
                }
                if (o.has("description")) f.description = Factions.clean(str(o, "description"), Factions.MAX_DESC);
                if (o.has("active")) f.active = o.get("active").getAsBoolean();
                if (o.has("parent") && f.parent != 0) {
                    Faction p = s.faction(integer(o, "parent", 0));
                    if (p != null && p.parent == 0 && p != f) {
                        f.parent = p.id;
                        // Les membres doivent appartenir à la nouvelle faction principale.
                        f.members.keySet().removeIf(uuid -> !p.members.containsKey(uuid));
                    }
                }
                return null;
            }
            case "faction.supprimer" -> {
                if (f == null) return "Faction introuvable.";
                Factions.delete(f);
                return "Supprimée : " + f.name;
            }
            case "titre.creer" -> {
                if (f == null) return "Faction introuvable.";
                if (f.titles.size() >= Factions.MAX_TITLES) return "16 titres au maximum.";
                String name = Factions.clean(str(o, "nom"), Factions.MAX_NAME);
                Title t = Factions.title(name.isEmpty() ? "Nouveau titre" : name, 0xB7BDC6, "membres.voir");
                // Un nouveau titre arrive juste au-dessus du plus bas.
                f.titles.add(Math.max(0, f.titles.size() - 1), t);
                return "Titre créé : " + t.name;
            }
            case "titre.maj" -> {
                Title t = f == null ? null : f.title(integer(o, "titre", 0));
                if (t == null) return "Titre introuvable.";
                if (o.has("nom")) {
                    String name = Factions.clean(str(o, "nom"), Factions.MAX_NAME);
                    if (!name.isEmpty()) t.name = name;
                }
                if (o.has("couleur")) t.color = integer(o, "couleur", t.color) & 0xFFFFFF;
                if (o.has("perm")) {
                    String perm = str(o, "perm");
                    boolean known = false;
                    for (String[] p : FactionModel.PERMS) known |= p[0].equals(perm);
                    if (known) {
                        t.perms.remove(perm);
                        if (o.get("valeur").getAsBoolean()) t.perms.add(perm);
                    }
                }
                if (o.has("cle") && isCat(str(o, "cle"))) {
                    JsonElement v = o.get("valeur");
                    if (v == null || v.isJsonNull()) t.monde.remove(str(o, "cle"));
                    else t.monde.put(str(o, "cle"), v.getAsBoolean());
                }
                return null;
            }
            case "titre.deplacer" -> {
                Title t = f == null ? null : f.title(integer(o, "titre", 0));
                if (t == null) return "Titre introuvable.";
                int i = f.titles.indexOf(t), j = i + integer(o, "sens", 0);
                if (j < 0 || j >= f.titles.size()) return null;
                f.titles.set(i, f.titles.get(j));
                f.titles.set(j, t);
                return null;
            }
            case "titre.supprimer" -> {
                Title t = f == null ? null : f.title(integer(o, "titre", 0));
                if (t == null) return "Titre introuvable.";
                if (f.titles.size() <= 1) return "Il faut garder au moins un titre.";
                f.titles.remove(t);
                Title lowest = f.titles.get(f.titles.size() - 1);
                for (Member m : f.members.values()) if (m.title == t.id) m.title = lowest.id;
                return "Titre supprimé : ses membres passent « " + lowest.name + " ».";
            }
            case "membre.ajouter" -> {
                if (f == null) return "Faction introuvable.";
                String[] who = Factions.lookup(str(o, "nom"));
                if (who == null) return "Joueur inconnu : il doit être déjà venu sur le serveur.";
                Faction before = s.mainOf(who[0]);
                String err = Factions.addMember(f, who[0], who[1], integer(o, "titre", 0), true);
                if (err != null) return err;
                Faction main = f.parent == 0 ? f : s.faction(f.parent);
                if (before != null && before != main) return who[1] + " a quitté " + before.name + " et rejoint " + f.name + ".";
                return who[1] + " rejoint " + f.name + ".";
            }
            case "membre.retirer" -> {
                if (f == null) return "Faction introuvable.";
                Member m = f.members.get(str(o, "uuid"));
                if (m == null) return null;
                Factions.removeMember(f, str(o, "uuid"));
                return m.name + " ne fait plus partie de " + f.name + ".";
            }
            case "membre.titre" -> {
                Member m = f == null ? null : f.members.get(str(o, "uuid"));
                Title t = f == null ? null : f.title(integer(o, "titre", 0));
                if (m == null || t == null) return null;
                m.title = t.id;
                return null;
            }
            case "regle" -> {
                if (f == null || !isCat(str(o, "cle"))) return null;
                String group = str(o, "groupe");
                if (!group.equals("membres") && !group.equals("faction") && !group.equals("visiteurs")) return null;
                f.rules(group).put(str(o, "cle"), o.get("valeur").getAsBoolean());
                return null;
            }
            case "joueur.ajouter" -> {
                if (f == null) return "Faction introuvable.";
                String[] who = Factions.lookup(str(o, "nom"));
                if (who == null) return "Joueur inconnu : il doit être déjà venu sur le serveur.";
                f.joueurs.putIfAbsent(who[0], new LinkedHashMap<>());
                f.noms.put(who[0], who[1]);
                return "Droits individuels : " + who[1];
            }
            case "joueur.regle" -> {
                if (f == null || !isCat(str(o, "cle"))) return null;
                String uuid = str(o, "uuid");
                if (Factions.uuid(uuid) == null) return null;
                Map<String, Boolean> own = f.joueurs.computeIfAbsent(uuid, k -> new LinkedHashMap<>());
                JsonElement v = o.get("valeur");
                if (v == null || v.isJsonNull()) own.remove(str(o, "cle"));
                else own.put(str(o, "cle"), v.getAsBoolean());
                if (!f.noms.containsKey(uuid)) {
                    Member m = f.members.get(uuid);
                    f.noms.put(uuid, m != null ? m.name : str(o, "nom"));
                }
                return null;
            }
            case "joueur.retirer" -> {
                if (f == null) return null;
                f.joueurs.remove(str(o, "uuid"));
                f.noms.remove(str(o, "uuid"));
                return null;
            }
            case "territoire.supprimer" -> {
                s.territories.removeIf(t -> t.id == integer(o, "territoire", -1));
                return "Territoire supprimé.";
            }
            case "territoire.renommer" -> {
                String name = Factions.clean(str(o, "nom"), Factions.MAX_NAME);
                for (Territory t : s.territories) if (t.id == integer(o, "territoire", -1) && !name.isEmpty()) t.name = name;
                return null;
            }
            case "territoire.aller" -> {
                for (Territory t : s.territories) {
                    if (t.id != integer(o, "territoire", -1)) continue;
                    var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                            ResourceLocation.parse(t.dim));
                    var level = player.server.getLevel(key);
                    if (level == null) return "Dimension introuvable.";
                    int x = (t.x1 + t.x2) / 2, z = (t.z1 + t.z2) / 2;
                    int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                    player.teleportTo(level, x + 0.5, y, z + 0.5, player.getYRot(), player.getXRot());
                    return "Téléporté au centre de « " + t.name + " ».";
                }
                return null;
            }
            case "delimiteur" -> {
                if (f == null) return "Faction introuvable.";
                ItemStack held = player.getMainHandItem();
                if (held.is(Factions.WAND.get())) {
                    held.set(Factions.WAND_FACTION.get(), f.id);
                } else {
                    ItemStack stack = new ItemStack(Factions.WAND.get());
                    stack.set(Factions.WAND_FACTION.get(), f.id);
                    if (!player.getInventory().add(stack)) player.drop(stack, false);
                }
                return "Délimiteur réglé sur " + f.name + " : clic droit sur 2 coins.";
            }
            case "sauvage" -> {
                if (!isCat(str(o, "cle"))) return null;
                s.settings.sauvage.put(str(o, "cle"), o.get("valeur").getAsBoolean());
                return null;
            }
            case "option" -> {
                boolean v = o.get("valeur").getAsBoolean();
                switch (str(o, "cle")) {
                    case "adminsLibres" -> s.settings.adminsLibres = v;
                    case "creatifLibre" -> s.settings.creatifLibre = v;
                    default -> {
                    }
                }
                return null;
            }
            case "gestionnaire.ajouter" -> {
                String[] who = Factions.lookup(str(o, "nom"));
                if (who == null) return "Joueur inconnu : il doit être déjà venu sur le serveur.";
                s.settings.gestionnaires.put(who[0], who[1]);
                ServerPlayer target = player.server.getPlayerList().getPlayerByName(who[1]);
                if (target != null) sendAdmin(target, "");
                return who[1] + " peut gérer les factions.";
            }
            case "gestionnaire.retirer" -> {
                String name = s.settings.gestionnaires.remove(str(o, "uuid"));
                return name == null ? null : name + " ne gère plus les factions.";
            }
            default -> {
                return null;
            }
        }
    }

    // --- Terminaux ------------------------------------------------------------------------------------

    private static void handlePc(PcActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            // Seulement depuis un terminal allumé, déverrouillé, à portée.
            if (!fr.pandoramc.laptop.LaptopNetwork.usingTerminal(player, payload.pos())) return;
            JsonObject o;
            try {
                o = JsonParser.parseString(payload.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            String msg;
            try {
                msg = pc(player, str(o, "op"), o);
            } catch (Exception e) {
                msg = "Opération impossible.";
            }
            if (!str(o, "op").equals("etat")) Factions.save();
            sendPc(player, msg == null ? "" : msg);
            if (!str(o, "op").equals("etat")) broadcastAdmin();
        });
    }

    private static String pc(ServerPlayer player, String op, JsonObject o) {
        FactionModel.State s = Factions.state;
        String me = player.getStringUUID();
        Faction f = s.faction(integer(o, "faction", 0));
        if (op.equals("etat")) return null;
        if (f == null || !f.active) return "Groupe introuvable.";
        switch (op) {
            case "recruter" -> {
                if (!Factions.can(f, me, "membres.ajouter")) return "Accès refusé.";
                String[] who = Factions.lookup(str(o, "nom"));
                if (who == null) return "Personne de ce nom dans les registres.";
                String err = Factions.addMember(f, who[0], who[1], 0, false);
                return err != null ? err : who[1] + " a rejoint " + f.name + ".";
            }
            case "exclure" -> {
                String target = str(o, "uuid");
                Member m = f.members.get(target);
                if (m == null) return null;
                if (!Factions.can(f, me, "membres.retirer") || Factions.rank(f, target) <= Factions.rank(f, me)) return "Accès refusé.";
                Factions.removeMember(f, target);
                return m.name + " a été exclu de " + f.name + ".";
            }
            case "titre" -> {
                String target = str(o, "uuid");
                Member m = f.members.get(target);
                Title t = f.title(integer(o, "titre", 0));
                if (m == null || t == null) return null;
                int mine = Factions.rank(f, me);
                if (!Factions.can(f, me, "membres.titres") || Factions.rank(f, target) <= mine || f.rank(t.id) <= mine) return "Accès refusé.";
                m.title = t.id;
                return m.name + " : " + t.name + ".";
            }
            case "infos" -> {
                if (!Factions.can(f, me, "infos")) return "Accès refusé.";
                f.description = Factions.clean(str(o, "description"), Factions.MAX_DESC);
                return "Description enregistrée.";
            }
            case "quitter" -> {
                if (!f.members.containsKey(me)) return null;
                Factions.removeMember(f, me);
                return "Tu as quitté " + f.name + ".";
            }
            default -> {
                return null;
            }
        }
    }

    /** Ce que le joueur voit sur le terminal : sa faction, ses sous-factions, et ce qu'il peut y faire. */
    static void sendPc(ServerPlayer player, String msg) {
        FactionModel.State s = Factions.state;
        String me = player.getStringUUID();
        JsonObject o = new JsonObject();
        Faction main = s.mainOf(me);
        if (main != null && main.active) {
            o.add("main", view(main, me));
            JsonArray subs = new JsonArray();
            for (Faction sub : s.children(main.id)) if (sub.active) subs.add(view(sub, me));
            o.add("subs", subs);
        } else {
            // Sans faction : seulement les informations publiques.
            JsonArray pub = new JsonArray();
            for (Faction f : Factions.mains()) {
                if (!f.active) continue;
                JsonObject v = new JsonObject();
                v.addProperty("name", f.name);
                v.addProperty("emblem", f.emblem);
                v.addProperty("color", f.color);
                v.addProperty("description", f.description);
                v.addProperty("count", f.members.size());
                pub.add(v);
            }
            o.add("public", pub);
        }
        PacketDistributor.sendToPlayer(player, new PcStatePayload(o.toString(), msg));
    }

    private static JsonObject view(Faction f, String me) {
        JsonObject v = new JsonObject();
        v.addProperty("id", f.id);
        v.addProperty("name", f.name);
        v.addProperty("color", f.color);
        v.addProperty("emblem", f.emblem);
        v.addProperty("description", f.description);
        v.addProperty("parent", f.parent);
        v.addProperty("count", f.members.size());
        Member mine = f.members.get(me);
        Title myTitle = mine == null ? null : f.title(mine.title);
        v.addProperty("me", myTitle == null ? "" : myTitle.name);
        v.addProperty("member", mine != null);
        v.addProperty("rank", Factions.rank(f, me));
        JsonArray perms = new JsonArray();
        for (String[] p : FactionModel.PERMS) if (Factions.can(f, me, p[0])) perms.add(p[0]);
        v.add("perms", perms);
        JsonArray titles = new JsonArray();
        for (Title t : f.titles) {
            JsonObject tj = new JsonObject();
            tj.addProperty("id", t.id);
            tj.addProperty("name", t.name);
            tj.addProperty("color", t.color);
            titles.add(tj);
        }
        v.add("titles", titles);
        if (Factions.can(f, me, "membres.voir")) {
            JsonArray members = new JsonArray();
            // Du plus haut titre au plus bas.
            f.members.entrySet().stream().sorted((a, b) -> Integer.compare(f.rank(a.getValue().title), f.rank(b.getValue().title)))
                    .forEach(e -> {
                        JsonObject mj = new JsonObject();
                        mj.addProperty("uuid", e.getKey());
                        mj.addProperty("name", e.getValue().name);
                        mj.addProperty("title", e.getValue().title);
                        members.add(mj);
                    });
            v.add("members", members);
        }
        return v;
    }

    // --- Outils -------------------------------------------------------------------------------------

    private static boolean isCat(String key) {
        for (String[] c : FactionModel.CATS) if (c[0].equals(key)) return true;
        return false;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static int integer(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        try {
            return e == null || e.isJsonNull() ? fallback : e.getAsInt();
        } catch (Exception ex) {
            return fallback;
        }
    }
}
