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

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blason.Blason;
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
            {"membres", "Ajouter et virer des membres"},
            {"grades", "Gérer les grades et permissions"},
            {"faction", "Nom, couleur et blason de la faction"},
            {"generateur", "Voir le générateur"},
            {"gestion", "Voir la gestion (trocs, PNJ)"},
            {"reserve", "Coffre des PNJ marchands (Maj + clic droit)"},
            {"documents", "Écrire et imprimer des documents"},
            {"documents.gerer", "Supprimer les documents de la faction"},
            {"immobilier.voir", "Voir les biens immobiliers"},
            {"immobilier.agents", "Nommer les agents immobiliers"},
            {"immobilier", "Gérer toute l'agence immobilière"},
            {"immobilier.expulser", "Expulser un habitant"}};
    public static final int MAX_ACCOUNTS = 64, MAX_GRADES = 12, MAX_NAME = 24;

    private static final Gson GSON = new Gson();

    private Comptes() {}

    static final class Grade {
        int id;
        String nom = "";
        int couleur = 0xB7BDC6;
        Set<String> perms = new LinkedHashSet<>();
    }

    /**
     * Membre de la faction : un joueur Minecraft (ajouté par son pseudo). Son grade donne ses droits, d'abord au joueur
     * (hors PC : coffre des PNJ, verrou du générateur…), puis au compte qui lui est associé sur les PC.
     */
    static final class Membre {
        String uuid = "", nom = "";
        int grade;
        long depuis;
    }

    static final class Compte {
        String pseudo = "", hash = "";
        /** Grade du compte libre ; un compte associé à un membre suit le grade du membre. */
        int grade;
        /** Membre propriétaire (UUID) ; vide = compte libre, utilisable par quiconque a le code. */
        String membre = "";
        /** Créé exprès comme compte libre (pas d'adoption automatique par son dernier joueur). */
        boolean libre;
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

    /**
     * Factions créées avant les membres : chaque ancien compte déjà utilisé par un joueur (le dirigeant d'abord) devient
     * le compte de ce joueur, qui est ajouté comme membre avec le grade du compte. Rend vrai si quelque chose a changé.
     */
    static boolean adopt(Bases.Base b) {
        if (b == null || !b.creee) return false;
        boolean changed = false;
        List<Compte> list = new ArrayList<>(b.comptes.values());
        list.sort((x, y) -> Integer.compare(rank(b, x.grade), rank(b, y.grade)));
        for (Compte c : list) {
            if (c.libre || !c.membre.isEmpty() || c.joueur.isEmpty() || b.membres.containsKey(c.joueur) || accountOf(b, c.joueur) != null) continue;
            Membre m = new Membre();
            m.uuid = c.joueur;
            m.nom = c.joueurNom.isEmpty() ? c.pseudo : c.joueurNom;
            m.grade = c.grade;
            m.depuis = System.currentTimeMillis();
            b.membres.put(m.uuid, m);
            c.membre = m.uuid;
            changed = true;
        }
        return changed;
    }

    /**
     * Crée le compte PC d'un membre qui n'en a pas : identifiant = son pseudo Minecraft, grade = le sien,
     * sans code (il le choisit à sa 1re connexion). Rend le compte (existant ou nouveau), ou null si plus de place.
     */
    static Compte autoAccount(Bases.Base b, Membre m) {
        Compte c = accountOf(b, m.uuid);
        if (c != null || b.comptes.size() >= MAX_ACCOUNTS) return c;
        String base = clean(m.nom, MAX_NAME - 3), who = base;
        for (int i = 2; b.comptes.containsKey(who.toLowerCase(Locale.ROOT)); i++) who = base + i;
        c = new Compte();
        c.pseudo = who;
        c.grade = m.grade;
        c.membre = m.uuid;
        b.comptes.put(who.toLowerCase(Locale.ROOT), c);
        return c;
    }

    /** Membre propriétaire d'un compte, ou null pour un compte libre. */
    static Membre owner(Bases.Base b, Compte c) {
        return c == null || c.membre.isEmpty() ? null : b.membres.get(c.membre);
    }

    /** Grade effectif d'un compte : celui de son membre s'il en a un, sinon le sien. */
    static int gradeOf(Bases.Base b, Compte c) {
        Membre m = owner(b, c);
        return m != null ? m.grade : c.grade;
    }

    static boolean hasGrade(Bases.Base b, int gradeId, String perm) {
        if (rank(b, gradeId) == 0) return true;   // dirigeant
        Grade g = grade(b, gradeId);
        // Gérer l'agence immobilière comprend voir les biens et nommer les agents.
        return g != null && (g.perms.contains(perm) || (perm.equals("immobilier.voir") || perm.equals("immobilier.agents")) && g.perms.contains("immobilier"));
    }

    static boolean has(Bases.Base b, Compte c, String perm) {
        if (b == null || c == null) return false;
        if (!c.membre.isEmpty() && owner(b, c) == null) return false;   // membre viré : le compte ne donne plus rien
        return hasGrade(b, gradeOf(b, c), perm);
    }

    /** Compte associé à ce membre, ou null. */
    static Compte accountOf(Bases.Base b, String uuid) {
        for (Compte c : b.comptes.values()) if (c.membre.equals(uuid)) return c;
        return null;
    }

    /** Est-ce que ce joueur fait partie de la faction (membre ajouté, ou ancien compte utilisé) ? */
    static boolean isMember(Bases.Base b, String uuid) {
        return b != null && (b.membres.containsKey(uuid) || b.members.containsKey(uuid));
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
        Membre m = b.membres.get(uuid);
        if (m != null) return hasGrade(b, m.grade, perm);   // le joueur d'abord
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
        String other = factionOf(player.server, player.getStringUUID(), key);
        if (other != null) return "Tu es déjà membre de « " + other + " » : une seule faction par joueur";
        Bases.Base b = Bases.edit(player.server, key);
        b.creee = true;
        b.grades.clear();
        b.comptes.clear();
        b.members.clear();
        b.membres.clear();
        b.nextGrade = 1;
        Grade chef = newGrade(b, "Dirigeant", 0xE5484D);
        for (String[] p : PERMS) chef.perms.add(p[0]);
        Grade off = newGrade(b, "Officier", 0xF5A524);
        off.perms.addAll(List.of("admin", "comptes", "generateur", "gestion", "caisse", "reserve", "documents", "documents.gerer", "immobilier.voir", "immobilier.agents", "immobilier", "immobilier.expulser"));
        Grade mem = newGrade(b, "Membre", 0x7B8CFF);
        mem.perms.addAll(List.of("generateur", "gestion", "reserve", "documents", "immobilier.voir"));
        off.perms.add("membres");
        Membre m = new Membre();
        m.uuid = player.getStringUUID();
        m.nom = player.getGameProfile().getName();
        m.grade = chef.id;
        m.depuis = System.currentTimeMillis();
        b.membres.put(m.uuid, m);
        Compte c = new Compte();
        c.pseudo = who;
        c.hash = hash(key, who, code);
        c.grade = chef.id;
        c.membre = m.uuid;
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
        if (c == null) {
            // Membre sans compte (ancienne faction) : sa 1re connexion crée son compte, lié à son joueur Minecraft.
            Membre m = b.membres.get(player.getStringUUID());
            String who = clean(pseudo, MAX_NAME);
            if (m == null || accountOf(b, m.uuid) != null || who.isEmpty()) return "Identifiant ou code incorrect";
            if (code.length() < 3) return "Code trop court (3 caractères min.)";
            if (b.comptes.size() >= MAX_ACCOUNTS) return "Trop de comptes";
            b = Bases.edit(player.server, key);
            c = new Compte();
            c.pseudo = who;
            c.hash = hash(key, who, code);
            c.grade = m.grade;
            c.membre = m.uuid;
            b.comptes.put(who.toLowerCase(Locale.ROOT), c);
        } else if (c.hash.isEmpty()) {
            // Compte créé au recrutement : son propriétaire choisit son code à la 1re connexion.
            Membre m = owner(b, c);
            if (m == null || !m.uuid.equals(player.getStringUUID())) return "Identifiant ou code incorrect";
            if (code.length() < 3) return "Choisis un code (3 caractères min.)";
            b = Bases.edit(player.server, key);
            c.hash = hash(key, c.pseudo, code);
        } else if (!c.hash.equals(hash(key, c.pseudo, code))) return "Identifiant ou code incorrect";
        if (!c.membre.isEmpty()) {
            Membre m = owner(b, c);
            if (m == null) return "Ce compte n'est plus actif";
            if (!m.uuid.equals(player.getStringUUID())) return "Ce compte appartient à " + m.nom;
        } else if (!c.libre && !b.membres.containsKey(player.getStringUUID())) {
            // Ancien compte : s'y connecter ferait de ce joueur un membre ; pas s'il est déjà dans une autre faction.
            String other = factionOf(player.server, player.getStringUUID(), key);
            if (other != null) return "Tu es déjà membre de « " + other + " »";
        }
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
        adopt(b);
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
            Grade g = grade(b, gradeOf(b, c));
            o.addProperty("pseudo", c.pseudo);
            o.addProperty("grade", g == null ? "" : g.nom);
            o.addProperty("gradeCouleur", g == null ? 0xB7BDC6 : g.couleur);
            JsonArray perms = new JsonArray();
            for (String[] p : PERMS) if (has(b, c, p[0])) perms.add(p[0]);
            // Un agent immobilier ouvre l'appli même si son grade ne le permet pas.
            if (has(b, c, "immobilier.voir") || has(b, c, "immobilier.agents") || has(b, c, "immobilier.expulser")
                    || fr.pandoramc.immobilier.ImmobilierNetwork.agent(player, key) != null) {
                perms.add("immobilier.appli");
            }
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
            if (!str(o, "op").equals("etat")) {
                Bases.edit(player.server, key);
                fr.pandoramc.immobilier.ImmobilierNetwork.droitsChanges(player.server);
            }
            send(player, key, b, me, msg == null ? "" : msg);
        });
    }

    private static String act(ServerPlayer player, String key, Bases.Base b, Compte me, String op, JsonObject o) {
        int myRank = rank(b, gradeOf(b, me));
        Membre member = b.membres.get(str(o, "uuid"));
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
                Compte c = new Compte();
                if (member != null) {
                    // Compte associé à un membre : il suit son grade.
                    if (rank(b, member.grade) <= myRank) return "Ce membre n'est pas sous ton grade.";
                    if (accountOf(b, member.uuid) != null) return member.nom + " a déjà un compte.";
                    c.membre = member.uuid;
                    c.grade = member.grade;
                } else {
                    if (grade == null || rank(b, grade.id) <= myRank) return "Choisis un grade sous le tien.";
                    c.grade = grade.id;
                    c.libre = true;
                }
                c.pseudo = who;
                c.hash = hash(key, who, str(o, "code"));
                b.comptes.put(who.toLowerCase(Locale.ROOT), c);
                return "Compte « " + who + " » créé" + (member != null ? " pour " + member.nom + "." : ".");
            }
            case "compte.grade" -> {
                if (!has(b, me, "comptes") || target == null || rank(b, gradeOf(b, target)) <= myRank) return "Accès refusé.";
                if (owner(b, target) != null) return "Ce compte suit le grade de " + owner(b, target).nom + " (onglet Membres).";
                if (grade == null || rank(b, grade.id) <= myRank) return "Choisis un grade sous le tien.";
                target.grade = grade.id;
                return "Grade de " + target.pseudo + " : " + grade.nom + ".";
            }
            case "compte.code" -> {
                if (!has(b, me, "comptes") || target == null || rank(b, gradeOf(b, target)) <= myRank) return "Accès refusé.";
                if (str(o, "code").length() < 3) return "Code trop court (3 caractères min.).";
                target.hash = hash(key, target.pseudo, str(o, "code"));
                return "Code de " + target.pseudo + " changé.";
            }
            case "compte.supprimer" -> {
                if (!has(b, me, "comptes") || target == null || rank(b, gradeOf(b, target)) <= myRank) return "Accès refusé.";
                b.comptes.remove(target.pseudo.toLowerCase(Locale.ROOT));
                b.members.values().removeIf(p -> p.equalsIgnoreCase(target.pseudo));
                closeSessions(player.server, null, target.pseudo);
                return "Compte « " + target.pseudo + " » supprimé" + (owner(b, target) != null ? " (" + owner(b, target).nom + " reste membre)." : ".");
            }
            case "membre.ajouter" -> {
                if (!has(b, me, "membres")) return "Accès refusé.";
                if (b.membres.size() >= MAX_ACCOUNTS) return "Trop de membres.";
                if (grade == null || rank(b, grade.id) <= myRank) return "Choisis un grade sous le tien.";
                String name = clean(str(o, "nom"), 16);
                if (name.isEmpty()) return "Écris le pseudo Minecraft du joueur.";
                com.mojang.authlib.GameProfile prof = profile(player.server, name);
                if (prof == null || prof.getId() == null) return "Joueur « " + name + " » inconnu : il doit s'être connecté au serveur une fois.";
                String uuid = prof.getId().toString();
                if (b.membres.containsKey(uuid)) return prof.getName() + " est déjà membre.";
                String other = factionOf(player.server, uuid, key);
                if (other != null) return prof.getName() + " est déjà membre de « " + other + " ».";
                Membre m = new Membre();
                m.uuid = uuid;
                m.nom = prof.getName();
                m.grade = grade.id;
                m.depuis = System.currentTimeMillis();
                b.membres.put(uuid, m);
                Compte acc = autoAccount(b, m);
                String login = acc == null ? "" : " Identifiant PC : " + acc.pseudo + " (choisis ton code à ta 1re connexion).";
                tell(player.server, uuid, "Tu as rejoint la faction « " + Bases.name(player.server, key) + " » (" + grade.nom + ")." + login);
                return m.nom + " ajouté (" + grade.nom + ")" + (acc == null ? "." : ", compte « " + acc.pseudo + " » créé.");
            }
            case "membre.grade" -> {
                if (!has(b, me, "membres") || member == null || rank(b, member.grade) <= myRank) return "Accès refusé.";
                if (grade == null || rank(b, grade.id) <= myRank) return "Choisis un grade sous le tien.";
                member.grade = grade.id;
                Compte c = accountOf(b, member.uuid);
                if (c != null) c.grade = grade.id;
                refresh(player.server, member.uuid, null);
                return "Grade de " + member.nom + " : " + grade.nom + ".";
            }
            case "membre.virer" -> {
                if (!has(b, me, "membres") || member == null || rank(b, member.grade) <= myRank) return "Accès refusé.";
                b.membres.remove(member.uuid);
                b.members.remove(member.uuid);
                // Il perd tout : son compte est supprimé et ses sessions sur les PC sont fermées.
                Compte c = accountOf(b, member.uuid);
                if (c != null) {
                    b.comptes.remove(c.pseudo.toLowerCase(Locale.ROOT));
                    b.members.values().removeIf(p -> p.equalsIgnoreCase(c.pseudo));
                }
                closeSessions(player.server, member.uuid, c == null ? null : c.pseudo);
                tell(player.server, member.uuid, "Tu as été retiré de la faction « " + Bases.name(player.server, key) + " ».");
                return member.nom + " ne fait plus partie de la faction" + (c != null ? " (compte « " + c.pseudo + " » supprimé)." : ".");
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
                actualiserPc(player.server);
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
                for (Membre m : b.membres.values()) if (m.grade == grade.id) m.grade = last.id;
                return "Grade supprimé : ses comptes passent " + last.nom + ".";
            }
            case "faction.ceder" -> {
                // Le dirigeant passe la main à un membre : il redescend au grade juste en dessous. Code demandé.
                if (myRank != 0) return "Seul le dirigeant peut céder la direction.";
                if (b.grades.size() < 2) return "Il faut au moins deux grades.";
                if (!me.hash.equals(hash(key, me.pseudo, str(o, "code")))) return "Code incorrect : rien n'a changé.";
                Membre mine = owner(b, me);
                if (member == null || (mine != null && member.uuid.equals(mine.uuid))) return "Choisis un autre membre.";
                Grade chef = b.grades.get(0), second = b.grades.get(1);
                member.grade = chef.id;
                Compte had = accountOf(b, member.uuid);
                Compte theirs = autoAccount(b, member);
                if (theirs != null) theirs.grade = chef.id;
                if (mine != null) mine.grade = second.id;
                me.grade = second.id;
                refresh(player.server, member.uuid, null);
                if (mine != null) refresh(player.server, mine.uuid, null);
                tell(player.server, member.uuid, "Tu diriges maintenant la faction « " + Bases.name(player.server, key) + " »."
                        + (had == null && theirs != null ? " Identifiant PC : " + theirs.pseudo + " (choisis ton code à ta 1re connexion)." : ""));
                return member.nom + " dirige maintenant la faction" + (had == null && theirs != null ? " (compte « " + theirs.pseudo + " » créé)" : "")
                        + ". Tu passes " + second.nom + ".";
            }
            case "faction.nom" -> {
                if (!has(b, me, "faction")) return "Accès refusé.";
                String nom = clean(str(o, "nom"), 32);
                if (nom.isEmpty()) return "Nom vide.";
                Bases.rename(player.server, key, nom);
                actualiserPc(player.server);
                return "Faction renommée.";
            }
            case "faction.blason" -> {
                if (!has(b, me, "faction")) return "Accès refusé.";
                Blason blason = GSON.fromJson(o.get("blason"), Blason.class);
                if (blason == null) return "Blason illisible.";
                b.blason = blason;
                b.color = integer(o, "couleur", b.color) & 0xFFFFFF;
                actualiserPc(player.server);
                return "Blason enregistré : les drapeaux posés changent aussi.";
            }
            default -> {
                return null;
            }
        }
    }

    /** Profil d'un joueur par son pseudo : en ligne, sinon le cache du serveur (joueurs déjà venus). */
    private static com.mojang.authlib.GameProfile profile(MinecraftServer server, String name) {
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return online.getGameProfile();
        var cache = server.getProfileCache();
        return cache == null ? null : cache.get(name).orElse(null);
    }

    /** Ce joueur est-il membre de la faction de cette clé de base ? (bandits qui épargnent une faction) */
    public static boolean isMemberOf(MinecraftServer server, String uuid, String key) {
        Bases.Base b = Bases.Data.get(server).state.bases.get(key);
        return b != null && b.creee && b.membres.containsKey(uuid);
    }

    /** La faction d'un joueur : nom, couleur (RVB) et son grade dedans. */
    public record Appartenance(String nom, int couleur, String grade) {}

    /** Faction dont ce joueur est membre, ou null (pour le profil du joueur). */
    public static Appartenance appartenance(MinecraftServer server, String uuid) {
        for (Map.Entry<String, Bases.Base> e : Bases.Data.get(server).state.bases.entrySet()) {
            Bases.Base b = e.getValue();
            Membre m = b.creee ? b.membres.get(uuid) : null;
            if (m == null) continue;
            String grade = "";
            for (Grade g : b.grades) if (g.id == m.grade) grade = g.nom;
            return new Appartenance(Bases.name(server, e.getKey()), b.color, grade);
        }
        return null;
    }

    /** Clé de la faction dont ce joueur est membre, ou "". */
    public static String cleDe(MinecraftServer server, String uuid) {
        for (Map.Entry<String, Bases.Base> e : Bases.Data.get(server).state.bases.entrySet()) {
            if (e.getValue().creee && e.getValue().membres.containsKey(uuid)) return e.getKey();
        }
        return "";
    }

    /** Un membre de cette faction a-t-il ce droit, hors PC ? */
    public static boolean droitMembre(MinecraftServer server, String key, String uuid, String perm) {
        return isMemberOf(server, uuid, key) && hasByPlayer(server, key, uuid, perm);
    }

    /** Membres d'une faction : UUID → pseudo, dans l'ordre d'arrivée. */
    public static Map<String, String> membres(MinecraftServer server, String key) {
        Map<String, String> out = new LinkedHashMap<>();
        Bases.Base b = Bases.get(server, key);
        if (b != null && b.creee) for (Membre m : b.membres.values()) out.put(m.uuid, m.nom);
        return out;
    }

    /** Clés des factions créées, triées par nom. */
    public static List<String> creees(MinecraftServer server) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Bases.Base> e : Bases.Data.get(server).state.bases.entrySet()) if (e.getValue().creee) out.add(e.getKey());
        out.sort((x, y) -> Bases.name(server, x).compareToIgnoreCase(Bases.name(server, y)));
        return out;
    }

    /** Nom de l'autre faction dont ce joueur est déjà membre, ou null. */
    static String factionOf(MinecraftServer server, String uuid, String exceptKey) {
        for (Map.Entry<String, Bases.Base> e : Bases.Data.get(server).state.bases.entrySet()) {
            if (!e.getKey().equals(exceptKey) && e.getValue().creee && e.getValue().membres.containsKey(uuid)) return Bases.name(server, e.getKey());
        }
        return null;
    }

    private static void tell(MinecraftServer server, String uuid, String text) {
        ServerPlayer p = online(server, uuid);
        if (p != null) p.sendSystemMessage(net.minecraft.network.chat.Component.literal(text).withStyle(net.minecraft.ChatFormatting.GOLD));
    }

    private static ServerPlayer online(MinecraftServer server, String uuid) {
        try {
            return server.getPlayerList().getPlayer(java.util.UUID.fromString(uuid));
        } catch (Exception e) {
            return null;
        }
    }

    /** Ferme les sessions d'un joueur (uuid) et/ou d'un compte (pseudo) : leurs PC n'affichent plus d'applis. */
    private static void closeSessions(MinecraftServer server, String uuid, String pseudo) {
        List<String[]> closed = new ArrayList<>();
        SESSIONS.entrySet().removeIf(e -> {
            String[] k = e.getKey().split("\\|", 2);
            boolean hit = (uuid != null && k.length == 2 && k[1].equals(uuid)) || (pseudo != null && e.getValue().equalsIgnoreCase(pseudo));
            if (hit && k.length == 2) closed.add(k);
            return hit;
        });
        for (String[] k : closed) refresh(server, k[1], BlockPos.of(Long.parseLong(k[0])));
    }

    /** Renvoie au joueur l'état de son compte sur ses PC ouverts (droits changés, viré…). */
    private static void refresh(MinecraftServer server, String uuid, BlockPos only) {
        ServerPlayer p = online(server, uuid);
        if (p == null) return;
        if (only != null) {
            LaptopNetwork.sendAccount(p, only);
            return;
        }
        String suffix = "|" + uuid;
        for (String k : new ArrayList<>(SESSIONS.keySet())) {
            if (k.endsWith(suffix)) LaptopNetwork.sendAccount(p, BlockPos.of(Long.parseLong(k.substring(0, k.indexOf('|')))));
        }
    }

    /** Les droits de ce joueur ont changé en dehors du PC (agent immobilier) : ses PC ouverts s'adaptent. */
    public static void actualiser(MinecraftServer server, String uuid) {
        refresh(server, uuid, null);
    }

    /** Le nom ou une couleur a changé : le bureau de tous les PC connectés suit tout de suite. */
    static void actualiserPc(MinecraftServer server) {
        for (String k : SESSIONS.keySet()) {
            ServerPlayer p = online(server, k.substring(k.indexOf('|') + 1));
            BlockPos pos = BlockPos.of(Long.parseLong(k.substring(0, k.indexOf('|'))));
            if (p != null && LaptopNetwork.usingTerminal(p, pos)) LaptopNetwork.sendAccount(p, pos);
        }
    }

    private static void send(ServerPlayer player, String key, Bases.Base b, Compte me, String msg) {
        if (adopt(b)) Bases.edit(player.server, key);
        JsonObject o = new JsonObject();
        int myRank = rank(b, gradeOf(b, me));
        o.addProperty("faction", Bases.name(player.server, key));
        o.addProperty("couleur", Bases.color(player.server, key));
        o.add("blason", GSON.toJsonTree(Bases.blason(b)));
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
            long n = b.membres.values().stream().filter(m -> m.grade == g.id).count()
                    + b.comptes.values().stream().filter(c -> owner(b, c) == null && c.grade == g.id).count();
            v.addProperty("comptes", n);
            grades.add(v);
        }
        o.add("grades", grades);
        List<Compte> list = new ArrayList<>(b.comptes.values());
        list.sort((x, y) -> rank(b, gradeOf(b, x)) != rank(b, gradeOf(b, y)) ? Integer.compare(rank(b, gradeOf(b, x)), rank(b, gradeOf(b, y)))
                : x.pseudo.compareToIgnoreCase(y.pseudo));
        JsonArray comptes = new JsonArray();
        for (Compte c : list) {
            Membre m = owner(b, c);
            JsonObject v = new JsonObject();
            v.addProperty("pseudo", c.pseudo);
            v.addProperty("grade", gradeOf(b, c));
            v.addProperty("joueur", c.joueurNom);
            v.addProperty("membre", m == null ? "" : m.nom);
            v.addProperty("modifiable", rank(b, gradeOf(b, c)) > myRank);
            v.addProperty("moi", c == me);
            comptes.add(v);
        }
        o.add("comptes", comptes);
        List<Membre> mlist = new ArrayList<>(b.membres.values());
        mlist.sort((x, y) -> rank(b, x.grade) != rank(b, y.grade) ? Integer.compare(rank(b, x.grade), rank(b, y.grade))
                : x.nom.compareToIgnoreCase(y.nom));
        JsonArray membres = new JsonArray();
        for (Membre m : mlist) {
            Compte c = accountOf(b, m.uuid);
            JsonObject v = new JsonObject();
            v.addProperty("uuid", m.uuid);
            v.addProperty("nom", m.nom);
            v.addProperty("grade", m.grade);
            v.addProperty("compte", c == null ? "" : c.pseudo);
            v.addProperty("enLigne", online(player.server, m.uuid) != null);
            v.addProperty("modifiable", rank(b, m.grade) > myRank);
            v.addProperty("moi", m.uuid.equals(player.getStringUUID()));
            membres.add(v);
        }
        o.add("membres", membres);
        PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg));
    }

    // --- Admin du serveur (écran F6 › Faction) -------------------------------------------------------

    /** Pour l'écran admin : les membres (joueurs) puis les comptes libres. Clé "m:uuid" pour un membre. */
    static JsonArray adminList(Bases.Base b) {
        JsonArray out = new JsonArray();
        if (b == null) return out;
        adopt(b);
        List<Membre> mlist = new ArrayList<>(b.membres.values());
        mlist.sort((x, y) -> rank(b, x.grade) != rank(b, y.grade) ? Integer.compare(rank(b, x.grade), rank(b, y.grade)) : x.nom.compareToIgnoreCase(y.nom));
        for (Membre m : mlist) {
            Grade g = grade(b, m.grade);
            Compte c = accountOf(b, m.uuid);
            JsonObject v = new JsonObject();
            v.addProperty("uuid", "m:" + m.uuid);
            v.addProperty("nom", m.nom + (g == null ? "" : " · " + g.nom) + (c == null ? " · sans compte" : " · compte " + c.pseudo));
            out.add(v);
        }
        for (Map.Entry<String, Compte> e : b.comptes.entrySet()) {
            if (owner(b, e.getValue()) != null) continue;
            Grade g = grade(b, gradeOf(b, e.getValue()));
            JsonObject v = new JsonObject();
            v.addProperty("uuid", e.getKey());
            v.addProperty("nom", "Compte libre " + e.getValue().pseudo + (g == null ? "" : " · " + g.nom)
                    + (e.getValue().joueurNom.isEmpty() ? "" : " (" + e.getValue().joueurNom + ")"));
            out.add(v);
        }
        return out;
    }

    static boolean adminRemove(Bases.Base b, String accountKey) {
        if (accountKey.startsWith("m:")) {
            Membre m = b.membres.remove(accountKey.substring(2));
            if (m == null) return false;
            b.members.remove(m.uuid);
            Compte c = accountOf(b, m.uuid);
            if (c != null) b.comptes.remove(c.pseudo.toLowerCase(Locale.ROOT));
            SESSIONS.entrySet().removeIf(e -> e.getKey().endsWith("|" + m.uuid) || (c != null && e.getValue().equalsIgnoreCase(c.pseudo)));
            return true;
        }
        Compte c = b.comptes.remove(accountKey);
        if (c == null) return false;
        if (!c.membre.isEmpty()) b.membres.remove(c.membre);
        b.members.values().removeIf(p -> p.equalsIgnoreCase(c.pseudo));
        return true;
    }

    /** Faction supprimée par un admin : ses membres sont prévenus, ses PC déconnectés, puis tout est effacé. */
    static void dissolve(MinecraftServer server, Bases.Base b, String nom) {
        for (String uuid : new ArrayList<>(b.membres.keySet())) {
            tell(server, uuid, "La faction « " + nom + " » a été dissoute : tu peux rejoindre ou créer une autre faction.");
            closeSessions(server, uuid, null);
        }
        for (String uuid : new ArrayList<>(b.members.keySet())) closeSessions(server, uuid, null);
        for (Compte c : new ArrayList<>(b.comptes.values())) closeSessions(server, null, c.pseudo);
        reset(b);
    }

    /** Remet la faction à zéro : comptes et grades effacés, le PC administration redemande sa création. */
    static void reset(Bases.Base b) {
        b.creee = false;
        // Une nouvelle faction sur ce générateur n'hérite pas des drapeaux de l'ancienne.
        b.blason = null;
        b.drapeau = "";
        b.comptes.clear();
        b.grades.clear();
        b.members.clear();
        b.membres.clear();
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
