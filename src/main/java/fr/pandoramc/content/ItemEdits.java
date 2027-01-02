package fr.pandoramc.content;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.food.Expiry;
import fr.pandoramc.inventory.Equipment;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Unit;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.common.SimpleTier;

/**
 * Modifications des items et blocs de la plateforme faites en jeu (menu Systèmes › Items).
 * Elles s'appliquent tout de suite, pour tout le monde, sans redémarrer : chaque item reçoit
 * des composants par défaut « vivants » ({@link LiveComponents}). Le serveur les garde dans la
 * sauvegarde du monde ({@link ItemEditsData}) et les envoie aux joueurs ({@link ItemEditsNetwork}).
 *
 * Une modification = un petit JSON au même format que content/items/&lt;id&gt;.json, avec seulement
 * les champs changés : name, description, stack, fireproof, type (simple ou food), food
 * {nutrition, saturation, expiryDays}, tool {damage, attackSpeed, durability}, equipement, places, loot.
 */
public final class ItemEdits {
    public static final List<String> TOOL_TYPES = List.of("sword", "pickaxe", "axe", "shovel", "hoe");
    /** Types qu'on peut choisir en jeu pour un item qui n'est pas une arme ou un outil. */
    public static final List<String> FREE_TYPES = List.of("simple", "food", "drink", "medical");
    /** Onglets de réserve pour les dossiers créés en jeu (extra_1 … extra_N). */
    public static final int EXTRA_TABS = 12;
    /** Onglets créatifs de chaque dossier (plateforme et réserve). */
    public static final Map<String, java.util.function.Supplier<net.minecraft.world.item.CreativeModeTab>> TAB_HOLDERS = new LinkedHashMap<>();
    /** Dossiers renommés ou créés en jeu : id → nom. */
    private static Map<String, String> folderNames = new HashMap<>();

    /** Champs des hitbox dans les fiches des blocs : très gros, et inutiles une fois le bloc créé. */
    static final java.util.Set<String> LOURDS = java.util.Set.of("boxes", "parties", "caisse", "ouvrants");
    /** Contenu de la plateforme : id → entrée de l'index (items et blocs, "kind" = item ou block). */
    private static final Map<String, JsonObject> BASE = new LinkedHashMap<>();
    /** Dossiers : id → nom, dans l'ordre de la plateforme. */
    public static final Map<String, String> TABS = new LinkedHashMap<>();
    /** Catégories de loot : id → nom. */
    public static final Map<String, String> LOOT = new LinkedHashMap<>();
    private static final Map<String, LiveComponents> LIVE = new HashMap<>();
    /** Modifications en cours : id → champs changés. */
    private static Map<String, JsonObject> edits = new HashMap<>();
    /** Dernier item actualisé par un administrateur, et son nom (pour le message de l'écran). */
    public static String lastChanged = "";
    public static String lastChangedBy = "";
    /** Prévenu (côté client seulement) quand le serveur envoie de nouvelles modifications. */
    public static Runnable listener = () -> {};

    private ItemEdits() {}

    /** Appelé par ContentItems pendant l'enregistrement. */
    static void remember(JsonObject json, String kind) {
        JsonObject copy = new JsonObject();
        // Les hitbox des gros blocs ne se modifient pas en jeu : les garder ici prendrait des dizaines de Mo.
        json.asMap().forEach((k, v) -> {
            if (!LOURDS.contains(k)) copy.add(k, v.deepCopy());
        });
        copy.addProperty("kind", kind);
        BASE.put(json.get("id").getAsString(), copy);
    }

    static void loadIndexes() {
        for (JsonElement e : ContentItems.readIndex("tabs.json")) {
            JsonObject tab = e.getAsJsonObject();
            TABS.put(tab.get("id").getAsString(), tab.get("name").getAsString());
        }
        for (JsonElement e : ContentItems.readIndex("loot.json")) {
            JsonObject loot = e.getAsJsonObject();
            LOOT.put(loot.get("id").getAsString(), loot.get("name").getAsString());
        }
    }

    /** Après l'enregistrement : donne à chaque item de la plateforme des composants modifiables. */
    public static void install() {
        int count = 0;
        for (String id : BASE.keySet()) {
            Item item = item(id);
            if (item == null || item.components instanceof LiveComponents) continue;
            LiveComponents live = new LiveComponents(item.components);
            item.components = live;
            LIVE.put(id, live);
            count++;
        }
        PandoraMC.LOGGER.info("PandoraMC : {} item(s) modifiables en jeu", count);
    }

    @Nullable
    public static Item item(String id) {
        ResourceLocation key = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
        return BuiltInRegistries.ITEM.containsKey(key) ? BuiltInRegistries.ITEM.get(key) : null;
    }

    public static List<String> ids() {
        return new ArrayList<>(BASE.keySet());
    }

    /** Valeurs actuelles (plateforme + modifications en jeu). */
    public static JsonObject current(String id) {
        JsonObject base = BASE.get(id);
        if (base == null) return new JsonObject();
        return merge(base, edits.get(id));
    }

    /** Type actuel : simple, food, drink, medical, une arme/un outil, ou block. */
    public static String typeOf(String id) {
        JsonObject m = current(id);
        return "block".equals(str(m, "kind", "item")) ? "block" : str(m, "type", "simple");
    }

    public static boolean isContent(String id) {
        return BASE.containsKey(id);
    }

    /** Dossier actuel de l'item (celui de la plateforme, ou celui choisi en jeu). */
    public static String tabOf(String id) {
        JsonObject edit = edits.get(id);
        if (edit != null && edit.has("tab")) return edit.get("tab").getAsString();
        JsonObject base = BASE.get(id);
        return base != null && base.has("tab") ? base.get("tab").getAsString() : "";
    }

    /** Dossier de l'item sur la plateforme. */
    public static String baseTab(String id) {
        JsonObject base = BASE.get(id);
        return base != null && base.has("tab") ? base.get("tab").getAsString() : "";
    }

    /** Items déplacés en jeu dans ce dossier (venant d'un autre). */
    public static List<String> movedInto(String tabId) {
        List<String> out = new ArrayList<>();
        edits.forEach((id, edit) -> {
            if (edit.has("tab") && tabId.equals(edit.get("tab").getAsString())
                    && !tabId.equals(BASE.get(id).get("tab").getAsString())) out.add(id);
        });
        return out;
    }

    /** Dossiers affichés : ceux de la plateforme (avec leur nom en jeu), puis ceux créés en jeu. */
    public static Map<String, String> folders() {
        Map<String, String> out = new LinkedHashMap<>();
        TABS.forEach((id, name) -> out.put(id, folderNames.getOrDefault(id, name)));
        for (int i = 1; i <= EXTRA_TABS; i++) {
            String id = "extra_" + i;
            if (folderNames.containsKey(id)) out.put(id, folderNames.get(id));
        }
        return out;
    }

    public static boolean isExtra(String tabId) {
        return tabId.startsWith("extra_");
    }

    /** Premier onglet de réserve libre, ou null s'il n'y en a plus. */
    @Nullable
    public static String freeExtra() {
        for (int i = 1; i <= EXTRA_TABS; i++) if (!folderNames.containsKey("extra_" + i)) return "extra_" + i;
        return null;
    }

    /** Renomme un dossier, ou crée un dossier de réserve ; un nom vide supprime un dossier créé en jeu. */
    public static void setFolder(String tabId, String name) {
        boolean known = TABS.containsKey(tabId) || (isExtra(tabId) && tabId.length() < 12);
        if (!known) return;
        String clean = cut(name.strip(), 40);
        if (clean.isEmpty()) {
            folderNames.remove(tabId);
            if (isExtra(tabId)) {
                // Ses items retournent dans leur dossier d'origine.
                for (String id : new ArrayList<>(edits.keySet())) {
                    JsonObject e = edits.get(id);
                    if (e.has("tab") && tabId.equals(e.get("tab").getAsString())) e.remove("tab");
                }
            }
        } else {
            folderNames.put(tabId, clean);
        }
        applyTabs();
    }

    /** Toutes les modifications (items et dossiers), en JSON. */
    public static String stateJson() {
        JsonObject root = new JsonObject();
        JsonObject items = new JsonObject();
        edits.forEach(items::add);
        JsonObject folders = new JsonObject();
        folderNames.forEach(folders::addProperty);
        root.add("items", items);
        root.add("dossiers", folders);
        return root.toString();
    }

    /** Remplace toutes les modifications par celles de ce JSON (format de {@link #stateJson()}). */
    public static void loadState(String json) {
        Map<String, String> folders = new HashMap<>();
        String items = json;
        try {
            if (json != null && !json.isBlank()) {
                JsonObject root = JsonParser.parseString(json).getAsJsonObject();
                if (root.has("items")) {
                    items = root.get("items").toString();
                    if (root.has("dossiers")) root.getAsJsonObject("dossiers").entrySet()
                            .forEach(e -> folders.put(e.getKey(), cut(e.getValue().getAsString(), 40)));
                }
            }
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : dossiers illisibles", e);
        }
        folderNames = folders;
        setAll(fromJson(items));
    }

    /** Met à jour le nom, l'icône et le contenu des onglets créatifs. */
    public static void applyTabs() {
        TAB_HOLDERS.forEach((id, holder) -> {
            try {
                net.minecraft.world.item.CreativeModeTab tab = holder.get();
                String name = folderNames.getOrDefault(id, TABS.getOrDefault(id, "Dossier"));
                tab.displayName = Component.literal(name);
                tab.iconItemStack = null;
            } catch (Exception ignored) {
                // Onglet pas encore enregistré.
            }
        });
        // Le mode créatif reconstruit ses onglets à sa prochaine ouverture.
        net.minecraft.world.item.CreativeModeTabs.CACHED_PARAMETERS = null;
    }

    public static boolean isEdited(String id) {
        return edits.containsKey(id);
    }

    public static Map<String, JsonObject> all() {
        return edits;
    }

    public static String toJson(Map<String, JsonObject> map) {
        JsonObject root = new JsonObject();
        map.forEach(root::add);
        return root.toString();
    }

    public static Map<String, JsonObject> fromJson(String json) {
        Map<String, JsonObject> map = new HashMap<>();
        if (json == null || json.isBlank()) return map;
        try {
            JsonParser.parseString(json).getAsJsonObject().entrySet().forEach(e -> {
                if (BASE.containsKey(e.getKey()) && e.getValue().isJsonObject()) map.put(e.getKey(), clean(e.getKey(), e.getValue().getAsJsonObject()));
            });
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : modifications d'items illisibles", e);
        }
        return map;
    }

    /** Garde seulement les champs autorisés, avec des valeurs raisonnables. */
    static JsonObject clean(String id, JsonObject in) {
        JsonObject base = BASE.get(id);
        JsonObject out = new JsonObject();
        boolean block = "block".equals(base.get("kind").getAsString());
        String baseType = block ? "block" : base.get("type").getAsString();
        boolean tool = TOOL_TYPES.contains(baseType);
        try {
            if (in.has("name")) out.addProperty("name", cut(in.get("name").getAsString(), 60));
            if (in.has("description")) out.addProperty("description", cut(in.get("description").getAsString(), 300));
            if (in.has("stack") && !tool) out.addProperty("stack", Math.clamp(in.get("stack").getAsInt(), 1, 99));
            if (in.has("tab")) {
                String tab = in.get("tab").getAsString();
                if (TABS.containsKey(tab) || folderNames.containsKey(tab)) out.addProperty("tab", tab);
            }
            if (in.has("loot")) {
                String loot = in.get("loot").getAsString();
                out.addProperty("loot", LOOT.containsKey(loot) ? loot : "");
            }
            if (!block) {
                if (in.has("fireproof")) out.addProperty("fireproof", in.get("fireproof").getAsBoolean());
                if (in.has("type") && !tool) {
                    String type = in.get("type").getAsString();
                    if (FREE_TYPES.contains(type)) out.addProperty("type", type);
                }
                if (in.has("food") && in.get("food").isJsonObject()) {
                    JsonObject f = in.getAsJsonObject("food"), food = new JsonObject();
                    if (f.has("nutrition")) food.addProperty("nutrition", Math.clamp(f.get("nutrition").getAsInt(), 0, 40));
                    if (f.has("saturation")) food.addProperty("saturation", Math.clamp(f.get("saturation").getAsFloat(), 0F, 5F));
                    if (f.has("expiryDays")) food.addProperty("expiryDays", Math.clamp(f.get("expiryDays").getAsDouble(), 0D, 365D));
                    if (f.has("thirst")) food.addProperty("thirst", Math.clamp(f.get("thirst").getAsInt(), 0, 20));
                    out.add("food", food);
                }
                if (in.has("medical") && in.get("medical").isJsonObject()) {
                    JsonObject md = in.getAsJsonObject("medical"), medical = new JsonObject();
                    if (md.has("heal")) medical.addProperty("heal", Math.clamp(md.get("heal").getAsDouble(), 0.5D, 50D));
                    if (md.has("seconds")) medical.addProperty("seconds", Math.clamp(md.get("seconds").getAsDouble(), 0D, 600D));
                    out.add("medical", medical);
                }
                if (in.has("tool") && in.get("tool").isJsonObject() && tool) {
                    JsonObject t = in.getAsJsonObject("tool"), toolOut = new JsonObject();
                    if (t.has("damage")) toolOut.addProperty("damage", Math.clamp(t.get("damage").getAsFloat(), 0F, 1000F));
                    if (t.has("attackSpeed")) toolOut.addProperty("attackSpeed", Math.clamp(t.get("attackSpeed").getAsFloat(), 0.1F, 20F));
                    if (t.has("durability")) toolOut.addProperty("durability", Math.clamp(t.get("durability").getAsInt(), 1, 100000));
                    out.add("tool", toolOut);
                }
                if (in.has("equipement")) {
                    String kind = in.get("equipement").getAsString();
                    out.addProperty("equipement", Equipment.Kind.byId(kind) != null ? kind : "");
                }
                if (in.has("places")) out.addProperty("places", Equipment.clampPlaces(in.get("places").getAsInt()));
            }
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : modification ignorée pour {}", id, e);
        }
        return out;
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Remplace toutes les modifications et les applique. */
    public static void setAll(Map<String, JsonObject> next) {
        Map<String, JsonObject> previous = edits;
        edits = new HashMap<>(next);
        for (String id : BASE.keySet()) {
            if (previous.containsKey(id) || edits.containsKey(id)) apply(id);
        }
        applyTabs();
    }

    /** Modifie (ou, avec null, remet comme sur la plateforme) un item. */
    public static void set(String id, @Nullable JsonObject edit) {
        if (!BASE.containsKey(id)) return;
        if (edit == null || edit.size() == 0) edits.remove(id);
        else edits.put(id, clean(id, edit));
        apply(id);
        applyTabs();
    }

    private static JsonObject merge(JsonObject base, @Nullable JsonObject edit) {
        JsonObject m = base.deepCopy();
        // Une boisson de la plateforme (nourriture « drink ») apparaît en jeu comme le type Eau.
        if ("food".equals(str(m, "type", "")) && m.has("food") && m.getAsJsonObject("food").has("drink")
                && m.getAsJsonObject("food").get("drink").getAsBoolean()) m.addProperty("type", "drink");
        if (edit == null) return m;
        edit.entrySet().forEach(e -> {
            if (e.getValue().isJsonObject() && m.has(e.getKey()) && m.get(e.getKey()).isJsonObject()) {
                JsonObject inner = m.getAsJsonObject(e.getKey());
                e.getValue().getAsJsonObject().entrySet().forEach(x -> inner.add(x.getKey(), x.getValue()));
            } else {
                m.add(e.getKey(), e.getValue());
            }
        });
        return m;
    }

    private static void apply(String id) {
        LiveComponents live = LIVE.get(id);
        JsonObject base = BASE.get(id);
        if (base == null) return;
        JsonObject edit = edits.get(id);
        JsonObject m = merge(base, edit);
        boolean block = "block".equals(base.get("kind").getAsString());

        // Péremption et case d'équipement (lues par d'autres systèmes du mod).
        if (!block) {
            String type = str(m, "type", "simple");
            boolean edible = type.equals("food") || type.equals("drink");
            if (edible && m.has("food") && m.getAsJsonObject("food").has("expiryDays")) {
                Expiry.setContentDays(id, m.getAsJsonObject("food").get("expiryDays").getAsDouble());
            } else {
                Expiry.removeContentDays(id);
            }
            boolean food = edible && m.has("food");
            fr.pandoramc.thirst.Thirst.setContent(id, food && m.getAsJsonObject("food").has("thirst")
                    ? m.getAsJsonObject("food").get("thirst").getAsInt() : 0);
            Equipment.set(id, str(m, "equipement", ""), m.has("places") ? m.get("places").getAsInt() : 0);
        }
        if (live == null) return;
        if (edit == null) {
            live.overrides = Map.of();
            return;
        }

        Map<DataComponentType<?>, Optional<?>> o = new HashMap<>();
        o.put(DataComponents.ITEM_NAME, Optional.of(Component.literal(str(m, "name", id))));
        String description = str(m, "description", "");
        String type = block ? "block" : str(m, "type", "simple");
        List<Component> lines = new ArrayList<>();
        if (!description.isBlank()) {
            description.lines().forEach(line -> lines.add(Component.literal(line)
                    .withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false))));
        }
        o.put(DataComponents.LORE, lines.isEmpty() ? Optional.empty() : Optional.of(new ItemLore(lines)));
        if (TOOL_TYPES.contains(type)) {
            JsonObject t = m.getAsJsonObject("tool");
            int durability = t.get("durability").getAsInt();
            float damage = t.get("damage").getAsFloat();
            float speed = t.get("attackSpeed").getAsFloat();
            Tier tier = new SimpleTier(BlockTags.INCORRECT_FOR_IRON_TOOL, durability, 1F, 0F, 1, () -> Ingredient.EMPTY);
            o.put(DataComponents.MAX_DAMAGE, Optional.of(durability));
            o.put(DataComponents.ATTRIBUTE_MODIFIERS, Optional.of(type.equals("sword")
                    ? SwordItem.createAttributes(tier, Math.round(damage) - 1, speed - 4F)
                    : DiggerItem.createAttributes(tier, damage - 1F, speed - 4F)));
        } else if (m.has("stack")) {
            o.put(DataComponents.MAX_STACK_SIZE, Optional.of(Math.clamp(m.get("stack").getAsInt(), 1, 99)));
        }
        if (!block) {
            o.put(DataComponents.FIRE_RESISTANT, m.has("fireproof") && m.get("fireproof").getAsBoolean() ? Optional.of(Unit.INSTANCE) : Optional.empty());
            if (type.equals("food") || type.equals("drink")) {
                boolean drink = type.equals("drink");
                JsonObject f = m.has("food") ? m.getAsJsonObject("food") : new JsonObject();
                int nutrition = f.has("nutrition") ? f.get("nutrition").getAsInt() : drink ? 0 : 4;
                float modifier = f.has("saturation") ? f.get("saturation").getAsFloat() : 0.3F;
                FoodProperties old = live.base.get(DataComponents.FOOD);
                FoodProperties food;
                if (old == null) {
                    FoodProperties.Builder builder = new FoodProperties.Builder().nutrition(nutrition).saturationModifier(modifier);
                    if (drink) builder.alwaysEdible();
                    food = builder.build();
                } else {
                    food = new FoodProperties(nutrition, nutrition * modifier * 2F, drink || old.canAlwaysEat(), old.eatSeconds(),
                            old.usingConvertsTo(), old.effects());
                }
                o.put(DataComponents.FOOD, Optional.of(food));
            } else if (!TOOL_TYPES.contains(type)) {
                o.put(DataComponents.FOOD, Optional.empty());
            }
        }
        live.overrides = Map.copyOf(o);
    }

    private static String str(JsonObject m, String key, String fallback) {
        return m.has(key) && !m.get(key).isJsonNull() ? m.get(key).getAsString() : fallback;
    }
}
