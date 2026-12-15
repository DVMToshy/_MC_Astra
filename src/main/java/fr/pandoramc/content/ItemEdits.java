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
        JsonObject copy = json.deepCopy();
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
            if (in.has("loot")) {
                String loot = in.get("loot").getAsString();
                out.addProperty("loot", LOOT.containsKey(loot) ? loot : "");
            }
            if (!block) {
                if (in.has("fireproof")) out.addProperty("fireproof", in.get("fireproof").getAsBoolean());
                if (in.has("type") && !tool) {
                    String type = in.get("type").getAsString();
                    if (type.equals("simple") || type.equals("food")) out.addProperty("type", type);
                }
                if (in.has("food") && in.get("food").isJsonObject()) {
                    JsonObject f = in.getAsJsonObject("food"), food = new JsonObject();
                    if (f.has("nutrition")) food.addProperty("nutrition", Math.clamp(f.get("nutrition").getAsInt(), 0, 40));
                    if (f.has("saturation")) food.addProperty("saturation", Math.clamp(f.get("saturation").getAsFloat(), 0F, 5F));
                    if (f.has("expiryDays")) food.addProperty("expiryDays", Math.clamp(f.get("expiryDays").getAsDouble(), 0D, 365D));
                    if (f.has("thirst")) food.addProperty("thirst", Math.clamp(f.get("thirst").getAsInt(), 0, 20));
                    out.add("food", food);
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
                if (in.has("places")) out.addProperty("places", Math.clamp(in.get("places").getAsInt(), 1, Equipment.BAG_MAX));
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
    }

    /** Modifie (ou, avec null, remet comme sur la plateforme) un item. */
    public static void set(String id, @Nullable JsonObject edit) {
        if (!BASE.containsKey(id)) return;
        if (edit == null || edit.size() == 0) edits.remove(id);
        else edits.put(id, clean(id, edit));
        apply(id);
    }

    private static JsonObject merge(JsonObject base, @Nullable JsonObject edit) {
        JsonObject m = base.deepCopy();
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
            if (type.equals("food") && m.has("food") && m.getAsJsonObject("food").has("expiryDays")) {
                Expiry.setContentDays(id, m.getAsJsonObject("food").get("expiryDays").getAsDouble());
            } else {
                Expiry.removeContentDays(id);
            }
            boolean food = type.equals("food") && m.has("food");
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
        if (description.isBlank()) {
            o.put(DataComponents.LORE, Optional.empty());
        } else {
            List<Component> lines = description.lines()
                    .map(line -> (Component) Component.literal(line).withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false)))
                    .toList();
            o.put(DataComponents.LORE, Optional.of(new ItemLore(lines)));
        }
        String type = block ? "block" : str(m, "type", "simple");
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
            if (type.equals("food")) {
                JsonObject f = m.has("food") ? m.getAsJsonObject("food") : new JsonObject();
                int nutrition = f.has("nutrition") ? f.get("nutrition").getAsInt() : 4;
                float modifier = f.has("saturation") ? f.get("saturation").getAsFloat() : 0.3F;
                FoodProperties old = live.base.get(DataComponents.FOOD);
                FoodProperties food = old == null
                        ? new FoodProperties.Builder().nutrition(nutrition).saturationModifier(modifier).build()
                        : new FoodProperties(nutrition, nutrition * modifier * 2F, old.canAlwaysEat(), old.eatSeconds(),
                                old.usingConvertsTo(), old.effects());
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
