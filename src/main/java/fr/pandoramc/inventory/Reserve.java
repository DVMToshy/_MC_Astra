package fr.pandoramc.inventory;

import java.util.HashSet;
import java.util.Set;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;

/**
 * Emplacements réservés d'un équipement porté : 1 ou 2 cases en plus où ne va qu'une sorte d'items
 * (soins dans un sac de secours, munitions dans une cartouchière, chargeurs dans un gros gilet).
 *
 * Réglage dans content/outfits/<id>.json : {@code "reserve": {"type": "soins", "places": 2}}.
 */
public record Reserve(Type type, int places) {
    /** Nombre maximal d'emplacements réservés par équipement. */
    public static final int MAX = 2;

    public enum Type {
        SOINS("soins", "aux soins"),
        MUNITIONS("munitions", "aux munitions"),
        CHARGEURS("chargeurs", "aux chargeurs et munitions");

        public final String id;
        /** Suite de « Réservé … ». */
        public final String label;

        Type(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public static Type byId(String id) {
            for (Type type : values()) if (type.id.equals(id)) return type;
            return null;
        }

        /** Cet item peut-il aller dans un emplacement de cette sorte ? */
        public boolean accepts(ItemStack stack) {
            if (stack.isEmpty()) return false;
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            boolean ours = PandoraMC.MODID.equals(key.getNamespace());
            String path = key.getPath();
            return switch (this) {
                case SOINS -> ours && CARE.contains(path);
                case MUNITIONS -> ammo(stack, key, ours);
                case CHARGEURS -> ammo(stack, key, ours) || ours && MAGAZINES.contains(path);
            };
        }

        /** Munitions du mod d'armes TaCZ (par leur nom : le mod peut être absent), notre boîte de munitions, flèches. */
        private static boolean ammo(ItemStack stack, ResourceLocation key, boolean ours) {
            String path = key.getPath();
            if ("tacz".equals(key.getNamespace())) return path.equals("ammo") || path.equals("ammo_box");
            return ours && path.equals("boite_de_munitions") || stack.is(ItemTags.ARROWS);
        }
    }

    /** Items de soin : tout le dossier « Médical », plus les ciseaux ordinaires. */
    private static final Set<String> CARE = new HashSet<>(Set.of("ciseaux"));
    private static final Set<String> MAGAZINES = Set.of("chargeur_ak", "chargeur_de_pistolet", "chargeur_vide", "boite_chargeur");

    /** Appelé pour chaque item de content/items : retient ceux du dossier « Médical ». */
    public static void remember(String itemId, String tab) {
        if ("medical".equals(tab)) CARE.add(itemId);
    }

    /** « +2 emplacements réservés aux soins ». */
    public String describe() {
        return "+" + places + (places > 1 ? " emplacements réservés " : " emplacement réservé ") + type.label;
    }
}
