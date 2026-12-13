package fr.pandoramc.sync;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.station.RecipeHost;
import fr.pandoramc.station.StationConfig;
import fr.pandoramc.station.StationRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;

/**
 * Format des fichiers game-data/&lt;id&gt;.json partagés avec la plateforme :
 * <pre>
 * { "id": "...", "type": "machine" | "merchant", "name": "...", "skin": 0, "where": "...",
 *   "recipes": [ { "inputs": [ {"id":"minecraft:diamond","count":2} ], "outputs": [...], "seconds": 5 } ] }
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
        if (host.hasSkin()) json.addProperty("skin", host.skin());
        json.addProperty("where", host.where());
        JsonArray recipes = new JsonArray();
        for (StationRecipe recipe : host.config().recipes) {
            if (recipe.isBlank()) continue;
            JsonObject r = new JsonObject();
            r.add("inputs", items(recipe.inputs, ops));
            r.add("outputs", items(recipe.outputs, ops));
            if (host.isMachine()) r.addProperty("seconds", recipe.seconds);
            recipes.add(r);
        }
        json.add("recipes", recipes);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json) + "\n";
    }

    private static JsonArray items(ItemStack[] stacks, DynamicOps<JsonElement> ops) {
        JsonArray array = new JsonArray();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            ItemStack.CODEC.encodeStart(ops, stack).result().ifPresent(array::add);
        }
        return array;
    }

    /** Résultat de la lecture : la configuration et le skin (PNJ). */
    public record Parsed(StationConfig config, int skin) {}

    public static Parsed read(String text, String fallbackName, HolderLookup.Provider registries) {
        DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        String name = json.has("name") ? json.get("name").getAsString() : fallbackName;
        StationConfig config = new StationConfig(StationConfig.cleanName(name, fallbackName));
        int skin = json.has("skin") ? json.get("skin").getAsInt() : 0;
        if (json.has("recipes")) {
            for (JsonElement element : json.getAsJsonArray("recipes")) {
                JsonObject r = element.getAsJsonObject();
                StationRecipe recipe = new StationRecipe();
                fill(r.getAsJsonArray("inputs"), recipe.inputs, ops);
                fill(r.getAsJsonArray("outputs"), recipe.outputs, ops);
                if (r.has("seconds")) recipe.seconds = Math.clamp(r.get("seconds").getAsInt(), 0, StationRecipe.MAX_SECONDS);
                if (!recipe.isBlank()) config.recipes.add(recipe);
            }
        }
        return new Parsed(config, skin);
    }

    private static void fill(JsonArray array, ItemStack[] into, DynamicOps<JsonElement> ops) {
        if (array == null) return;
        List<ItemStack> stacks = new ArrayList<>();
        for (JsonElement element : array) {
            ItemStack.CODEC.parse(ops, element)
                    .resultOrPartial(error -> PandoraMC.LOGGER.warn("PandoraMC : item ignoré ({}) : {}", element, error))
                    .ifPresent(stacks::add);
        }
        for (int i = 0; i < into.length && i < stacks.size(); i++) into[i] = stacks.get(i);
    }
}
