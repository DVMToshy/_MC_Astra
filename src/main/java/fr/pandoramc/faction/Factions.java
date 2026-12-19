package fr.pandoramc.faction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.faction.FactionModel.Faction;
import fr.pandoramc.faction.FactionModel.Member;
import fr.pandoramc.faction.FactionModel.State;
import fr.pandoramc.faction.FactionModel.Territory;
import fr.pandoramc.faction.FactionModel.Title;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Le système de factions côté serveur : la seule copie des données (factions, sous-factions, titres, membres,
 * territoires, règles), sa sauvegarde, et toutes les vérifications de droits. Le menu admin (F6 › Systèmes ›
 * Faction) et l'appli Faction des terminaux passent par ici ({@link FactionNetwork}) ; la protection du monde
 * aussi ({@link Protection}).
 */
public final class Factions {
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    /** Faction choisie sur le délimiteur de territoire. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> WAND_FACTION =
            COMPONENTS.registerComponentType("territoire_faction",
                    b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));
    /** Premier coin posé avec le délimiteur, en attendant le second. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<BlockPos>> WAND_CORNER =
            COMPONENTS.registerComponentType("territoire_coin",
                    b -> b.persistent(BlockPos.CODEC).networkSynchronized(BlockPos.STREAM_CODEC));

    public static final DeferredItem<TerritoryWandItem> WAND =
            PandoraMC.ITEMS.register("delimiteur_territoire", () -> new TerritoryWandItem(new Item.Properties()));

    public static final int MAX_FACTIONS = 64, MAX_TITLES = 16, MAX_MEMBERS = 200, MAX_TERRITORIES = 128;
    public static final int MAX_NAME = 32, MAX_DESC = 240;

    static State state = new State();
    static MinecraftServer server;

    private Factions() {}

    /** À appeler avant l'enregistrement des items du mod. */
    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        modEventBus.addListener(FactionNetwork::register);
        modEventBus.addListener(Factions::creativeTab);
        NeoForge.EVENT_BUS.register(Factions.class);
        NeoForge.EVENT_BUS.register(Protection.class);
    }

    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES || event.getTabKey() == CreativeModeTabs.OP_BLOCKS) {
            event.accept(WAND.get());
        }
    }

    // --- Chargement et sauvegarde -----------------------------------------------------------

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        server = event.getServer();
        String json = FactionData.get(server).json();
        State loaded = null;
        if (!json.isEmpty()) {
            try {
                loaded = FactionModel.GSON.fromJson(json, State.class);
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : factions illisibles, on repart de zéro (l'ancienne sauvegarde est gardée dans le journal)", e);
                PandoraMC.LOGGER.error("PandoraMC : ancienne sauvegarde des factions : {}", json);
            }
        }
        state = loaded == null ? new State() : loaded;
        repair();
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        state = new State();
        server = null;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Le nom affiché suit le pseudo actuel du joueur.
        String uuid = player.getStringUUID(), name = player.getGameProfile().getName();
        boolean changed = false;
        for (Faction f : state.factions) {
            Member m = f.members.get(uuid);
            if (m != null && !m.name.equals(name)) {
                m.name = name;
                changed = true;
            }
        }
        if (changed) save();
        if (canAdmin(player)) FactionNetwork.sendAdmin(player, "");
    }

    /** Remet les données d'aplomb (anciennes sauvegardes, champs manquants). */
    private static void repair() {
        if (state.settings == null) state.settings = new FactionModel.Settings();
        for (Faction f : state.factions) {
            state.nextId = Math.max(state.nextId, f.id + 1);
            for (Title t : f.titles) state.nextId = Math.max(state.nextId, t.id + 1);
            if (f.titles.isEmpty()) f.titles.add(title("Membre", 0xB7BDC6, "membres.voir"));
            // Droit « documents » arrivé après coup : donné au titre le plus haut s'il n'est nulle part.
            for (String perm : new String[] {"documents", "ressources.voir", "ressources"}) {
                if (f.titles.stream().noneMatch(t -> t.perms.contains(perm))) f.titles.get(0).perms.add(perm);
            }
            for (Member m : f.members.values()) if (f.title(m.title) == null) m.title = f.titles.get(f.titles.size() - 1).id;
        }
        for (Territory t : state.territories) state.nextId = Math.max(state.nextId, t.id + 1);
    }

    static void save() {
        if (server == null) return;
        FactionData.get(server).store(FactionModel.GSON.toJson(state));
    }

    public static String json() {
        return FactionModel.GSON.toJson(state);
    }

    // --- Droits -------------------------------------------------------------------------------

    /** Administrateurs (grade ou OP) et joueurs autorisés à gérer les factions. */
    public static boolean canAdmin(ServerPlayer player) {
        return Staff.shown(player) == Grade.ADMINISTRATEUR || state.settings.gestionnaires.containsKey(player.getStringUUID());
    }

    /** Vrai si ce joueur a ce droit de gestion dans cette faction (ou sous-faction). */
    static boolean can(Faction f, String uuid, String perm) {
        Member m = f.members.get(uuid);
        if (m != null) {
            Title t = f.title(m.title);
            if (t != null && t.perms.contains(perm)) return true;
        }
        if (f.parent != 0) {
            // Les responsables de la faction principale qui gèrent les sous-factions ont tous les droits dans celles-ci.
            Faction p = state.faction(f.parent);
            if (p != null && can(p, uuid, "sous_factions")) return true;
        }
        return false;
    }

    /** Rang du joueur dans la faction (0 = le plus haut) ; -1 s'il gère la sous-faction depuis la faction principale. */
    static int rank(Faction f, String uuid) {
        if (f.parent != 0) {
            Faction p = state.faction(f.parent);
            if (p != null && can(p, uuid, "sous_factions")) return -1;
        }
        Member m = f.members.get(uuid);
        return m == null ? Integer.MAX_VALUE : f.rank(m.title);
    }

    // --- Créer, modifier, supprimer -------------------------------------------------------------

    static Title title(String name, int color, String... perms) {
        Title t = new Title();
        t.id = state.nextId++;
        t.name = name;
        t.color = color;
        t.perms.addAll(List.of(perms));
        return t;
    }

    static Faction create(String name, int parent) {
        Faction f = new Faction();
        f.id = state.nextId++;
        f.name = name;
        f.parent = parent;
        f.color = FactionModel.COLORS[state.factions.size() % FactionModel.COLORS.length];
        f.emblem = parent == 0 ? "⚑" : "◆";
        if (parent == 0) {
            f.titles.add(title("Chef de faction", 0xE5484D, "membres.voir", "membres.ajouter", "membres.retirer", "membres.titres", "infos", "sous_factions", "documents", "ressources.voir", "ressources"));
            f.titles.add(title("Bras droit", 0xF5A524, "membres.voir", "membres.ajouter", "membres.retirer", "membres.titres", "infos", "sous_factions", "documents", "ressources.voir", "ressources"));
            f.titles.add(title("Responsable", 0xF2D14B, "membres.voir", "membres.ajouter", "membres.retirer", "membres.titres", "sous_factions", "ressources.voir"));
            f.titles.add(title("Officier", 0x3E8EF7, "membres.voir", "membres.ajouter"));
            f.titles.add(title("Membre", 0xB7BDC6, "membres.voir"));
            f.titles.add(title("Recrue", 0x8A8E95));
        } else {
            f.titles.add(title("Responsable", 0xF5A524, "membres.voir", "membres.ajouter", "membres.retirer", "membres.titres", "infos", "documents", "ressources.voir"));
            f.titles.add(title("Membre", 0xB7BDC6, "membres.voir"));
        }
        for (String[] c : FactionModel.CATS) {
            f.membres.put(c[0], true);
            boolean use = c[0].equals("portes") || c[0].equals("leviers") || c[0].equals("etablis") || c[0].equals("fours");
            f.faction.put(c[0], use);
            f.visiteurs.put(c[0], false);
        }
        state.factions.add(f);
        return f;
    }

    static void delete(Faction f) {
        for (Faction child : state.children(f.id)) delete(child);
        state.factions.remove(f);
        state.territories.removeIf(t -> t.faction == f.id);
    }

    /**
     * Ajoute (ou déplace) un membre. Un joueur n'est que dans une faction principale ; pour une sous-faction,
     * il doit être membre de sa faction principale ({@code force} : il y est ajouté avec le titre le plus bas).
     * @return un message d'erreur, ou null si c'est fait
     */
    static String addMember(Faction f, String uuid, String name, int titleId, boolean force) {
        if (f.members.containsKey(uuid)) return name + " est déjà membre.";
        if (f.members.size() >= MAX_MEMBERS) return "Trop de membres.";
        Faction main = f.parent == 0 ? f : state.faction(f.parent);
        if (main == null) return "Faction introuvable.";
        Faction current = state.mainOf(uuid);
        if (current != null && current != main) {
            if (!force) return name + " appartient déjà à une autre faction.";
            removeMember(current, uuid);
        }
        if (f != main && !main.members.containsKey(uuid)) {
            if (!force) return name + " doit d'abord rejoindre " + main.name + ".";
            main.members.put(uuid, new Member(name, main.titles.get(main.titles.size() - 1).id));
        }
        int t = f.title(titleId) != null ? titleId : f.titles.get(f.titles.size() - 1).id;
        f.members.put(uuid, new Member(name, t));
        return null;
    }

    /** Retire un membre ; quitter la faction principale fait aussi quitter ses sous-factions. */
    static void removeMember(Faction f, String uuid) {
        f.members.remove(uuid);
        if (f.parent == 0) for (Faction child : state.children(f.id)) child.members.remove(uuid);
    }

    /** UUID et nom d'un joueur d'après son pseudo (connecté, ou déjà venu sur le serveur). */
    static String[] lookup(String name) {
        if (server == null || name.isBlank()) return null;
        ServerPlayer online = server.getPlayerList().getPlayerByName(name.strip());
        if (online != null) return new String[] {online.getStringUUID(), online.getGameProfile().getName()};
        var cache = server.getProfileCache();
        if (cache == null) return null;
        Optional<GameProfile> profile = cache.get(name.strip());
        return profile.map(p -> new String[] {p.getId().toString(), p.getName()}).orElse(null);
    }

    static String clean(String text, int max) {
        String s = text == null ? "" : text.replace('\n', ' ').replace('§', ' ').strip();
        return s.length() > max ? s.substring(0, max) : s;
    }

    // --- Territoires et règles du monde ---------------------------------------------------------------

    /** Le territoire à cet endroit (le plus petit si plusieurs se chevauchent), sinon null. */
    public static Territory territoryAt(String dim, double x, double z) {
        Territory best = null;
        for (Territory t : state.territories) {
            if (!t.dim.equals(dim) || !t.contains(x, z)) continue;
            if (best == null || t.area() < best.area()) best = t;
        }
        return best;
    }

    /** Le joueur peut-il faire cette action (« poser », « coffres »…) à cet endroit ? */
    public static boolean allowed(ServerPlayer player, String dim, BlockPos pos, String cat) {
        FactionModel.Settings s = state.settings;
        if (s.adminsLibres && Staff.shown(player) == Grade.ADMINISTRATEUR) return true;
        if (s.creatifLibre && player.isCreative()) return true;
        Territory t = territoryAt(dim, pos.getX() + 0.5, pos.getZ() + 0.5);
        Faction owner = t == null ? null : state.faction(t.faction);
        if (owner == null || !owner.active) return s.sauvage.getOrDefault(cat, true);
        String uuid = player.getStringUUID();
        Map<String, Boolean> own = owner.joueurs.get(uuid);
        if (own != null && own.containsKey(cat)) return own.get(cat);
        Member m = owner.members.get(uuid);
        if (m != null) {
            Title title = owner.title(m.title);
            if (title != null && title.monde.containsKey(cat)) return title.monde.get(cat);
            return owner.membres.getOrDefault(cat, true);
        }
        if (owner.parent != 0) {
            Faction main = state.faction(owner.parent);
            if (main != null && main.members.containsKey(uuid)) return owner.faction.getOrDefault(cat, false);
        }
        return owner.visiteurs.getOrDefault(cat, false);
    }

    /** Nom de la faction qui possède cet endroit (pour le message d'interdiction). */
    public static String ownerName(String dim, BlockPos pos) {
        Territory t = territoryAt(dim, pos.getX() + 0.5, pos.getZ() + 0.5);
        Faction f = t == null ? null : state.faction(t.faction);
        return f == null ? null : f.name;
    }

    static Territory addTerritory(int faction, String dim, BlockPos a, BlockPos b) {
        Territory t = new Territory();
        t.id = state.nextId++;
        t.faction = faction;
        t.dim = dim;
        t.x1 = Math.min(a.getX(), b.getX());
        t.z1 = Math.min(a.getZ(), b.getZ());
        t.x2 = Math.max(a.getX(), b.getX());
        t.z2 = Math.max(a.getZ(), b.getZ());
        t.name = "Territoire " + (state.territoriesOf(faction).size() + 1);
        state.territories.add(t);
        return t;
    }

    /** La faction principale (active) du joueur, ou null — pour les documents des terminaux. */
    public static Faction mainFaction(String uuid) {
        Faction f = state.mainOf(uuid);
        return f != null && f.active ? f : null;
    }

    public static Faction byId(int id) {
        return state.faction(id);
    }

    /** Le joueur peut-il gérer les documents de cette faction ? */
    public static boolean canDocuments(Faction f, String uuid) {
        return f != null && can(f, uuid, "documents");
    }

    /** Toutes les factions actives, chaque principale suivie de ses sous-factions. */
    public static List<Faction> activeTree() {
        List<Faction> out = new ArrayList<>();
        for (Faction f : state.tree()) if (f.active) out.add(f);
        return out;
    }

    /** La faction principale d'une faction (elle-même si elle est principale). */
    public static Faction root(Faction f) {
        if (f == null || f.parent == 0) return f;
        return state.faction(f.parent);
    }

    /** Droit d'une faction (pour les autres systèmes : ressources…). */
    public static boolean has(Faction f, String uuid, String perm) {
        return f != null && can(f, uuid, perm);
    }

    /** Membre de cette faction, de sa principale ou d'une de ses sous-factions ? */
    public static boolean member(Faction f, String uuid) {
        Faction root = root(f);
        if (root == null) return false;
        if (root.members.containsKey(uuid)) return true;
        for (Faction sub : state.children(root.id)) if (sub.members.containsKey(uuid)) return true;
        return false;
    }

    static List<Faction> mains() {
        List<Faction> out = new ArrayList<>();
        for (Faction f : state.factions) if (f.parent == 0) out.add(f);
        return out;
    }

    static UUID uuid(String s) {
        try {
            return UUID.fromString(s);
        } catch (Exception e) {
            return null;
        }
    }
}
