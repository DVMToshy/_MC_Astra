package fr.pandoramc.outfit;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.neoforge.registries.DeferredItem;

/**
 * Les tenues de content/outfits/ (voir content/README.md). Le build découpe chaque tenue en pièces
 * et produit l'index outfits.json (lu ici, côté client ET serveur) et la géométrie
 * assets/pandoramc/outfits/<id>.json (lue seulement par le client, voir OutfitModels).
 */
public final class Outfits {
    /** Parties du modèle de joueur auxquelles une tenue peut s'accrocher. */
    public enum Bone { HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

    /**
     * Une pièce de tenue.
     * @param outfit id de la tenue (nom du fichier de géométrie)
     * @param key    head, chest, legs ou feet (clé dans la géométrie)
     * @param covers parties du corps bien couvertes : la 2e couche du skin y est cachée pour ne pas dépasser
     * @param equipement case d'équipement d'un accessoire (gilet, collier...), ou null pour un vêtement
     * @param item    id de l'item
     * @param base    protection de départ, et {@code dossier} : rangement de départ dans Systèmes › Vêtements (voir Tenues)
     */
    public record Piece(String outfit, String key, EquipmentSlot slot, Set<Bone> covers, String equipement,
                        String item, Tenues.Stats base, String dossier) {}

    private Outfits() {}

    public static int register(JsonArray index, Map<String, List<DeferredItem<? extends Item>>> itemsByTab) {
        int count = 0;
        for (JsonElement element : index) {
            JsonObject json = element.getAsJsonObject();
            String outfit = json.get("id").getAsString();
            String tab = json.get("tab").getAsString();
            String description = json.has("description") ? json.get("description").getAsString() : "";
            for (JsonElement p : json.getAsJsonArray("pieces")) {
                JsonObject pj = p.getAsJsonObject();
                String key = pj.get("slot").getAsString();
                EquipmentSlot slot = switch (key) {
                    case "head" -> EquipmentSlot.HEAD;
                    case "legs" -> EquipmentSlot.LEGS;
                    case "feet" -> EquipmentSlot.FEET;
                    default -> EquipmentSlot.CHEST;
                };
                Set<Bone> covers = EnumSet.noneOf(Bone.class);
                for (JsonElement b : pj.getAsJsonArray("covers")) covers.add(Bone.valueOf(b.getAsString().toUpperCase()));
                String equipement = pj.has("equipement") ? pj.get("equipement").getAsString() : null;
                String name = pj.get("name").getAsString();
                String itemId = pj.get("item").getAsString();
                Piece piece = new Piece(outfit, key, slot, covers, equipement, itemId,
                        Tenues.Stats.lire(pj.getAsJsonObject("protection"), null), pj.get("dossier").getAsString());
                Tenues.ajouter(itemId, piece);
                DeferredItem<? extends Item> item;
                if (equipement != null) {
                    fr.pandoramc.inventory.Equipment.declare(itemId, equipement, pj.has("places") ? pj.get("places").getAsInt() : 0);
                    JsonObject reserve = pj.getAsJsonObject("reserve");
                    if (reserve != null) {
                        fr.pandoramc.inventory.Equipment.declareReserve(itemId, reserve.get("type").getAsString(), reserve.get("places").getAsInt());
                    }
                    item = PandoraMC.ITEMS.register(itemId, () -> new OutfitAccessoryItem(
                            "sac".equals(equipement) || reserve != null ? properties(name, description).stacksTo(1) : properties(name, description), piece));
                } else {
                    item = PandoraMC.ITEMS.register(itemId, () -> new OutfitItem(properties(name, description), piece));
                }
                itemsByTab.computeIfAbsent(tab, k -> new ArrayList<>()).add(item);
            }
            count++;
        }
        return count;
    }

    private static Item.Properties properties(String name, String description) {
        Item.Properties props = new Item.Properties();
        props.component(DataComponents.ITEM_NAME, Component.literal(name));
        if (!description.isBlank()) {
            List<Component> lines = description.lines()
                    .map(line -> (Component) Component.literal(line).withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false)))
                    .toList();
            props.component(DataComponents.LORE, new ItemLore(lines));
        }
        return props;
    }
}
