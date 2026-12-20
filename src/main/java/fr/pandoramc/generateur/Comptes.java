package fr.pandoramc.generateur;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.laptop.LaptopNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Comptes de faction (pseudo + code), grades (hiérarchie) et permissions, gardés avec la faction de chaque
 * générateur (voir {@link Bases}). La 1re connexion à un PC administration crée la faction et le compte du dirigeant ;
 * ensuite on se connecte aux terminaux avec un compte. Les officiers créent les comptes et règlent les grades
 * depuis l'appli Administration du PC administration. Grade en tête de liste = dirigeant (tous les droits).
 */
public final class Comptes {
    public static final String[][] PERMS = {
            {"admin", "Accès au PC administration"},
            {"comptes", "Créer et gérer les comptes"},
            {"grades", "Gérer les grades et permissions"},
            {"faction", "Renommer la faction"},
            {"generateur", "Voir le générateur"},
            {"gestion", "Voir la gestion (ventes, PNJ)"},
            {"caisse", "Retirer l'argent de la caisse"},
            {"reserve", "Coffre des PNJ marchands (Maj + clic droit)"},
            {"documents", "Écrire et imprimer des documents"},
            {"documents.gerer", "Supprimer les documents de la faction"}};
    public static final int MAX_ACCOUNTS = 64, MAX_GRADES = 12, MAX_NAME = 24;

    private Comptes() {}

    static final class Grade {
        int id;
        String nom = "";
        int couleur = 0xB7BDC6;
        Set<String> perms = new LinkedHashSet<>();
    }

    static final class Compte {
        String pseudo = "", hash = "";
        int grade;
        /** Dernier joueur Minecraft connecté avec ce compte (UUID, pseudo). */
        String joueur = "", joueurNom = "";
    }

    /** Sessions ouvertes : "pos|uuid" → compte (clé en minuscules). Pas sauvegardé : on se reconnecte au redémarrage. */
    private static final Map<String, String> SESSIONS = new HashMap<>();

    private static String sessionKey(BlockPos pos, ServerPlayer player) {
        return pos.asLong() + "|" + player.getStringUUID();
    }

    static String hash(String key, String pseudo, String code) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("pandoramc-faction:" + key + ":" + pseudo.toLowerCase(Locale.ROOT) + ":" + code)
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (Exception e) {
            return code;
        }
    }

    static String clean(String s, int max) {
        StringBuilder b = new StringBuilder();
        for (char c : s.strip().toCharArray()) if (c >= 32 && c != 127 && c != '§' && b.length() < max) b.append(c);
        return b.toString().strip();
    }

    // --- Lecture ------------------------------------------------------------------------------------

    public static boolean created(MinecraftServer server, String key) {
        Bases.Base b = Bases.get(server, key);
        return b != null && b.creee;
    }

    static int rank(Bases.Base b, int gradeId) {
        for (int i = 0; i < b.grades.size(); i++) if (b.grades.get(i).id == gradeId) return i;
        return b.grades.size();
    }

    static Grade grade(Bases.Base b, int id) {
        for (Grade g : b.grades) if (g.id == id) return g;
        return b.grades.isEmpty() ? null : b.grades.get(b.grades.size() - 1);
    }

    static boolean has(Bases.Base b, Compte c, String perm) {
        if (b == null || c == null) return false;
        int r = rank(b, c.grade);
        if (r == 0) return true;   // dirigeant
        Grade g = grade(b, c.grade);
        return g != null && g.perms.contains(perm);
    }

    /** Compte avec lequel ce joueur est connecté sur ce terminal, ou null. */
    static Compte account(ServerPlayer player, BlockPos pos) {
        String pseudo = SESSIONS.get(sessionKey(pos, player));
        if (pseudo == null) return null;
        Bases.Base b = Bases.get(player.server, Bases.baseOf(player.serverLevel(), pos));
        return b == null ? null : b.comptes.get(pseudo);
    }

    /** Le joueur connecté sur ce terminal a-t-il ce droit ? */
    public static boolean has(ServerPlayer player, BlockPos pos, String perm) {
        Bases.Base b = Bases.get(player.server, Bases.baseOf(player.serverLevel(), pos));
        return has(b, account(player, pos), perm);
    }

    /** Hors terminal (réserve des PNJ) : le dernier compte utilisé par ce joueur dans cette faction a-t-il ce droit ? */
    static boolean hasByPlayer(MinecraftServer server, String key, String uuid, String perm) {
        Bases.Base b = Bases.get(server, key);
        if (b == null) return false;
        String pseudo = b.members.get(uuid);
        return pseudo != null && has(b, b.comptes.get(pseudo.toLowerCase(Locale.ROOT)), perm);
    }

    static int accounts(MinecraftServer server, String key) {
        Bases.Base b = Bases.get(server, key);
        return b == null ? 0 : b.comptes.size();
    }

    // --- Connexion ----------------------------------------------------------------------------------

    /** 1re connexion au PC administration : crée la faction et le compte du dirigeant. Erreur ou null. */
    public static String createFaction(ServerPlayer player, BlockPos pos, String factionName, String pseudo, String code) {
        ServerLevel level = player.serverLevel();
        String key = Bases.baseOf(level, pos);
        if (key.isEmpty()) return "Aucun générateur à portée";
        if (created(player.server, key)) return "La faction existe déjà";
        String name = clean(factionName, 32), who = clean(pseudo, MAX_NAME);
        if (name.isEmpty()) return "Donne un nom à la faction";
        if (who.isEmpty()) return "Choisis un identifiant";
        if (code.length() < 3) return "Code trop court (3 caractères min.)";
        Bases.Base b = Bases.edit(player.server, key);
        b.creee = true;
        b.grades.clear();
        b.comptes.clear();
        b.members.clear();
        b.nextGrade = 1;
        Grade chef = newGrade(b, "Dirigeant", 0xE5484D);
        for (String[] p : PERMS) chef.perms.add(p[0]);
        Grade off = newGrade(b, "Officier", 0xF5A524);
        off.perms.addAll(List.of("admin", "comptes", "generateur", "gestion", "caisse", "reserve", "documents", "documents.gerer"));
        Grade mem = newGrade(b, "Membre", 0x7B8CFF);
        mem.perms.addAll(List.of("generateur", "gestion", "reserve", "documents"));
        Compte c = new Compte();
        c.pseudo = who;
        c.hash = hash(key, who, code);
        c.grade = chef.id;
        b.comptes.put(who.toLowerCase(Locale.ROOT), c);
        Bases.rename(player.server, key, name);
        open(player, pos, key, c);
        return null;
    }

    private static Grade newGrade(Bases.Base b, String nom, int couleur) {
        Grade g = new Grade();
        g.id = b.nextGrade++;
        g.nom = nom;
        g.couleur = couleur;
        b.grades.add(g);
        return g;
    }

    /** Connexion à un terminal avec un compte. Erreur ou null. */
    public static String login(ServerPlayer player, BlockPos pos, String pseudo, String code, boolean adminPc) {
        ServerLevel level = player.serverLevel();
        String key = Bases.baseOf(level, pos);
        if (key.isEmpty()) return "Aucun générateur à portée";
        Bases.Base b = Bases.get(player.server, key);
        if (b == null || !b.creee) return adminPc ? "Faction à créer" : "Aucune faction : passe par le PC administration";
        Compte c = b.comptes.get(clean(pseudo, MAX_NAME).toLowerCase(Locale.ROOT));
        if (c == null || !c.hash.equals(hash(key, c.pseudo, code))) return "Identifiant ou code incorrect";
        if (adminPc && !has(b, c, "admin")) return "Réservé aux officiers et dirigeants";
        open(player, pos, key, c);
        return null;
    }

    private static void open(ServerPlayer player, BlockPos pos, String key, Compte c) {
        SESSIONS.put(sessionKey(pos, player), c.pseudo.toLowerCase(Locale.ROOT));
        Bases.Base b = Bases.edit(player.server, key);
        c.joueur = player.getStringUUID();
        c.joueurNom = player.getGameProfile().getName();
        b.members.put(player.getStringUUID(), c.pseudo);
    }

    /** Ce joueur a-t-il une session de compte ouverte sur ce terminal ? */
    public static boolean inSession(ServerPlayer player, BlockPos pos) {
        return account(player, pos) != null;
    }

    public static void logout(BlockPos pos) {
        String p = pos.asLong() + "|";
        SESSIONS.keySet().removeIf(k -> k.startsWith(p));
    }

    /** Paramètres du terminal : change le code de son propre compte. */
    public static boolean setOwnCode(ServerPlayer player, BlockPos pos, String code) {
        Compte c = account(player, pos);
        if (c == null || code.length() < 3) return false;
        c.hash = hash(Bases.baseOf(player.serverLevel(), pos), c.pseudo, code);
        Bases.edit(player.server, Bases.baseOf(player.serverLevel(), pos));
        return true;
    }

    /** Ce que le client doit savoir du compte connecté (nom, grade, droits) : l'interface s'adapte. */
    public static JsonObject info(ServerPlayer player, BlockPos pos) {
        JsonObject o = new JsonObject();
        String key = Bases.baseOf(player.serverLevel(), pos);
        Bases.Base b = Bases.get(player.server, key);
        Compte c = account(player, pos);
        o.addProperty("faction", key.isEmpty() ? "" : Bases.name(player.server, key));
        o.addProperty("factionCouleur", key.isEmpty() ? Bases.DEFAULT_COLOR : Bases.color(player.server, key));
        o.addProperty("creee", b != null && b.creee);
        if (c != null && b != null) {
            Grade g = grade(b, c.grade);
            o.addProperty("pseudo", c.pseudo);
            o.addProperty("grade", g == null ? "" : g.nom);
            o.addProperty("gradeCouleur", g == null ? 0xB7BDC6 : g.couleur);
            JsonArray perms = new JsonArray();
            for (String[] p : PERMS) if (has(b, c, p[0])) perms.add(p[0]);
            o.add("perms", perms);
        }
        return o;
    }

    // --- Appli Administration (PC administration) --------------------------------------------------

    public record ActionPayload(BlockPos pos, String json) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(rl("faction_comptes_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ActionPayload::pos, ByteBufCodecs.stringUtf8(4096), ActionPayload::json, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record StatePayload(String json, String msg) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(rl("faction_comptes_etat"));
        public static final StreamCodec<ByteBuf, StatePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), StatePayload::json, ByteBufCodecs.stringUtf8(512), StatePayload::msg, StatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static java.util.function.Consumer<StatePayload> onState = p -> {};

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, Comptes::handle);
        registrar.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onState.accept(p)));
    }

    private static void handle(ActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            BlockPos pos = payload.pos();
            if (!LaptopNetwork.usingTerminal(player, pos) || !LaptopNetwork.isAdminTerminal(player.level().getBlockState(pos))) return;
            String key = Bases.baseOf(player.serverLevel(), pos);
            Bases.Base b = Bases.get(player.server, key);
            Compte me = account(player, pos);
            if (b == null || me == null || !has(b, me, "admin")) return;
            JsonObject o;
            try {
                o = JsonParser.parseString(payload.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            String msg;
            try {
                msg = act(player, key, b, me, str(o, "op"), o);
            } catch (Exception e) {
                msg = "Opération impossible.";
            }
            if (!str(o, "op").equals("etat")) Bases.edit(player.server, key);
            send(player, key, b, me, msg == null ? "" : msg);
        });
    }

    private static String act(ServerPlayer player, String key, Bases.Base b, Compte me, String op, JsonObject o) {
        int myRank = rank(b, me.grade);
        Compte target = b.comptes.get(clean(str(o, "pseudo"), MAX_NAME).toLowerCase(Locale.ROOT));
        Grade grade = null;
        for (Grade g : b.grades) if (g.id == integer(o, "grade", integer(o, "id", -1))) grade = g;
        switch (op) {
            case "etat" -> {
                return null;
            }
            case "compte.creer" -> {
                if (!has(b, me, "comptes")) return "Accès refusé.";
                String who = clean(str(o, "pseudo"), MAX_NAME);
                if (who.isEmpty()) return "Choisis un identifiant.";
                if (b.comptes.containsKey(who.toLowerCase(Locale.ROOT))) return "Cet identifiant existe déjà.";
                if (b.comptes.size() >= MAX_ACCOUNTS) return "Trop de comptes.";
                if (str(o, "code").length() < 3) return "Code trop court (3 caractères min.).";
                if (grade == null || rank(b, grade.id) <= myRank) return "Choisis un grade sous le tien.";
                Compte c = new Compte();
                c.pseudo = who;
                c.hash = hash(key, who, str(o, "code"));
                c.grade = grade.id;
                b.comptes.put(who.toLowerCase(Locale.ROOT), c);
                return "Compte « " + who + " » créé.";
            }
            case "compte.grade" -> {
                if (!has(b, me, "comptes") || target == null || rank(b, target.grade) <= myRank) return "Accès refusé.";
                if (grade == null || rank(b, grade.id) <= myRank) return "Choisis un grade sous le tien.";
                target.grade = grade.id;
                return "Grade de " + target.pseudo + " : " + grade.nom + ".";
            }
            case "compte.code" -> {
                if (!has(b, me, "comptes") || target == null || rank(b, target.grade) <= myRank) return "Accès refusé.";
                if (str(o, "code").length() < 3) return "Code trop court (3 caractères min.).";
                target.hash = hash(key, target.pseudo, str(o, "code"));
                return "Code de " + target.pseudo + " changé.";
            }
            case "compte.supprimer" -> {
                if (!has(b, me, "comptes") || target == null || rank(b, target.grade) <= myRank) return "Accès refusé.";
                b.comptes.remove(target.pseudo.toLowerCase(Locale.ROOT));
                b.members.values().removeIf(p -> p.equalsIgnoreCase(target.pseudo));
                return "Compte « " + target.pseudo + " » supprimé.";
            }
            case "grade.creer" -> {
                if (!has(b, me, "grades")) return "Accès refusé.";
                if (b.grades.size() >= MAX_GRADES) return "12 grades au maximum.";
                String nom = clean(str(o, "nom"), MAX_NAME);
                Grade g = newGrade(b, nom.isEmpty() ? "Nouveau grade" : nom, 0xB7BDC6);
                return "Grade « " + g.nom + " » créé.";
            }
            case "grade.maj" -> {
                if (!has(b, me, "grades") || grade == null || rank(b, grade.id) <= myRank) return "Accès refusé.";
                if (o.has("nom")) {
                    String nom = clean(str(o, "nom"), MAX_NAME);
                    if (!nom.isEmpty()) grade.nom = nom;
                }
                if (o.has("couleur")) grade.couleur = integer(o, "couleur", grade.couleur) & 0xFFFFFF;
                if (o.has("perm")) {
                    String perm = str(o, "perm");
                    boolean known = false;
                    for (String[] p : PERMS) known |= p[0].equals(perm);
                    // On ne donne que des droits qu'on a soi-même.
                    if (!known || !has(b, me, perm)) return "Tu n'as pas ce droit toi-même.";
                    if (!grade.perms.remove(perm)) grade.perms.add(perm);
                }
                return null;
            }
            case "grade.monter", "grade.descendre" -> {
                if (!has(b, me, "grades") || grade == null) return "Accès refusé.";
                int r = rank(b, grade.id), to = op.endsWith("monter") ? r - 1 : r + 1;
                if (r <= myRank || to <= myRank || to < 1 || to >= b.grades.size()) return null;
                b.grades.remove(r);
                b.grades.add(to, grade);
                return null;
            }
            case "grade.supprimer" -> {
                if (!has(b, me, "grades") || grade == null || rank(b, grade.id) <= myRank) return "Accès refusé.";
                if (b.grades.size() <= 2) return "Il faut garder au moins deux grades.";
                b.grades.remove(grade);
                Grade last = b.grades.get(b.grades.size() - 1);
                for (Compte c : b.comptes.values()) if (c.grade == grade.id) c.grade = last.id;
                return "Grade supprimé : ses comptes passent " + last.nom + ".";
            }
            case "faction.nom" -> {
                if (!has(b, me, "faction")) return "Accès refusé.";
                String nom = clean(str(o, "nom"), 32);
                if (nom.isEmpty()) return "Nom vide.";
                Bases.rename(player.server, key, nom);
                return "Faction renommée.";
            }
            default -> {
                return null;
            }
        }
    }

    private static void send(ServerPlayer player, String key, Bases.Base b, Compte me, String msg) {
        JsonObject o = new JsonObject();
        int myRank = rank(b, me.grade);
        o.addProperty("faction", Bases.name(player.server, key));
        o.addProperty("couleur", Bases.color(player.server, key));
        o.addProperty("moi", me.pseudo);
        o.addProperty("rang", myRank);
        JsonObject droits = new JsonObject();
        for (String[] p : PERMS) droits.addProperty(p[0], has(b, me, p[0]));
        o.add("droits", droits);
        JsonArray perms = new JsonArray();
        for (String[] p : PERMS) {
            JsonArray a = new JsonArray();
            a.add(p[0]);
            a.add(p[1]);
            perms.add(a);
        }
        o.add("listeDroits", perms);
        JsonArray grades = new JsonArray();
        for (int i = 0; i < b.grades.size(); i++) {
            Grade g = b.grades.get(i);
            JsonObject v = new JsonObject();
            v.addProperty("id", g.id);
            v.addProperty("nom", g.nom);
            v.addProperty("couleur", g.couleur);
            v.addProperty("rang", i);
            v.addProperty("modifiable", i > myRank);
            JsonArray gp = new JsonArray();
            if (i == 0) for (String[] p : PERMS) gp.add(p[0]);
            else for (String p : g.perms) gp.add(p);
            v.add("perms", gp);
            long n = b.comptes.values().stream().filter(c -> c.grade == g.id).count();
            v.addProperty("comptes", n);
            grades.add(v);
        }
        o.add("grades", grades);
        List<Compte> list = new ArrayList<>(b.comptes.values());
        list.sort((x, y) -> rank(b, x.grade) != rank(b, y.grade) ? Integer.compare(rank(b, x.grade), rank(b, y.grade))
                : x.pseudo.compareToIgnoreCase(y.pseudo));
        JsonArray comptes = new JsonArray();
        for (Compte c : list) {
            JsonObject v = new JsonObject();
            v.addProperty("pseudo", c.pseudo);
            v.addProperty("grade", c.grade);
            v.addProperty("joueur", c.joueurNom);
            v.addProperty("modifiable", rank(b, c.grade) > myRank);
            v.addProperty("moi", c == me);
            comptes.add(v);
        }
        o.add("comptes", comptes);
        PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
    }

    // --- Admin du serveur (écran F6 › Faction) -------------------------------------------------------

    /** Comptes pour l'écran admin : clé, pseudo, grade. */
    static JsonArray adminList(Bases.Base b) {
        JsonArray out = new JsonArray();
        if (b == null) return out;
        for (Map.Entry<String, Compte> e : b.comptes.entrySet()) {
            Grade g = grade(b, e.getValue().grade);
            JsonObject v = new JsonObject();
            v.addProperty("uuid", e.getKey());
            v.addProperty("nom", e.getValue().pseudo + (g == null ? "" : " · " + g.nom)
                    + (e.getValue().joueurNom.isEmpty() ? "" : " (" + e.getValue().joueurNom + ")"));
            out.add(v);
        }
        return out;
    }

    static boolean adminRemove(Bases.Base b, String accountKey) {
        Compte c = b.comptes.remove(accountKey);
        if (c == null) return false;
        b.members.values().removeIf(p -> p.equalsIgnoreCase(c.pseudo));
        return true;
    }

    /** Remet la faction à zéro : comptes et grades effacés, le PC administration redemande sa création. */
    static void reset(Bases.Base b) {
        b.creee = false;
        b.comptes.clear();
        b.grades.clear();
        b.members.clear();
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static int integer(JsonObject o, String k, int def) {
        try {
            return o.has(k) ? o.get(k).getAsInt() : def;
        } catch (Exception e) {
            return def;
        }
    }

    @SuppressWarnings("unused")
    private static Map<String, String> copy(Map<String, String> m) {
        return new LinkedHashMap<>(m);
    }
}
