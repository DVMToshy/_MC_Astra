package fr.pandoramc.sync;

import java.util.List;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.station.MerchantSkins;
import fr.pandoramc.station.RecipeHost;
import fr.pandoramc.station.StationConfig;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;

/**
 * Format des fichiers game-data/&lt;id&gt;.json partagés avec la plateforme :
 * <pre>
 * { "id": "...", "type": "machine" | "merchant", "name": "...", "where": "...",
 *   "skin": "default:steve" | "Pseudo" | "https://…png" | "custom:…", "slim": false,   (PNJ)
 *   "immortal": true, "health": 20, "respawn": true, "respawnSeconds": 30,         (PNJ)
 *   "attackable": false, "reaction": "rien" | "fuit" | "defend", "damage": 0,      (PNJ, 0 = selon l'arme)
 *   "recipes": [ { "inputs": [ {"id":"minecraft:diamond","count":2} ], "outputs": [...],
 *                  "seconds": 5, "qte": "none" | "frappe" | "sequence" | "equilibre",   (station)
 *                  "price": 12.5 } ] }                                                  (PNJ, en dollars)
 * </pre>
 * Un item garde aussi ses « components » (enchantements, nom...) s'il en a.
 */
public final class StationJson {
    private StationJson() {}

    public static String write(RecipeHost host, HolderLookup.Provider registries) {
        DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        JsonObject json = new JsonObject();
        json.addProperty("id", host.sync().id);
        json.addProperty("type", host.syncType());
        json.addProperty("name", host.config().name);
        if (host.hasSkin()) {
            json.addProperty("skin", host.config().skin);
            json.addProperty("slim", host.config().slim);
            json.addProperty("immortal", host.config().immortal);
            json.addProperty("health", host.config().health);
            json.addProperty("respawn", host.config().respawn);
            json.addProperty("respawnSeconds", host.config().respawnSeconds);
            json.addProperty("attackable", host.config().attackable);
            json.addProperty("reaction", fr.pandoramc.station.MerchantDanger.NAMES[host.config().reaction]);
            json.addProperty("damage", host.config().damage);
            json.addProperty("frozen", host.config().frozen);
            json.addProperty("hideName", host.config().hideName);
        }
        json.addProperty("where", host.where());
        JsonArray recipes = new JsonArray();
        for (StationRecipe recipe : host.config().recipes) {
            if (recipe.isBlank()) continue;
            JsonObject r = new JsonObject();
            r.add("inputs", items(recipe.inputs, ops));
            r.add("outputs", items(recipe.outputs, ops));
            if (host.isMachine()) {
                r.addProperty("seconds", recipe.seconds);
                r.addProperty("qte", StationRecipe.qteId(recipe.qte));
            } else {
                r.addProperty("price", recipe.price % 100 == 0 ? (Number) (recipe.price / 100) : (Number) (recipe.price / 100.0));
                if (recipe.troc) r.addProperty("troc", true);
            }
            recipes.add(r);
        }
        json.add("recipes", recipes);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json) + "\n";
    }

    private static JsonArray items(List<ItemStack> stacks, DynamicOps<JsonElement> ops) {
        JsonArray array = new JsonArray();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            ItemStack.CODEC.encodeStart(ops, stack).result().ifPresent(array::add);
        }
        return array;
    }

    public static StationConfig read(String text, String fallbackName, HolderLookup.Provider registries) {
        DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        String name = json.has("name") ? json.get("name").getAsString() : fallbackName;
        StationConfig config = new StationConfig(StationConfig.cleanName(name, fallbackName));
        if (json.has("skin") && json.get("skin").isJsonPrimitive()) {
            var skin = json.get("skin").getAsJsonPrimitive();
            if (skin.isNumber()) { // ancien format : numéro de 0 à 17
                int old = Math.floorMod(skin.getAsInt(), MerchantSkins.PRESETS.length * 2);
                config.skin = MerchantSkins.preset(old);
                config.slim = old >= MerchantSkins.PRESETS.length;
            } else {
                String clean = MerchantSkins.normalize(skin.getAsString());
                config.skin = clean != null ? clean : "default:steve";
            }
        }
        if (json.has("slim")) config.slim = json.get("slim").getAsBoolean();
        if (json.has("immortal")) config.immortal = json.get("immortal").getAsBoolean();
        if (json.has("frozen")) config.frozen = json.get("frozen").getAsBoolean();
        if (json.has("hideName")) config.hideName = json.get("hideName").getAsBoolean();
        if (json.has("health")) config.health = Math.clamp(json.get("health").getAsInt(), 1, StationConfig.MAX_HEALTH);
        if (json.has("respawnSeconds")) {
            config.respawnSeconds = Math.clamp(json.get("respawnSeconds").getAsInt(), 0, StationConfig.MAX_RESPAWN);
        }
        if (json.has("respawn")) {
            config.respawn = json.get("respawn").getAsBoolean();
        } else if (json.has("respawnSeconds") && config.respawnSeconds == 0) {
            // Ancien fichier : 0 seconde voulait dire « ne revient pas ».
            config.respawn = false;
            config.respawnSeconds = 30;
        }
        if (json.has("attackable")) config.attackable = json.get("attackable").getAsBoolean();
        if (json.has("damage")) config.damage = Math.clamp(json.get("damage").getAsInt(), 0, StationConfig.MAX_DAMAGE);
        if (json.has("reaction")) {
            config.reaction = Math.max(0, java.util.Arrays.asList(fr.pandoramc.station.MerchantDanger.NAMES)
                    .indexOf(json.get("reaction").getAsString()));
        }
        if (json.has("recipes")) {
            for (JsonElement element : json.getAsJsonArray("recipes")) {
                JsonObject r = element.getAsJsonObject();
                StationRecipe recipe = new StationRecipe();
                fill(r.getAsJsonArray("inputs"), recipe.inputs, ops);
                fill(r.getAsJsonArray("outputs"), recipe.outputs, ops);
                if (r.has("seconds")) recipe.seconds = Math.clamp(r.get("seconds").getAsInt(), 0, StationRecipe.MAX_SECONDS);
                if (r.has("qte")) recipe.qte = StationRecipe.qteFromId(r.get("qte").getAsString());
                if (r.has("price")) {
                    long cents = r.get("price").getAsBigDecimal().movePointRight(2)
                            .setScale(0, java.math.RoundingMode.HALF_UP).longValue();
                    recipe.price = Math.clamp(cents, 0L, StationRecipe.MAX_PRICE);
                }
                if (r.has("troc")) recipe.troc = r.get("troc").getAsBoolean();
                if (!recipe.isBlank()) config.recipes.add(recipe);
            }
        }
        return config;
    }

    private static void fill(JsonArray array, List<ItemStack> into, DynamicOps<JsonElement> ops) {
        if (array == null) return;
        for (JsonElement element : array) {
            ItemStack.CODEC.parse(ops, element)
                    .resultOrPartial(error -> PandoraMC.LOGGER.warn("PandoraMC : item ignoré ({}) : {}", element, error))
                    .filter(stack -> !stack.isEmpty())
                    .ifPresent(into::add);
        }
    }
}
