package fr.pandoramc.armes;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Armurerie.Craft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Ce qu'il reste d'un montage raté : une arme détruite (son modèle dépend du type de l'arme) et de la ferraille
 * rouillée. Les deux nombres se règlent par arme dans F6 › Craft › Craft Arme.
 */
public final class Epaves {
    private Epaves() {
    }

    /** {@code Craft.ferraille} : quantité choisie toute seule, selon la taille de l'arme. */
    public static final int AUTO = -1;
    public static final int MAX_EPAVES = 10, MAX_FERRAILLE = 64;
    public static final String FERRAILLE = PandoraMC.MODID + ":ferraille_rouillee";

    /** Arme détruite qui correspond à un type d'arme TaCZ (« pistol », « rifle »…). */
    public static String epave(String type) {
        return PandoraMC.MODID + ":" + switch (type) {
            case "pistol" -> "pistolet_detruit";
            case "smg" -> "mitraillette_detruite";
            case "mg", "rpg" -> "arme_lourde_detruite";
            default -> "fusil_detruit";
        };
    }

    /** Ferraille laissée par une arme de ce type quand l'admin n'a pas choisi de nombre. */
    public static int ferrailleAuto(String type) {
        return switch (type) {
            case "pistol" -> 1;
            case "smg" -> 2;
            case "sniper" -> 4;
            case "mg", "rpg" -> 5;
            default -> 3;
        };
    }

    /** Côté serveur : les objets à donner quand le montage de ce craft est raté. */
    public static List<ItemStack> restes(Craft c) {
        String type = Tacz.loaded() ? TaczGuns.type(c.gun()) : "";
        List<ItemStack> out = new ArrayList<>();
        ajoute(out, epave(type), c.epaves());
        ajoute(out, FERRAILLE, c.ferraille() == AUTO ? ferrailleAuto(type) : c.ferraille());
        return out;
    }

    private static void ajoute(List<ItemStack> out, String item, int n) {
        ItemStack s = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)));
        if (s.isEmpty() || n <= 0) return;
        s.setCount(n);
        out.add(s);
    }
}
