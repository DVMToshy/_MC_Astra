package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.minecraft.core.component.DataComponentType;
import org.jetbrains.annotations.Nullable;

/**
 * Zones anti-spawn : des catégories créées dans Systèmes › Mob (« Ville », « Hôpital »…), chacune dit quels
 * monstres n'apparaissent pas. Le délimiteur de zone pose des zones de cette catégorie dans le monde
 * (2 coins, sur toute la hauteur). Seules les apparitions « naturelles » sont bloquées (nuit, grottes,
 * cages à monstres, patrouilles, renforts…), pas celles d'un admin (œuf, commande, « Faire apparaître »).
 */
public final class Zones {
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    /** Catégorie choisie sur le délimiteur. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> WAND_CATEGORY =
            COMPONENTS.registerComponentType("zone_categorie",
                    b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));
    /** Premier coin posé avec le délimiteur, en attendant le second. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<BlockPos>> WAND_CORNER =
            COMPONENTS.registerComponentType("zone_coin",
                    b -> b.persistent(BlockPos.CODEC).networkSynchronized(BlockPos.STREAM_CODEC));

    /**
     * Une catégorie de zones. {@code hostiles} / {@code passives} : les mobs hostiles / passifs de Minecraft peuvent
     * apparaître ; {@code blocked} : mobs du mod qui n'apparaissent pas, en entier (« pandoramc:rat ») ou pour une
     * seule variante (« pandoramc:rat#albinos ») ; {@code rate} : taux
     * d'apparition dans ces zones, en % (100 = normal, 0 = aucun, 300 = trois fois plus).
     */
    public record Category(int id, String name, int color, boolean hostiles, boolean passives, Set<String> blocked, int rate) {
        public boolean blocks(EntityType<?> type) {
            String key = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
            if (key.startsWith("minecraft:")) return type.getCategory() == MobCategory.MONSTER ? !hostiles : !passives;
            return blocked.contains(key);
        }

        /** Variantes de ce mob interdites ici (un bit par variante, dans l'ordre du menu). */
        public int blockedVariants(Mobs.Def d) {
            if (blocked.contains(mobKey(d))) return d.base(Mobs.VARIANTS);
            int mask = 0;
            for (int i = 0; i < d.variants().size(); i++) {
                if (blocked.contains(variantKey(d, d.variants().get(i)))) mask |= 1 << i;
            }
            return mask;
        }
    }

    /** Nom d'un mob du mod dans la liste des interdits. */
    public static String mobKey(Mobs.Def d) {
        return PandoraMC.MODID + ":" + d.id();
    }

    /** Nom d'une seule variante d'un mob du mod dans la liste des interdits. */
    public static String variantKey(Mobs.Def d, Mobs.Variant v) {
        return mobKey(d) + "#" + v.key();
    }

    public static final int RATE_MAX = 300;

    /** Mobs du mod bloqués par défaut dans une nouvelle catégorie : les monstres hostiles. */
    public static Set<String> defaultBlocked() {
        Set<String> set = new LinkedHashSet<>();
        for (Mobs.Def d : Mobs.DEFS) {
            if (d.type().get().getCategory() == MobCategory.MONSTER) set.add(PandoraMC.MODID + ":" + d.id());
        }
        return set;
    }

    /** Une zone posée : un rectangle de colonnes (toute la hauteur) dans une dimension. */
    public record Zone(int id, int category, String dim, int x1, int z1, int x2, int z2) {
        public boolean contains(double x, double z) {
            return x >= x1 && x < x2 + 1 && z >= z1 && z < z2 + 1;
        }
    }

    /** Couleurs proposées aux nouvelles catégories. */
    public static final int[] COLORS = {0xE5484D, 0x3DB46D, 0x3E8EF7, 0xF5A524, 0xA66EF0, 0x2EC4C4, 0xF06BAA, 0xB7BDC6};

    private static volatile List<Category> categories = List.of();
    private static volatile List<Zone> zones = List.of();
    private static int nextId = 1;
    /** Partout dans le monde : bloquer les monstres de Minecraft, et les autres créatures de Minecraft (animaux…). */
    private static volatile boolean vanillaMonsters = false, vanillaOthers = false;

    /** Appelé quand les zones changent (écran Mob ouvert). */
    public static Runnable listener = () -> {};

    private Zones() {}

    public static boolean vanillaMonsters() {
        return vanillaMonsters;
    }

    public static boolean vanillaOthers() {
        return vanillaOthers;
    }

    static void setVanilla(boolean monsters, boolean others) {
        vanillaMonsters = monsters;
        vanillaOthers = others;
    }

    public static List<Category> categories() {
        return categories;
    }

    public static List<Zone> zones() {
        return zones;
    }

    public static @Nullable Category category(int id) {
        for (Category c : categories) if (c.id() == id) return c;
        return null;
    }

    public static int count(int category) {
        int n = 0;
        for (Zone z : zones) if (z.category() == category) n++;
        return n;
    }

    /** Apparitions qu'une zone n'empêche pas : celles voulues par quelqu'un. */
    public static boolean blockable(MobSpawnType type) {
        return switch (type) {
            case COMMAND, SPAWN_EGG, BUCKET, BREEDING, CONVERSION, DISPENSER -> false;
            default -> true;
        };
    }

    /** Taux d'apparition (%) à cet endroit : le plus bas des zones qui le couvrent, 100 hors zone. */
    public static int rate(String dim, double x, double z) {
        int rate = -1;
        for (Zone zone : zones) {
            if (!zone.dim().equals(dim) || !zone.contains(x, z)) continue;
            Category c = category(zone.category());
            if (c != null) rate = rate < 0 ? c.rate() : Math.min(rate, c.rate());
        }
        return rate < 0 ? 100 : rate;
    }

    /** Ce monstre est-il interdit à cet endroit ? */
    public static boolean blocked(EntityType<?> type, String dim, double x, double z) {
        if ((vanillaMonsters || vanillaOthers) && BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace().equals("minecraft")) {
            boolean monster = type.getCategory() == MobCategory.MONSTER;
            if (monster ? vanillaMonsters : vanillaOthers) return true;
        }
        for (Zone zone : zones) {
            if (!zone.dim().equals(dim) || !zone.contains(x, z)) continue;
            Category c = category(zone.category());
            if (c != null && c.blocks(type)) return true;
        }
        return false;
    }

    /** Variantes de ce mob interdites à cet endroit (un bit par variante). */
    public static int blockedVariants(Mobs.Def d, String dim, double x, double z) {
        int mask = 0;
        for (Zone zone : zones) {
            if (!zone.dim().equals(dim) || !zone.contains(x, z)) continue;
            Category c = category(zone.category());
            if (c != null) mask |= c.blockedVariants(d);
        }
        return mask;
    }

    /** Ce mob-là, avec sa variante, est-il interdit là où il se trouve ? */
    public static boolean blocked(Mob mob) {
        String dim = mob.level().dimension().location().toString();
        if (blocked(mob.getType(), dim, mob.getX(), mob.getZ())) return true;
        if (!(mob instanceof Mobs.Custom custom) || custom.getVariant() < 0) return false;
        Mobs.Def d = Mobs.def(mob.getType());
        return d != null && (blockedVariants(d, dim, mob.getX(), mob.getZ()) >> custom.getVariant() & 1) != 0;
    }

    /** Aucune variante possible ici : toutes celles cochées dans le menu Mob sont interdites par les zones. */
    public static boolean noVariantLeft(EntityType<?> type, String dim, double x, double z) {
        Mobs.Def d = Mobs.def(type);
        return d != null && !d.variants().isEmpty() && (Mobs.get(d.id(), Mobs.VARIANTS) & ~blockedVariants(d, dim, x, z)) == 0;
    }

    // ---- modifications (serveur) ----

    static synchronized Zone addZone(int category, String dim, BlockPos a, BlockPos b) {
        Zone z = new Zone(nextId++, category, dim, Math.min(a.getX(), b.getX()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()), Math.max(a.getZ(), b.getZ()));
        List<Zone> next = new ArrayList<>(zones);
        next.add(z);
        zones = List.copyOf(next);
        return z;
    }

    static synchronized void removeZone(int id) {
        List<Zone> next = new ArrayList<>(zones);
        next.removeIf(z -> z.id() == id);
        zones = List.copyOf(next);
    }

    /** Remplace les catégories (envoyées par le menu) ; les zones d'une catégorie supprimée partent avec elle. */
    static synchronized void setCategories(String json) {
        List<Category> list = new ArrayList<>();
        try {
            JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
            for (JsonElement e : arr) {
                Category c = readCategory(e.getAsJsonObject());
                if (c.id() <= 0) c = new Category(nextId++, c.name(), c.color(), c.hostiles(), c.passives(), c.blocked(), c.rate());
                nextId = Math.max(nextId, c.id() + 1);
                list.add(c);
            }
        } catch (Exception ignored) {
            return;
        }
        categories = List.copyOf(list);
        List<Zone> next = new ArrayList<>(zones);
        next.removeIf(z -> category(z.category()) == null);
        zones = List.copyOf(next);
    }

    // ---- JSON ----

    public static synchronized void load(String json) {
        List<Category> cats = new ArrayList<>();
        List<Zone> list = new ArrayList<>();
        int max = 0;
        boolean vm = false, vo = false;
        if (json != null && !json.isBlank()) {
            try {
                JsonObject root = JsonParser.parseString(json).getAsJsonObject();
                vm = root.has("vanillaMonstres") && root.get("vanillaMonstres").getAsBoolean();
                vo = root.has("vanillaAutres") && root.get("vanillaAutres").getAsBoolean();
                for (JsonElement e : root.getAsJsonArray("categories")) {
                    Category c = readCategory(e.getAsJsonObject());
                    cats.add(c);
                    max = Math.max(max, c.id());
                }
                for (JsonElement e : root.getAsJsonArray("zones")) {
                    JsonObject o = e.getAsJsonObject();
                    Zone z = new Zone(o.get("id").getAsInt(), o.get("cat").getAsInt(), o.get("dim").getAsString(),
                            o.get("x1").getAsInt(), o.get("z1").getAsInt(), o.get("x2").getAsInt(), o.get("z2").getAsInt());
                    list.add(z);
                    max = Math.max(max, z.id());
                }
            } catch (Exception ignored) {
                // JSON abîmé : on garde ce qui a pu être lu.
            }
        }
        categories = List.copyOf(cats);
        zones = List.copyOf(list);
        nextId = max + 1;
        vanillaMonsters = vm;
        vanillaOthers = vo;
    }

    private static Category readCategory(JsonObject o) {
        String name = o.has("nom") ? o.get("nom").getAsString() : "Zone";
        if (name.length() > 32) name = name.substring(0, 32);
        int id = o.has("id") ? o.get("id").getAsInt() : 0;
        int color = o.has("couleur") ? o.get("couleur").getAsInt() & 0xFFFFFF : COLORS[0];
        boolean hostiles, passives;
        Set<String> blocked = new LinkedHashSet<>();
        if (o.has("bloques")) {
            hostiles = o.has("hostiles") && o.get("hostiles").getAsBoolean();
            passives = !o.has("passifs") || o.get("passifs").getAsBoolean();
            for (JsonElement m : o.getAsJsonArray("bloques")) blocked.add(m.getAsString());
        } else {
            // Ancien format (« tous » sauf / seulement « liste ») : on garde l'idée générale.
            Set<String> old = new LinkedHashSet<>();
            if (o.has("liste")) for (JsonElement m : o.getAsJsonArray("liste")) old.add(m.getAsString());
            boolean all = !o.has("tous") || o.get("tous").getAsBoolean();
            hostiles = !all;
            passives = true;
            if (all) {
                for (String k : defaultBlocked()) if (!old.contains(k)) blocked.add(k);
            } else {
                for (String k : old) if (!k.startsWith("minecraft:")) blocked.add(k);
            }
        }
        int rate = o.has("taux") ? Math.max(0, Math.min(RATE_MAX, o.get("taux").getAsInt())) : 100;
        return new Category(id, name, color, hostiles, passives, Set.copyOf(blocked), rate);
    }

    public static JsonObject categoryJson(Category c) {
        JsonObject o = new JsonObject();
        o.addProperty("id", c.id());
        o.addProperty("nom", c.name());
        o.addProperty("couleur", c.color());
        o.addProperty("hostiles", c.hostiles());
        o.addProperty("passifs", c.passives());
        JsonArray l = new JsonArray();
        for (String s : c.blocked()) l.add(s);
        o.add("bloques", l);
        o.addProperty("taux", c.rate());
        return o;
    }

    public static String categoriesJson(List<Category> list) {
        JsonArray arr = new JsonArray();
        for (Category c : list) arr.add(categoryJson(c));
        return arr.toString();
    }

    public static String json() {
        JsonObject root = new JsonObject();
        root.addProperty("vanillaMonstres", vanillaMonsters);
        root.addProperty("vanillaAutres", vanillaOthers);
        JsonArray cats = new JsonArray();
        for (Category c : categories) cats.add(categoryJson(c));
        root.add("categories", cats);
        JsonArray arr = new JsonArray();
        for (Zone z : zones) {
            JsonObject o = new JsonObject();
            o.addProperty("id", z.id());
            o.addProperty("cat", z.category());
            o.addProperty("dim", z.dim());
            o.addProperty("x1", z.x1());
            o.addProperty("z1", z.z1());
            o.addProperty("x2", z.x2());
            o.addProperty("z2", z.z2());
            arr.add(o);
        }
        root.add("zones", arr);
        return root.toString();
    }
}
