package fr.pandoramc.armes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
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
 *   Chaque pièce = un nom (« Glissière »), l'item demandé (« Tôle d'acier »), les morceaux (os) du modèle 3D de l'arme
 *   qu'elle représente, les pièces à poser avant elle et si elle demande un serrage. Le joueur emboîte les pièces une à
 *   une sur la silhouette de l'arme (montage pièce par pièce).</li>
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
    /** Index dans {@code mods} : points d'un serrage parfait, d'un serrage raté, et de chaque pièce mal posée. */
    public static final int MOD_PARFAIT = 4, MOD_RATE = 5, MOD_ERREUR = 6;
    private static final int[] MODS_DEFAUT = {6, 0, -7, -15, 3, -12, -2};
    /** Montage tenté sur une table où cette arme ne se fabrique pas. */
    public static final String MAUVAISE_TABLE = "Cette table n'est pas adaptée à la fabrication de cette arme.";
    /** Erreurs de pose comptées au plus (le client les envoie, le serveur les borne). */
    public static final int MAX_ERREURS = 50;

    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    /** État d'une pièce (neuf, bon, use, abime). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> ETAT =
            COMPONENTS.registerComponentType("etat", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));
    /** Craft d'un plan d'arme (vide = plan encore plié). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> PLAN =
            COMPONENTS.registerComponentType("plan_arme", b -> b.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    /**
     * Une pièce : son nom, l'item demandé, les os du modèle TaCZ qu'elle dessine (avec leurs sous-os), les pièces
     * (index) à poser avant elle, et si elle demande un serrage.
     */
    public record Part(String nom, String item, List<String> os, List<Integer> apres, boolean serrage) {
    }

    /**
     * Un craft d'arme. {@code gun} = identifiant TaCZ (« tacz:ak47 »).
     * {@code tables} : les tables où cette arme peut être montée (vide = toutes).
     * {@code epaves}, {@code ferraille} : armes détruites et ferrailles rendues quand le montage est raté
     * ({@link Epaves#AUTO} : la ferraille dépend de la taille de l'arme).
     * {@code rarete} : rareté du plan s'il est trouvé (loot). {@code difficile} : pas de silhouette de l'arme pendant le
     * montage, il faut savoir où va chaque pièce.
     */
    public record Craft(String id, String nom, String gun, int base, int temps, String source, List<Part> parts, String rarete,
                        boolean difficile, List<String> tables, int epaves, int ferraille) {
        public Craft(String id, String nom, String gun, int base, int temps, String source, List<Part> parts) {
            this(id, nom, gun, base, temps, source, parts, "commune", false, List.of(), 1, Epaves.AUTO);
        }

        /** Cette arme se monte-t-elle sur cette table ? */
        public boolean surTable(String table) {
            return tables.isEmpty() || tables.contains(table);
        }

        /** Noms des tables où elle se monte (« n'importe quel établi » si toutes). */
        public String nomsTables() {
            return tables.isEmpty() ? "n'importe quel établi d'armes"
                    : String.join(", ", tables.stream().map(ArmurierBlock::nom).toList());
        }
    }

    /** Rareté d'un plan trouvé : un nom et un taux (plus il est haut, plus les plans de cette rareté sortent). */
    public record Rarete(String id, String nom, int taux) {
    }

    public static final int MAX_RARETES = 8;
    public static final List<Rarete> RARETES_DEFAUT = List.of(new Rarete("commune", "Commune", 60),
            new Rarete("peu_commune", "Peu commune", 30), new Rarete("rare", "Rare", 10));
    /** Couleurs des raretés, dans l'ordre de la liste. */
    public static final int[] RARETE_COULEURS = {0xCFD6DF, 0x7FD18B, 0x6FA8FF, 0xC48BFF, 0xF2C14E, 0xF29A8B, 0x5FD3D3, 0xE8B65C};

    /** Tous les crafts, les points (4 états, puis serrage parfait et serrage raté) et les raretés des plans trouvés. */
    public record State(List<Craft> crafts, int[] mods, List<Rarete> raretes) {
        public State(List<Craft> crafts, int[] mods) {
            this(crafts, mods, RARETES_DEFAUT);
        }
    }

    /** Rareté du craft (la première de la liste si la sienne n'existe plus). */
    public static Rarete rarete(Craft c) {
        List<Rarete> l = state.raretes();
        for (Rarete r : l) if (r.id().equals(c.rarete())) return r;
        return l.isEmpty() ? RARETES_DEFAUT.get(0) : l.get(0);
    }

    public static int rareteCouleur(Craft c) {
        int i = state.raretes().indexOf(rarete(c));
        return 0xFF000000 | RARETE_COULEURS[Math.max(0, i) % RARETE_COULEURS.length];
    }

    // avant « state » : defaults() s'en sert pendant l'initialisation de la classe
    private static final int[] NONE = {};
    private static volatile State state = defaults();
    /** Côté client : plans appris par le joueur. */
    private static volatile Set<String> knownClient = Set.of();
    /** Côté serveur : plans appris, par joueur. */
    private static final Map<UUID, Set<String>> KNOWN = new HashMap<>();
    /** Côté serveur : assemblages en cours (début, en ticks). */
    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private record Pending(String craft, BlockPos pos, long start) {
    }

    /** Côté client, branchés par l'interface. */
    public static Runnable listener = () -> {};
    public static Consumer<BlockPos> opener = p -> {};
    public static Consumer<ResultPayload> onResult = r -> {};
    /** Client : ouvre un plan d'arme tenu en main (déplié devant soi). */
    public static Consumer<InteractionHand> openPlan = h -> {};

    private Armurerie() {
    }

    public static void register(IEventBus modBus) {
        COMPONENTS.register(modBus);
        modBus.addListener(Armurerie::registerPayloads);
    }

    public static State state() {
        return state;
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
        return taux(c, etats, null, 0);
    }

    /**
     * {@code serrages} : par pièce, 0 = rien, 1 = correct, 2 = parfait, 3 = raté (null = aucun). {@code erreurs} :
     * pièces mal posées (mauvais endroit ou mauvais ordre).
     */
    public static int taux(Craft c, int[] etats, int[] serrages, int erreurs) {
        int t = c.base() + erreurs * mod(MOD_ERREUR);
        for (int e : etats) t += mod(e);
        if (serrages != null) for (int i = 0; i < serrages.length && i < c.parts().size(); i++) {
            if (!c.parts().get(i).serrage()) continue;
            if (serrages[i] == 2) t += mod(MOD_PARFAIT);
            if (serrages[i] == 3) t += mod(MOD_RATE);
        }
        return Math.max(0, Math.min(100, t));
    }

    // ---- valeurs par défaut (les 4 armes de la maquette, faites avec les items existants) ----

    private static Part p(String nom, String item, String os, int[] apres, boolean serrage) {
        List<Integer> a = new ArrayList<>();
        if (apres != null) for (int x : apres) a.add(x);
        return new Part(nom, "pandoramc:" + item, List.of(os.split(",")), List.copyOf(a), serrage);
    }


    private static Craft m9() {
        return new Craft("pistolet_m9", "Pistolet M9", "tacz:m9a4", 68, 45, "base", List.of(
                p("Carcasse", "carcasse_d_arme", "lower_base", NONE, false),
                p("Détente", "mecanisme_de_detente", "trigger", new int[]{0}, false),
                p("Chien", "chien_d_arme", "hammer", new int[]{0}, false),
                p("Arrêtoir de culasse", "arretoir_et_surete", "slide_release,mag_release", new int[]{0}, false),
                p("Plaquettes de crosse", "poignee_d_arme", "grip", new int[]{0}, false),
                p("Canon", "canon_de_pistolet", "barrel", new int[]{0}, true),
                p("Glissière", "glissiere", "slide_base,strips", new int[]{1, 2, 5}, true),
                p("Sûreté", "arretoir_et_surete", "safety", new int[]{6}, false),
                p("Organes de visée", "organes_de_visee", "iron_sight", new int[]{6}, false),
                p("Chargeur", "chargeur_de_pistolet", "mag_standard", new int[]{6}, false)));
    }

    private static State defaults() {
        List<Craft> list = new ArrayList<>();
        list.add(new Craft("pistolet", "Pistolet 9 mm", "tacz:glock_17", 70, 40, "base", List.of(
                p("Carcasse", "carcasse_d_arme", "grip_lower,deco", NONE, false),
                p("Mécanisme de détente", "mecanisme_de_detente", "trigger", new int[]{0}, false),
                p("Canon", "canon_de_pistolet", "barrel", new int[]{0}, true),
                p("Glissière", "glissiere", "slide_base,latter", new int[]{1, 2}, true),
                p("Organes de visée", "organes_de_visee", "iron_sight", new int[]{3}, false),
                p("Chargeur", "chargeur_de_pistolet", "mag_standard", new int[]{3}, false))));
        list.add(m9());
        list.add(new Craft("revolver", "Revolver .357", "tacz:rhino357", 66, 50, "loot", List.of(
                p("Carcasse", "carcasse_d_arme", "gun_body", NONE, false),
                p("Crosse", "poignee_d_arme", "grip", new int[]{0}, false),
                p("Mécanisme de détente", "mecanisme_de_detente", "trigger", new int[]{0}, false),
                p("Chien", "chien_d_arme", "hammer", new int[]{0}, false),
                p("Barillet", "barillet", "cylinder_crane", new int[]{0}, true),
                p("Canon", "canon_de_pistolet", "barrel", new int[]{0}, true),
                p("Hausse et verrou", "organes_de_visee", "rear_sight,cylinder_release", new int[]{4, 5}, false))));
        list.add(new Craft("pompe", "Fusil à pompe", "tacz:m870", 58, 70, "loot", List.of(
                p("Boîte de culasse", "carcasse_d_arme", "body,panel,screw", NONE, false),
                p("Crosse", "crosse_en_bois", "stock", new int[]{0}, false),
                p("Mécanisme de détente", "mecanisme_de_detente", "trigger,safety,safety2", new int[]{0}, false),
                p("Canon long", "canon_d_arme", "barrel,sight", new int[]{0}, true),
                p("Tube magasin", "tube_magasin", "magazine", new int[]{3}, false),
                p("Pompe", "pompe_de_fusil", "slide2", new int[]{4}, true))));
        list.add(new Craft("assaut", "Fusil d'assaut", "tacz:ak47", 40, 120, "pnj", List.of(
                p("Carcasse", "carcasse_d_arme", "lower2", NONE, false),
                p("Crosse et poignée", "crosse_ak", "oem_stock_heavy,grip2", new int[]{0}, false),
                p("Mécanisme de détente", "mecanisme_de_detente", "trigger2,safety3", new int[]{0}, false),
                p("Canon", "canon_d_arme", "barrel4,muzzle_default,iron_sight4", new int[]{0}, true),
                p("Tube à gaz", "tube_a_gaz", "gastube", new int[]{3}, false),
                p("Garde-main et hausse", "garde_main_ak", "iron_sight3", new int[]{4}, false),
                p("Couvercle et culasse", "couvre_culasse_ak", "upper2,bolt", new int[]{2, 3}, true),
                p("Chargeur", "chargeur_ak", "mag_standard", new int[]{6}, false))));
        return new State(List.copyOf(list), MODS_DEFAUT.clone());
    }

    /**
     * Ancienne sauvegarde (pièces posées sur le plan bleu, sans os) : les crafts des armes par défaut reprennent leurs
     * nouvelles pièces, et le Pistolet M9 est ajouté.
     */
    private static State migrate(State old) {
        State def = defaults();
        List<Craft> out = new ArrayList<>();
        boolean hasM9 = false;
        for (Craft c : old.crafts()) {
            if (c.gun().equals("tacz:m9a4")) hasM9 = true;
            boolean noBones = c.parts().stream().allMatch(p -> p.os().isEmpty());
            Craft d = null;
            for (Craft x : def.crafts()) if (x.gun().equals(c.gun())) d = x;
            out.add(noBones && d != null ? new Craft(c.id(), c.nom(), c.gun(), c.base(), c.temps(), c.source(), d.parts(), c.rarete(), c.difficile(), c.tables(),
                    c.epaves(), c.ferraille()) : c);
        }
        if (!hasM9 && out.size() < MAX_CRAFTS && craftIn(out, "pistolet_m9") == null) out.add(m9());
        return new State(List.copyOf(out), old.mods(), old.raretes());
    }

    /**
     * Sauvegarde d'avant les vraies pièces d'armes : les matériaux mis par défaut (plaque de fer, engrenage…) deviennent la
     * pièce correspondante. Un item choisi par un administrateur n'est pas touché.
     */
    private static void vraiesPieces(CompoundTag tag) {
        ListTag crafts = tag.getList("Crafts", Tag.TAG_COMPOUND);
        for (int i = 0; i < crafts.size(); i++) {
            ListTag parts = crafts.getCompound(i).getList("Pieces", Tag.TAG_COMPOUND);
            for (int j = 0; j < parts.size(); j++) {
                CompoundTag pt = parts.getCompound(j);
                String piece = vraiePiece(pt.getString("Nom").toLowerCase(Locale.ROOT), pt.getString("Item"), pt.getList("Os", Tag.TAG_STRING));
                if (piece != null) pt.putString("Item", "pandoramc:" + piece);
            }
        }
    }

    /** Sauvegarde d'avant les pièces par famille d'armes : les pièces générales deviennent celles de l'arme (AK, pompe…). */
    private static void piecesPrecises(CompoundTag tag) {
        ListTag crafts = tag.getList("Crafts", Tag.TAG_COMPOUND);
        for (int i = 0; i < crafts.size(); i++) {
            CompoundTag ct = crafts.getCompound(i);
            String gun = ct.getString("Arme"), type = Tacz.loaded() ? TaczGuns.type(gun) : "";
            ListTag parts = ct.getList("Pieces", Tag.TAG_COMPOUND);
            for (int j = 0; j < parts.size(); j++) {
                CompoundTag pt = parts.getCompound(j);
                pt.putString("Item", PiecesArmes.precise(gun, type, pt.getString("Nom"), pt.getString("Item")));
            }
        }
    }

    private static String vraiePiece(String nom, String item, ListTag os) {
        return switch (item) {
            case "pandoramc:plaque_de_fer" -> nom.contains("carcasse") ? "carcasse_d_arme" : nom.contains("pompe") ? "garde_main" : null;
            case "pandoramc:engrenage" -> nom.contains("détente") ? "mecanisme_de_detente" : null;
            case "pandoramc:tole_d_acier" -> nom.contains("boîte de culasse") ? "carcasse_d_arme"
                    : nom.contains("glissière") || nom.contains("culasse") ? "glissiere" : null;
            case "pandoramc:crosse_d_arme" -> nom.contains("garde-main") || nom.contains("pompe") ? "garde_main"
                    : nom.startsWith("poignée") || nom.startsWith("plaquettes") || nom.equals("crosse") && os.size() == 1 && os.getString(0).equals("grip")
                    ? "poignee_d_arme" : null;
            case "pandoramc:roulement_a_billes" -> nom.contains("barillet") ? "barillet" : null;
            case "pandoramc:chute_de_tole" -> nom.contains("chargeur") ? "chargeur_vide" : null;
            case "pandoramc:vis" -> nom.contains("visée") || nom.contains("hausse") ? "organes_de_visee" : null;
            default -> null;
        };
    }

    private static Craft craftIn(List<Craft> list, String id) {
        for (Craft c : list) if (c.id().equals(id)) return c;
        return null;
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
            ct.putString("Rarete", c.rarete());
            ct.putBoolean("Difficile", c.difficile());
            ListTag tables = new ListTag();
            for (String t : c.tables()) tables.add(StringTag.valueOf(t));
            ct.put("Tables", tables);
            ct.putInt("Epaves", c.epaves());
            ct.putInt("Ferraille", c.ferraille());
            ListTag parts = new ListTag();
            for (Part p : c.parts()) {
                CompoundTag pt = new CompoundTag();
                pt.putString("Nom", p.nom());
                pt.putString("Item", p.item());
                ListTag os = new ListTag();
                for (String o : p.os()) os.add(StringTag.valueOf(o));
                pt.put("Os", os);
                pt.putIntArray("Apres", p.apres().stream().mapToInt(Integer::intValue).toArray());
                pt.putBoolean("Serrage", p.serrage());
                parts.add(pt);
            }
            ct.put("Pieces", parts);
            list.add(ct);
        }
        tag.put("Crafts", list);
        tag.putIntArray("Etats", s.mods());
        ListTag rl = new ListTag();
        for (Rarete r : s.raretes()) {
            CompoundTag rt = new CompoundTag();
            rt.putString("Id", r.id());
            rt.putString("Nom", r.nom());
            rt.putInt("Taux", r.taux());
            rl.add(rt);
        }
        tag.put("Raretes", rl);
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
        List<String> toutes = ArmurierBlock.tables();
        ListTag list = tag.getList("Crafts", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && crafts.size() < MAX_CRAFTS; i++) {
            CompoundTag ct = list.getCompound(i);
            String id = cut(ct.getString("Id"), 40);
            if (id.isEmpty() || !ids.add(id)) continue;
            List<Part> parts = new ArrayList<>();
            ListTag pl = ct.getList("Pieces", Tag.TAG_COMPOUND);
            for (int j = 0; j < pl.size() && parts.size() < MAX_PARTS; j++) {
                CompoundTag pt = pl.getCompound(j);
                List<String> os = new ArrayList<>();
                ListTag ol = pt.getList("Os", Tag.TAG_STRING);
                for (int k = 0; k < ol.size() && os.size() < 128; k++) {
                    String o = cut(ol.getString(k), 64);
                    if (!o.isEmpty() && !os.contains(o)) os.add(o);
                }
                List<Integer> apres = new ArrayList<>();
                for (int a : pt.getIntArray("Apres")) if (a >= 0 && a < MAX_PARTS && a != parts.size() && !apres.contains(a)) apres.add(a);
                parts.add(new Part(cut(pt.getString("Nom"), 40), cut(pt.getString("Item"), 120), List.copyOf(os), List.copyOf(apres),
                        pt.getBoolean("Serrage")));
            }
            // une pièce ne peut attendre qu'une pièce qui existe
            for (int k = 0; k < parts.size(); k++) {
                Part q = parts.get(k);
                int n = parts.size();
                List<Integer> ok = q.apres().stream().filter(a -> a < n).toList();
                if (ok.size() != q.apres().size()) parts.set(k, new Part(q.nom(), q.item(), q.os(), ok, q.serrage()));
            }
            String source = ct.getString("Source");
            if (!List.of(SOURCES).contains(source)) source = "base";
            String rar = cut(ct.getString("Rarete"), 16);
            // seulement des tables qui existent ; toutes cochées (ou plus aucune) = toutes
            List<String> tables = new ArrayList<>();
            ListTag tl = ct.getList("Tables", Tag.TAG_STRING);
            for (String t : toutes) for (int k = 0; k < tl.size(); k++) if (tl.getString(k).equals(t)) {
                tables.add(t);
                break;
            }
            if (tables.size() == toutes.size()) tables.clear();
            crafts.add(new Craft(id, cut(ct.getString("Nom"), 40), cut(ct.getString("Arme"), 120),
                    clamp(ct.getInt("Base"), 0, 100), clamp(ct.getInt("Temps"), 0, 3600), source, List.copyOf(parts),
                    rar.isEmpty() ? "commune" : rar, ct.getBoolean("Difficile"), List.copyOf(tables),
                    ct.contains("Epaves") ? clamp(ct.getInt("Epaves"), 0, Epaves.MAX_EPAVES) : 1,
                    ct.contains("Ferraille") ? clamp(ct.getInt("Ferraille"), Epaves.AUTO, Epaves.MAX_FERRAILLE) : Epaves.AUTO));
        }
        int[] m = tag.getIntArray("Etats");
        int[] mods = new int[MODS_DEFAUT.length];
        for (int i = 0; i < mods.length; i++) mods[i] = i < m.length ? clamp(m[i], -100, 100) : MODS_DEFAUT[i];
        // ancienne sauvegarde (6 valeurs) restée sur l'ancien « serrage raté » par défaut (-5) : nouvelle valeur, plus dure
        if (m.length == 6 && m[MOD_RATE] == -5) mods[MOD_RATE] = MODS_DEFAUT[MOD_RATE];
        List<Rarete> raretes = new ArrayList<>();
        Set<String> rids = new HashSet<>();
        ListTag rl = tag.getList("Raretes", Tag.TAG_COMPOUND);
        for (int i = 0; i < rl.size() && raretes.size() < MAX_RARETES; i++) {
            CompoundTag rt = rl.getCompound(i);
            String rid = cut(rt.getString("Id"), 16);
            if (rid.isEmpty() || !rids.add(rid)) continue;
            String nom = cut(rt.getString("Nom"), 24);
            raretes.add(new Rarete(rid, nom.isEmpty() ? "Rareté" : nom, clamp(rt.getInt("Taux"), 1, 100)));
        }
        if (raretes.isEmpty()) raretes.addAll(RARETES_DEFAUT);
        return new State(List.copyOf(crafts), mods, List.copyOf(raretes));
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
        tag.putBoolean("Pieces3D", true);
        tag.putBoolean("VraiesPieces", true);
        tag.putBoolean("PiecesPrecises", true);
        CompoundTag known = new CompoundTag();
        KNOWN.forEach((uuid, set) -> {
            ListTag l = new ListTag();
            for (String x : set) l.add(StringTag.valueOf(x));
            known.put(uuid.toString(), l);
        });
        tag.put("Connus", known);
        d.tag = tag;
        d.setDirty();
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        CompoundTag tag = Data.get(event.getServer()).tag;
        PENDING.clear();
        KNOWN.clear();
        if (tag.getBoolean("Init")) {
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
            boolean anciennes = !tag.getBoolean("PiecesPrecises");
            if (!tag.getBoolean("VraiesPieces")) vraiesPieces(tag);
            if (anciennes) piecesPrecises(tag);
            state = read(tag);
            if (!tag.getBoolean("Pieces3D")) state = migrate(state);
            if (anciennes) save(event.getServer());
        } else {
            state = defaults();
            save(event.getServer());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        state = defaults();
        PENDING.clear();
        KNOWN.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new StatePayload(write(state)));
            sendKnown(player);
        }
    }

    // ---- plans connus ----

    /** Le joueur connaît-il ce plan ? Oui s'il est « de base », en créatif, ou s'il l'a appris (marche des deux côtés). */
    public static boolean knows(Player player, Craft c) {
        if (c.source().equals("base")) return true;
        if (player.level().isClientSide) return knownClient.contains(c.id());
        return KNOWN.getOrDefault(player.getUUID(), Set.of()).contains(c.id());
    }

    private static void sendKnown(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new KnownPayload(List.copyOf(KNOWN.getOrDefault(player.getUUID(), Set.of()))));
    }

    /** Apprend un plan. false s'il était déjà connu. */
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

    /**
     * Plan vierge déplié : on tire d'abord une rareté selon les taux (parmi celles qui ont au moins un plan « loot »),
     * puis un plan de cette rareté au hasard, de préférence un que le joueur ne connaît pas.
     */
    static Craft drawLootPlan(ServerPlayer player) {
        RandomSource random = player.getRandom();
        List<Rarete> pool = new ArrayList<>();
        int total = 0;
        for (Rarete r : state.raretes()) {
            boolean has = false;
            for (Craft c : state.crafts()) if (c.source().equals("loot") && rarete(c).equals(r)) has = true;
            if (has) {
                pool.add(r);
                total += r.taux();
            }
        }
        if (pool.isEmpty()) return null;
        int roll = random.nextInt(total);
        Rarete pick = pool.get(pool.size() - 1);
        for (Rarete r : pool) {
            roll -= r.taux();
            if (roll < 0) {
                pick = r;
                break;
            }
        }
        List<Craft> loot = new ArrayList<>(), unknown = new ArrayList<>();
        for (Craft c : state.crafts()) {
            if (!c.source().equals("loot") || !rarete(c).equals(pick)) continue;
            loot.add(c);
            if (!knows(player, c)) unknown.add(c);
        }
        List<Craft> list = unknown.isEmpty() ? loot : unknown;
        return list.get(random.nextInt(list.size()));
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
    /** Serveur → client : plans appris par le joueur. */
    public record KnownPayload(List<String> ids) implements CustomPacketPayload {
        public static final Type<KnownPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_connus"));
        public static final StreamCodec<FriendlyByteBuf, KnownPayload> STREAM_CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(MAX_CRAFTS * 4)), KnownPayload::ids, KnownPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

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
     * Client → serveur : montage. {@code phase} 0 = le joueur commence à monter l'arme, 1 = toutes les pièces sont posées.
     * {@code slots} = case d'inventaire de chaque pièce, dans l'ordre du craft ; {@code serrages} = résultat des
     * serrages (0 rien, 1 correct, 2 parfait, 3 raté).
     */
    public record AssemblePayload(String craft, BlockPos pos, int phase, List<Integer> slots, List<Integer> serrages, int erreurs) implements CustomPacketPayload {
        public static final Type<AssemblePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "armurerie_assembler"));
        public static final StreamCodec<FriendlyByteBuf, AssemblePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), AssemblePayload::craft, BlockPos.STREAM_CODEC, AssemblePayload::pos,
                ByteBufCodecs.VAR_INT, AssemblePayload::phase, ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_PARTS)), AssemblePayload::slots,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_PARTS)), AssemblePayload::serrages,
                ByteBufCodecs.VAR_INT, AssemblePayload::erreurs, AssemblePayload::new);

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
        Montage.registerPayloads(r);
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
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (p.action().equals("apprendre")) {
                learnFromHand(player, p.arg().equals("autre") ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
                return;
            }
            if (!ItemEditsNetwork.canEdit(player)) return;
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

    /** Le joueur apprend le plan qu'il tient : le plan disparaît, l'arme apparaît à l'établi d'armes. */
    private static void learnFromHand(ServerPlayer player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof PlanItem)) return;
        Craft c = craft(stack.get(PLAN.get()));
        if (c == null) {
            player.displayClientMessage(Component.literal("Ce plan est devenu illisible."), true);
            return;
        }
        if (!learn(player, c)) {
            player.displayClientMessage(Component.literal("Tu connais déjà ce plan."), true);
            return;
        }
        if (!player.getAbilities().instabuild) stack.shrink(1);
        player.level().playSound(null, player.blockPosition(), SoundEvents.BOOK_PUT, SoundSource.PLAYERS, 0.8F, 1.0F);
        player.displayClientMessage(Component.literal("Plan appris : " + c.nom() + ". Se monte sur " + c.nomsTables() + "."), true);
    }

    private static void refuse(ServerPlayer player, String text) {
        PacketDistributor.sendToPlayer(player, new ResultPayload(0, cut(text, 250)));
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
        if (!c.surTable(ArmurierBlock.id(player.level().getBlockState(pos).getBlock()))) {
            refuse(player, MAUVAISE_TABLE);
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
                Montage.stop(player);
                return;
            }
            long now = player.server.getTickCount();
            if (p.phase() == 0) {
                if (Montage.occupe(player, p.pos())) {
                    refuse(player, "Quelqu'un travaille déjà sur cet établi.");
                    return;
                }
                Montage.start(player, p.pos().immutable(), c);
                PENDING.put(player.getUUID(), new Pending(c.id(), p.pos().immutable(), now));
                player.level().playSound(null, p.pos(), SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.6F, 1.2F);
                PacketDistributor.sendToPlayer(player, new ResultPayload(1, ""));
                return;
            }
            Pending pending = PENDING.remove(player.getUUID());
            Montage.stop(player);
            if (pending == null || !pending.craft().equals(c.id()) || !pending.pos().equals(p.pos())
                    || now - pending.start() < c.parts().size() * 10L) {
                refuse(player, "Le montage a été interrompu.");
                return;
            }
            int[] serrages = new int[c.parts().size()];
            for (int i = 0; i < serrages.length && i < p.serrages().size(); i++) serrages[i] = Math.max(0, Math.min(3, p.serrages().get(i)));
            finish(player, c, p.slots(), etats, serrages, Math.max(0, Math.min(MAX_ERREURS, p.erreurs())));
        });
    }

    private static void finish(ServerPlayer player, Craft c, List<Integer> slots, int[] etats, int[] serrages, int erreurs) {
        Inventory inv = player.getInventory();
        List<ItemStack> taken = new ArrayList<>();
        for (int slot : slots) {
            ItemStack stack = inv.getItem(slot);
            taken.add(stack.copyWithCount(1));
            stack.shrink(1);
        }
        inv.setChanged();
        int taux = taux(c, etats, serrages, erreurs);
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
            List<String> restes = new ArrayList<>();
            for (ItemStack s : Epaves.restes(c)) {
                restes.add(s.getCount() + " × " + s.getHoverName().getString());
                while (!s.isEmpty()) inv.placeItemBackInInventory(s.split(s.getMaxStackSize()));
            }
            player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 0.8F, 0.8F);
            PacketDistributor.sendToPlayer(player, new ResultPayload(3, "La pièce « " + c.parts().get(lost).nom()
                    + " » s'est brisée. Les autres te reviennent" + (restes.isEmpty() ? "." : ", avec " + String.join(" et ", restes) + ".")));
        }
    }
}
