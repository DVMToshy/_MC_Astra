package fr.pandoramc.flore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mob.Butin;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Ce qu'on récupère en cueillant une plante (Systèmes › Flore › Butin) : même principe que le dépeçage des mobs, une liste par plante. */
public final class FloreButin {
    private FloreButin() {}

    private static Butin.Drop drop(String item, int min, int max, int chance) {
        return new Butin.Drop(PandoraMC.MODID + ":" + item, min, max, chance, true);
    }

    /** Butin de départ de chaque plante ; la plante entière s'y ajoute (voir {@link #base}). */
    private static final Map<String, List<Butin.Drop>> BASE = Map.ofEntries(
            Map.entry("lampions_bleus", List.of(drop("chapeau_de_lampion", 1, 3, 100), drop("pied_de_champignon", 1, 2, 70))),
            Map.entry("amanite_rouge", List.of(drop("chapeau_d_amanite", 1, 2, 100), drop("pied_de_champignon", 1, 2, 70))),
            Map.entry("polypores_souche", List.of(drop("polypore", 2, 3, 100))),
            Map.entry("vesse_toxique", List.of(drop("spores_toxiques", 1, 2, 100), drop("peau_de_vesse", 1, 1, 70))),
            Map.entry("parasol_geant", List.of(drop("tranche_de_parasol", 2, 4, 100), drop("pied_de_champignon", 1, 2, 80), drop("goutte_de_parasol", 1, 2, 60))),
            Map.entry("morilles", List.of(drop("morille", 2, 4, 100))),
            Map.entry("champignon_de_paris", List.of(drop("champignon", 2, 4, 100))),
            Map.entry("cepe", List.of(drop("cepe_frais", 1, 3, 100))),
            Map.entry("girolles", List.of(drop("girolle", 2, 4, 100))),
            Map.entry("pleurotes", List.of(drop("pleurote", 2, 4, 100))),
            Map.entry("shiitakes", List.of(drop("shiitake", 2, 4, 100))),
            Map.entry("coulemelle", List.of(drop("coulemelle_fraiche", 1, 2, 100), drop("pied_de_champignon", 1, 2, 70))),
            Map.entry("fougere", List.of(drop("feuille_de_fougere", 2, 4, 100), drop("crosse_de_fougere", 1, 2, 50), drop("ail_des_ours", 1, 2, 50))),
            Map.entry("fleur_de_braise", List.of(drop("petale_de_braise", 1, 3, 100), drop("tige_calcinee", 1, 2, 70))),
            Map.entry("lianes_lumineuses", List.of(drop("tige_de_liane", 1, 3, 100), drop("bulbe_lumineux", 2, 4, 80))),
            Map.entry("ronces", List.of(drop("mures", 2, 5, 100), drop("tige_de_ronce", 1, 2, 60))),
            Map.entry("gueule_verte", List.of(drop("croc_vegetal", 1, 3, 100), drop("glande_acide", 1, 1, 50))),
            Map.entry("lys_fantome", List.of(drop("clochette_fantome", 1, 3, 100), drop("feuille_de_lys", 1, 2, 80))),
            Map.entry("hautes_herbes", List.of(drop("brins_d_herbe", 1, 3, 100))),
            Map.entry("orties", List.of(drop("feuille_d_ortie", 2, 4, 100))),
            Map.entry("chardon", List.of(drop("fleur_de_chardon", 1, 3, 100))),
            Map.entry("roseaux", List.of(drop("quenouille", 1, 3, 100), drop("brins_d_herbe", 1, 2, 60))),
            Map.entry("pissenlits", List.of(drop("fleur_de_pissenlit", 1, 3, 100))),
            Map.entry("coquelicots", List.of(drop("petale_de_coquelicot", 1, 3, 100))),
            Map.entry("marguerites", List.of(drop("marguerite", 2, 4, 100))),
            Map.entry("trefles", List.of(drop("trefle", 2, 5, 100), drop("ail_des_ours", 1, 2, 40))),
            Map.entry("tapis_de_mousse", List.of(drop("touffe_de_mousse", 1, 2, 100))),
            Map.entry("lierre", List.of(drop("feuille_de_lierre", 2, 4, 100), drop("tige_de_liane", 1, 1, 40))),
            Map.entry("buisson", List.of(drop("petite_branche", 1, 3, 100), drop("noisettes", 1, 3, 60))),
            Map.entry("buisson_sec", List.of(drop("petite_branche", 2, 4, 100))),
            Map.entry("jeune_bouleau", List.of(drop("petite_branche", 2, 4, 100), drop("ecorce_de_bouleau", 1, 2, 80))));

    /** Butin de départ d'une plante : ses morceaux et, une fois sur cinq, la plante entière à replanter. */
    public static List<Butin.Drop> base(String plante) {
        List<Butin.Drop> list = new ArrayList<>(BASE.getOrDefault(plante, List.of()));
        list.add(drop(plante, 1, 1, list.isEmpty() ? 100 : 20));
        return List.copyOf(list);
    }

    /** Tire le butin au sort. La plante elle-même revient dans la variante cueillie (seule, à deux ou en groupe). */
    static List<ItemStack> roll(BlockState state, List<Butin.Drop> butin, RandomSource random) {
        String self = PandoraMC.MODID + ":" + ((FloreBlock) state.getBlock()).plante();
        List<ItemStack> all = new ArrayList<>();
        for (Butin.Drop d : butin) {
            ItemStack stack = d.roll(random);
            if (stack.isEmpty()) continue;
            all.add(d.item().equals(self) ? new ItemStack(state.getBlock(), stack.getCount()) : stack);
        }
        return all;
    }

    // ---- JSON ----

    static JsonArray toJson(List<Butin.Drop> butin) {
        JsonArray a = new JsonArray();
        for (Butin.Drop d : butin) {
            JsonObject o = new JsonObject();
            o.addProperty("item", d.item());
            o.addProperty("min", d.min());
            o.addProperty("max", d.max());
            o.addProperty("chance", d.chance());
            a.add(o);
        }
        return a;
    }

    static List<Butin.Drop> fromJson(JsonArray a) {
        List<Butin.Drop> list = new ArrayList<>();
        for (JsonElement e : a) {
            if (list.size() >= Butin.MAX_DROPS) break;
            JsonObject o = e.getAsJsonObject();
            list.add(new Butin.Drop(o.get("item").getAsString(), o.get("min").getAsInt(), o.get("max").getAsInt(), o.get("chance").getAsInt(), true));
        }
        return List.copyOf(list);
    }

    /** « 2 Mûres, 1 Tige de ronce ». */
    static String noms(List<ItemStack> stacks) {
        StringBuilder s = new StringBuilder();
        for (ItemStack stack : stacks) {
            if (!s.isEmpty()) s.append(", ");
            s.append(stack.getCount()).append(' ').append(stack.getHoverName().getString());
        }
        return s.toString();
    }
}
