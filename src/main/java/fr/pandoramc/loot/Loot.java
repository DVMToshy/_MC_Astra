package fr.pandoramc.loot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Système Loot : des catégories créées en jeu (menu Systèmes › Loot). Chaque catégorie a ses items
 * (chance en %, quantité), les blocs qu'on fouille au clic droit, le temps pour dévoiler une case et le nombre de cases
 * du coffre. Les cases qui ne reçoivent pas de loot sont remplies de Poussière.
 * De base il n'y a AUCUNE catégorie (Ethan).
 */
public final class Loot {
    public static final ResourceLocation DUST = ResourceLocation.fromNamespaceAndPath("pandoramc", "poussiere");
    public static final int MIN_SLOTS = 3, MAX_SLOTS = 18;
    /** Temps pour dévoiler une case du coffre, en dixièmes de seconde. */
    public static final int MIN_REVEAL = 3, MAX_REVEAL = 100;

    public record Entry(String item, int pct, int min, int max) {}

    public record Category(String id, String name, int color, int rollsMin, int rollsMax, int reveal, int slotsMin, int slots,
                           int respawn, boolean nouveauCode, List<String> blocks, List<Entry> items) {}

    /** Catégorie toujours présente : le loot des coffres énigmes qu'aucune autre catégorie n'a pris. */
    public static final String ENIGME = "enigme";

    /**
     * Récolte de carburant (Systèmes › Loot › Carburant) : sur ce bloc, un jerrican vide se remplit (20 L).
     * litres = réserve du bloc ; minutes = temps pour qu'une réserve vide redevienne pleine ;
     * outil = "pompe" (pompe à main en main + jerrican vide sur soi) ou "jerrican" (jerrican vide en main) ;
     * qte = mini-jeu : "pompe", "vanne" ou "aucun" (rempli tout de suite) ;
     * stockage = ne se recharge pas tout seul : vide quand on le pose, on le remplit en y versant des jerricans pleins.
     */
    public record Fuel(String block, int litres, int minutes, String outil, String qte, boolean stockage) {}

    public static final List<String> OUTILS = List.of("pompe", "jerrican"), QTES = List.of("pompe", "vanne", "aucun");
    public static final int MAX_LITRES = 10000, MAX_MINUTES = 10080;

    /** Réglages par défaut tant que l'admin n'a rien enregistré (draisine, cuve : valeurs de leur JSON). */
    public static java.util.function.Supplier<List<Fuel>> fuelDefaults = List::of;

    private static volatile List<Fuel> fuel = List.of();
    private static volatile Map<String, Fuel> fuelByBlock = Map.of();

    /** Catégories actuelles (serveur : la sauvegarde ; client : la copie envoyée par le serveur). */
    private static volatile List<Category> categories = List.of();
    /** Bloc → catégorie, pour savoir vite si un clic droit lance une fouille. */
    private static volatile Map<String, Category> byBlock = Map.of();

    /** Appelé quand les catégories changent (écran Loot ouvert). */
    public static Runnable listener = () -> {};

    private Loot() {}

    public static List<Category> categories() {
        return categories;
    }

    public static @Nullable Category forBlock(Block block) {
        if (fr.pandoramc.content.Enigmes.est(block)) {
            // Même loot pour la version ouverte (celle qu'on voit pendant la fouille) que pour la version fermée.
            if (!fr.pandoramc.content.Enigmes.estFerme(block)) block = BuiltInRegistries.BLOCK.get(((fr.pandoramc.content.ContentDoorBlock) block).door().partner());
            Category c = byBlock.get(BuiltInRegistries.BLOCK.getKey(block).toString());
            return c != null ? c : categories.stream().filter(x -> x.id().equals(ENIGME)).findFirst().orElse(null);
        }
        return byBlock.get(BuiltInRegistries.BLOCK.getKey(block).toString());
    }

    public static List<Fuel> fuel() {
        return fuel;
    }

    /** Réglage carburant du bloc (identifiant "pandoramc:draisine"...), ou null. */
    public static @Nullable Fuel fuelFor(String block) {
        return fuelByBlock.get(block);
    }

    // ---- JSON ----

    public static void load(String json) {
        List<Category> list = new ArrayList<>();
        List<Fuel> fuels = null;
        if (json != null && !json.isBlank()) {
            try {
                JsonObject root = JsonParser.parseString(json).getAsJsonObject();
                if (root.has("categories")) {
                    int n = 0;
                    for (JsonElement e : root.getAsJsonArray("categories")) {
                        Category c = parse(e.getAsJsonObject());
                        if (c != null && n++ < 200) list.add(c);
                    }
                }
                if (root.has("carburant") && root.get("carburant").isJsonArray()) {
                    fuels = new ArrayList<>();
                    for (JsonElement e : root.getAsJsonArray("carburant")) {
                        Fuel f = e.isJsonObject() ? parseFuel(e.getAsJsonObject()) : null;
                        if (f != null && fuels.size() < 128 && fuels.stream().noneMatch(x -> x.block().equals(f.block()))) fuels.add(f);
                    }
                }
            } catch (Exception ignored) {
                // JSON abîmé : on garde une liste vide plutôt que de planter.
            }
        }
        if (list.stream().noneMatch(c -> c.id().equals(ENIGME))) list.add(0, enigmeDefaut());
        // Jamais réglé : les blocs à carburant du mod avec leurs valeurs de base.
        if (fuels == null) fuels = new ArrayList<>(fuelDefaults.get());
        Map<String, Fuel> fb = new ConcurrentHashMap<>();
        for (Fuel f : fuels) fb.putIfAbsent(f.block(), f);
        fuel = List.copyOf(fuels);
        fuelByBlock = fb;
        Map<String, Category> blocks = new ConcurrentHashMap<>();
        for (Category c : list) for (String b : c.blocks()) blocks.putIfAbsent(b, c);
        categories = List.copyOf(list);
        byBlock = blocks;
    }

    public static String json() {
        return toJson(categories, fuel).toString();
    }

    public static JsonObject toJson(List<Category> list, List<Fuel> fuels) {
        JsonArray arr = new JsonArray();
        for (Category c : list) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id());
            o.addProperty("name", c.name());
            o.addProperty("color", String.format("#%06X", c.color() & 0xFFFFFF));
            o.addProperty("rollsMin", c.rollsMin());
            o.addProperty("rollsMax", c.rollsMax());
            o.addProperty("reveal", c.reveal());
            o.addProperty("slotsMin", c.slotsMin());
            o.addProperty("slots", c.slots());
            o.addProperty("respawn", c.respawn());
            o.addProperty("nouveauCode", c.nouveauCode());
            JsonArray blocks = new JsonArray();
            c.blocks().forEach(blocks::add);
            o.add("blocks", blocks);
            JsonArray items = new JsonArray();
            for (Entry en : c.items()) {
                JsonObject i = new JsonObject();
                i.addProperty("id", en.item());
                i.addProperty("pct", en.pct());
                i.addProperty("min", en.min());
                i.addProperty("max", en.max());
                items.add(i);
            }
            o.add("items", items);
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("categories", arr);
        JsonArray fa = new JsonArray();
        for (Fuel f : fuels) {
            JsonObject o = new JsonObject();
            o.addProperty("block", f.block());
            o.addProperty("litres", f.litres());
            o.addProperty("minutes", f.minutes());
            o.addProperty("outil", f.outil());
            o.addProperty("qte", f.qte());
            o.addProperty("stockage", f.stockage());
            fa.add(o);
        }
        root.add("carburant", fa);
        return root;
    }

    private static @Nullable Fuel parseFuel(JsonObject o) {
        ResourceLocation rl = ResourceLocation.tryParse(str(o, "block", ""));
        if (rl == null || !BuiltInRegistries.BLOCK.containsKey(rl)) return null;
        String outil = str(o, "outil", "jerrican"), qte = str(o, "qte", "vanne");
        if (!OUTILS.contains(outil)) outil = "jerrican";
        if (!QTES.contains(qte)) qte = "vanne";
        return new Fuel(rl.toString(), clamp(num(o, "litres", 40), 20, MAX_LITRES), clamp(num(o, "minutes", 240), 1, MAX_MINUTES), outil, qte,
                o.has("stockage") && o.get("stockage").isJsonPrimitive() && o.get("stockage").getAsBoolean());
    }

    /** Un peu de tout pour commencer : l'admin change ce qu'il veut dans Systèmes › Loot. */
    private static Category enigmeDefaut() {
        List<Entry> items = new ArrayList<>();
        for (Entry e : List.of(new Entry("pandoramc:conserve", 60, 1, 2), new Entry("pandoramc:bandage", 45, 1, 2), new Entry("pandoramc:pile", 45, 1, 3),
                new Entry("pandoramc:paquet_de_cigarettes", 35, 1, 2), new Entry("pandoramc:corde", 30, 1, 1), new Entry("pandoramc:boite_de_munitions", 20, 1, 1),
                new Entry("pandoramc:antibiotiques", 15, 1, 1), new Entry("pandoramc:lampe_torche", 10, 1, 1))) {
            if (item(e.item()) != Items.AIR) items.add(e);
        }
        return new Category(ENIGME, "Coffres énigmes", 0xC7B3FF, 2, 4, 15, 9, 9, 60, true, List.of(), List.copyOf(items));
    }

    private static @Nullable Category parse(JsonObject o) {
        String id = str(o, "id", "");
        if (!id.matches("[a-z0-9_]{1,24}")) return null;
        String name = str(o, "name", "Catégorie").strip();
        if (name.isEmpty()) name = "Catégorie";
        if (name.length() > 40) name = name.substring(0, 40);
        int color = 0xFFD60A;
        try {
            color = Integer.parseInt(str(o, "color", "#FFD60A").replace("#", ""), 16) & 0xFFFFFF;
        } catch (NumberFormatException ignored) {
        }
        int rollsMin = clamp(num(o, "rollsMin", 1), 0, MAX_SLOTS);
        int rollsMax = clamp(num(o, "rollsMax", 2), rollsMin, MAX_SLOTS);
        int reveal = clamp(num(o, "reveal", 15), MIN_REVEAL, MAX_REVEAL);
        int slots = clamp(num(o, "slots", 9), MIN_SLOTS, MAX_SLOTS);
        int slotsMin = clamp(num(o, "slotsMin", slots), MIN_SLOTS, slots);
        int respawn = clamp(num(o, "respawn", 10), 0, 1440);
        List<String> blocks = new ArrayList<>();
        if (!id.equals(ENIGME) && o.has("blocks") && o.get("blocks").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("blocks")) {
                ResourceLocation rl = ResourceLocation.tryParse(e.getAsString());
                if (rl != null && BuiltInRegistries.BLOCK.containsKey(rl) && !blocks.contains(rl.toString()) && blocks.size() < 64) {
                    blocks.add(rl.toString());
                }
            }
        }
        List<Entry> items = new ArrayList<>();
        if (o.has("items") && o.get("items").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("items")) {
                if (!e.isJsonObject()) continue;
                JsonObject i = e.getAsJsonObject();
                ResourceLocation rl = ResourceLocation.tryParse(str(i, "id", ""));
                if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl) || items.size() >= 64) continue;
                if (items.stream().anyMatch(x -> x.item().equals(rl.toString()))) continue;
                int min = clamp(num(i, "min", 1), 1, 64);
                items.add(new Entry(rl.toString(), clamp(num(i, "pct", 25), 0, 100), min, clamp(num(i, "max", min), min, 64)));
            }
        }
        return new Category(id, name, color, rollsMin, rollsMax, reveal, slotsMin, slots, respawn,
                !o.has("nouveauCode") || !o.get("nouveauCode").isJsonPrimitive() || o.get("nouveauCode").getAsBoolean(), List.copyOf(blocks), List.copyOf(items));
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static int num(JsonObject o, String key, int fallback) {
        try {
            return o.has(key) ? (int) Math.round(o.get(key).getAsDouble()) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ---- Tirage ----

    public static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? Items.AIR : BuiltInRegistries.ITEM.get(rl);
    }

    /**
     * Remplit un coffre : chaque item a sa propre chance de tomber ; on en garde au plus « items par fouille »,
     * placés dans des cases au hasard. Toutes les autres cases reçoivent de la Poussière.
     */
    public static SimpleContainer roll(Category c, RandomSource random) {
        // Nombre de cases tiré à chaque fouille entre le minimum et le maximum.
        int size = c.slotsMin() + (c.slots() > c.slotsMin() ? random.nextInt(c.slots() - c.slotsMin() + 1) : 0);
        SimpleContainer box = new SimpleContainer(size);
        List<Entry> got = new ArrayList<>();
        for (Entry e : c.items()) if (random.nextInt(100) < e.pct()) got.add(e);
        Collections.shuffle(got, new java.util.Random(random.nextLong()));
        int keep = c.rollsMin() + (c.rollsMax() > c.rollsMin() ? random.nextInt(c.rollsMax() - c.rollsMin() + 1) : 0);
        List<Integer> cells = new ArrayList<>();
        for (int i = 0; i < size; i++) cells.add(i);
        Collections.shuffle(cells, new java.util.Random(random.nextLong()));
        int next = 0;
        for (Entry e : got) {
            if (next >= keep || next >= cells.size()) break;
            Item item = item(e.item());
            if (item == Items.AIR) continue;
            int count = e.min() + (e.max() > e.min() ? random.nextInt(e.max() - e.min() + 1) : 0);
            ItemStack stack = new ItemStack(item, Math.min(count, new ItemStack(item).getMaxStackSize()));
            // Pièce d'arme : un état au hasard (neuf, bon, usé, abîmé).
            fr.pandoramc.armes.Armurerie.stampLoot(stack, random);
            box.setItem(cells.get(next++), stack);
        }
        Item dust = BuiltInRegistries.ITEM.get(DUST);
        for (int i = next; i < cells.size(); i++) {
            if (dust != Items.AIR) box.setItem(cells.get(i), new ItemStack(dust, 1 + random.nextInt(3)));
        }
        return box;
    }
}
