package fr.pandoramc.content;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;

/**
 * Enregistre les objets décrits dans content/items/ (ajoutés à la main ou via la plateforme).
 * Le build transforme ce dossier en un index "items.json" rangé à côté de cette classe.
 */
public final class ContentItems {
    public static final List<DeferredItem<ContentItem>> ITEMS = new ArrayList<>();

    public static DeferredHolder<CreativeModeTab, CreativeModeTab> TAB;

    private ContentItems() {}

    public static void register() {
        for (JsonElement element : readIndex()) {
            JsonObject json = element.getAsJsonObject();
            String id = json.get("id").getAsString();
            String name = json.get("name").getAsString();
            String description = json.has("description") ? json.get("description").getAsString() : "";
            Rarity rarity = Rarity.valueOf(json.get("rarity").getAsString().toUpperCase(Locale.ROOT));
            int stack = json.get("stack").getAsInt();

            ITEMS.add(PandoraMC.ITEMS.register(id, () -> new ContentItem(
                    new Item.Properties().rarity(rarity).stacksTo(stack), name, description)));
        }
        PandoraMC.LOGGER.info("PandoraMC : {} objet(s) de contenu chargé(s)", ITEMS.size());

        // Onglet "PandoraMC" dans l'inventaire créatif, avec tous les objets de contenu.
        TAB = PandoraMC.CREATIVE_MODE_TABS.register("pandoramc", () -> CreativeModeTab.builder()
                .title(Component.literal("PandoraMC"))
                .icon(() -> ITEMS.isEmpty() ? new ItemStack(Items.CHEST) : new ItemStack(ITEMS.get(0).get()))
                .displayItems((parameters, output) -> ITEMS.forEach(item -> output.accept(item.get())))
                .build());
    }

    private static Iterable<JsonElement> readIndex() {
        try (InputStream in = ContentItems.class.getResourceAsStream("items.json")) {
            if (in == null) {
                PandoraMC.LOGGER.warn("PandoraMC : index de contenu introuvable, aucun objet chargé");
                return List.of();
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (Exception e) {
            throw new IllegalStateException("PandoraMC : impossible de lire le contenu (items.json)", e);
        }
    }
}
