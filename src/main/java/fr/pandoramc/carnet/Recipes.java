package fr.pandoramc.carnet;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Les recettes du carnet, réglées en jeu (menu Systèmes › Nourriture › Recettes), gardées dans la sauvegarde
 * du monde et envoyées à tous les joueurs. Une recette : un plat (item + quantité), une méthode de cuisson,
 * jusqu'à 6 ingrédients dans l'ordre, un ustensile, comment on l'apprend (de base, page à trouver, cachée),
 * la rareté sur les pages et jusqu'à 3 astuces (un ingrédient en plus donne un bonus).
 * Les raretés sont aussi créées en jeu : un nom et un taux (chance qu'une page tire cette rareté).
 */
public final class Recipes {
    public static final List<String> METHODS = List.of("marmite", "poele", "grill", "planche", "main");
    /** Ustensile mis d'office sur les recettes de planche. */
    public static final String KNIFE = "pandoramc:couteau_de_cuisine";
    public static final List<String> LEARNS = List.of("base", "page", "cache");
    public static final List<String> BONUSES = List.of("nut2", "nut4", "jours2", "vit30", "regen10", "force30");
    public static final int MAX_RECIPES = 250, MAX_INGREDIENTS = 6, MAX_TIPS = 3, MAX_RARITIES = 8;

    /** Une rareté des pages : nom et taux (1 à 100) ; les taux sont comparés entre eux au tirage. */
    public record Rarity(String id, String name, int rate) {}

    /** Raretés de départ (gardées tant qu'on n'en a pas créé d'autres). */
    public static final List<Rarity> DEFAULT_RARITIES = List.of(
            new Rarity("commune", "Commune", 60), new Rarity("peu", "Peu commune", 30), new Rarity("rare", "Rare", 10));

    /** Tout ce que règle le menu : les raretés puis les recettes. */
    public record State(List<Rarity> rarities, List<Recipe> recipes) {
        public static final State EMPTY = new State(DEFAULT_RARITIES, List.of());
    }

    /** Un ingrédient (id complet) et sa quantité. */
    public record Ing(String item, int count) {}

    /**
     * Une astuce : un ingrédient en plus (id complet), le bonus qu'il donne et quand le mettre :
     * {@link #ANY} = n'importe quand, 0 = en premier, k = après l'ingrédient k, {@link #END} = à la fin.
     */
    public record Tip(String item, String bonus, int when) {
        public static final int ANY = -1, END = 99;

        /** Le moment, ramené aux ingrédients de la recette (un « après k » trop loin devient « à la fin »). */
        public int when(int ingredients) {
            if (when < 0 || ingredients == 0) return ANY;
            if (when == 0) return 0;
            return when >= ingredients ? END : when;
        }
    }

    public record Recipe(String id, String name, String result, int count, String method, int seconds, String tool,
                         List<Ing> ingredients, String learn, String rarity, List<Tip> tips) {

        /** Sur la planche à découper, il faut toujours un couteau de cuisine (Ethan) : on le met d'office. */
        public Recipe {
            if ("planche".equals(method) && (tool == null || tool.isEmpty())) tool = KNIFE;
        }

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            o.addProperty("nom", name);
            o.addProperty("plat", result);
            o.addProperty("qte", count);
            o.addProperty("meth", method);
            o.addProperty("sec", seconds);
            o.addProperty("ust", tool);
            JsonArray ing = new JsonArray();
            for (Ing i : ingredients) {
                JsonArray e = new JsonArray();
                e.add(i.item());
                e.add(i.count());
                ing.add(e);
            }
            o.add("ing", ing);
            o.addProperty("app", learn);
            o.addProperty("rar", rarity);
            JsonArray ast = new JsonArray();
            for (Tip t : tips) {
                JsonArray e = new JsonArray();
                e.add(t.item());
                e.add(t.bonus());
                e.add(t.when());
                ast.add(e);
            }
            o.add("ast", ast);
            return o;
        }

        static Recipe fromJson(JsonObject o, List<String> rarityIds) {
            String id = str(o, "id", "");
            if (id.isEmpty() || id.length() > 32) return null;
            String result = item(str(o, "plat", ""));
            List<Ing> ing = new ArrayList<>();
            if (o.has("ing")) {
                for (JsonElement e : o.getAsJsonArray("ing")) {
                    JsonArray a = e.getAsJsonArray();
                    String it = item(a.get(0).getAsString());
                    if (!it.isEmpty() && ing.size() < MAX_INGREDIENTS) ing.add(new Ing(it, Math.clamp(a.get(1).getAsInt(), 1, 64)));
                }
            }
            List<Tip> tips = new ArrayList<>();
            if (o.has("ast")) {
                for (JsonElement e : o.getAsJsonArray("ast")) {
                    JsonArray a = e.getAsJsonArray();
                    String it = item(a.get(0).getAsString());
                    String b = a.get(1).getAsString();
                    int when = a.size() > 2 ? a.get(2).getAsInt() : Tip.ANY;
                    when = when < 0 ? Tip.ANY : when > MAX_INGREDIENTS ? Tip.END : when;
                    if (!it.isEmpty() && BONUSES.contains(b) && tips.size() < MAX_TIPS) tips.add(new Tip(it, b, when));
                }
            }
            String name = str(o, "nom", "").strip();
            return new Recipe(id, name.length() > 40 ? name.substring(0, 40) : name, result,
                    o.has("qte") ? Math.clamp(o.get("qte").getAsInt(), 1, 64) : 1,
                    oneOf(str(o, "meth", ""), METHODS),
                    o.has("sec") ? Math.clamp(o.get("sec").getAsInt(), 0, 3600) : 30,
                    item(str(o, "ust", "")),
                    List.copyOf(ing), oneOf(str(o, "app", "page"), LEARNS), oneOf(str(o, "rar", ""), rarityIds), List.copyOf(tips));
        }
    }

    private static String str(JsonObject o, String key, String def) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : def;
    }

    private static String oneOf(String value, List<String> allowed) {
        return allowed.contains(value) ? value : allowed.get(0);
    }

    /** Id d'item valide, ou "" (case vide). */
    private static String item(String id) {
        ResourceLocation rl = id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return rl == null ? "" : rl.toString();
    }

    /** Recettes de départ des plats de viande de mobs ; ajoutées une seule fois, ensuite modifiables ou supprimables en jeu. */
    private static final List<Recipe> STARTERS = List.of(
            starter("brochettes_de_rat", 1, "planche", 0, "page", "commune", new Ing("viande_de_rat_cuite", 2), new Ing("tomate", 1), new Ing("champignon", 1)),
            starter("civet_de_mulot", 3, "marmite", 40, "page", "commune", new Ing("viande_de_mulot", 2), new Ing("pomme_de_terre", 1), new Ing("champignon", 1)),
            starter("steak_de_fossoyeur", 1, "poele", 30, "page", "peu", new Ing("viande_de_fossoyeur", 1), new Ing("beurre", 1), new Ing("pomme_de_terre", 1)),
            starter("emince_de_veilleur", 1, "poele", 30, "page", "peu", new Ing("viande_de_veilleur", 1), new Ing("champignon", 2), new Ing("lait", 1)),
            starter("ragout_du_boucher", 3, "marmite", 45, "cache", "rare", new Ing("viande_humaine", 2), new Ing("pomme_de_terre", 1), new Ing("tomate", 1)),
            starter("roti_du_boucher", 1, "poele", 40, "cache", "rare", new Ing("viande_humaine", 2), new Ing("beurre", 1), new Ing("champignon", 1)));

    /** Plats de survie (cueillette, chasse, conserves) ; ajoutés une seule fois aux mondes déjà commencés. */
    private static final List<Recipe> SURVIE = List.of(
            starter("soupe_d_orties", 3, "marmite", 35, "base", "commune", new Ing("feuille_d_ortie", 3), new Ing("pomme_de_terre", 1), new Ing("sel", 1)),
            starter("soupe_de_champignons_des_bois", 3, "marmite", 40, "base", "commune", new Ing("cepe_frais", 2), new Ing("girolle", 2), new Ing("ail_des_ours", 1)),
            starter("bouillon_d_os", 3, "marmite", 45, "base", "commune", new Ing("os", 2), new Ing("sel", 1), new Ing("ail_des_ours", 1)),
            starter("potee_de_sanglier", 4, "marmite", 50, "base", "commune", new Ing("viande_de_sanglier", 1), new Ing("pomme_de_terre", 2), new Ing("carotte", 1)),
            starter("civet_de_lievre", 3, "marmite", 50, "page", "commune", new Ing("viande_de_lievre", 1), new Ing("champignon", 1), new Ing("oignon", 1), new Ing("mures", 1)),
            starter("daube_de_cerf", 4, "marmite", 60, "page", "commune", new Ing("viande_de_cerf", 1), new Ing("carotte", 2), new Ing("cepe_frais", 1)),
            starter("ragout_de_castor", 4, "marmite", 50, "page", "commune", new Ing("viande_de_castor", 1), new Ing("boite_de_haricots", 1), new Ing("oignon", 1)),
            starter("cassoulet_de_fortune", 4, "marmite", 45, "base", "commune", new Ing("boite_de_haricots", 2), new Ing("bacon", 1), new Ing("boite_de_tomates", 1)),
            starter("chili_du_bunker", 4, "marmite", 40, "base", "commune", new Ing("boite_de_haricots", 1), new Ing("boite_de_mais", 1), new Ing("boite_de_corned_beef", 1)),
            starter("soupe_de_lentilles", 3, "marmite", 40, "base", "commune", new Ing("lentilles", 2), new Ing("carotte", 1), new Ing("cube_de_bouillon", 1)),
            starter("veloute_de_mais", 3, "marmite", 35, "base", "commune", new Ing("boite_de_mais", 1), new Ing("pomme_de_terre", 1), new Ing("lait_concentre", 1)),
            starter("riz_aux_pois_chiches", 4, "marmite", 35, "base", "commune", new Ing("paquet_de_riz", 1), new Ing("boite_de_pois_chiches", 1), new Ing("cube_de_bouillon", 1)),
            starter("bouillie_de_glands", 2, "marmite", 40, "base", "commune", new Ing("glands", 3), new Ing("miel", 1)),
            starter("compote_de_mures", 3, "marmite", 25, "base", "commune", new Ing("mures", 3), new Ing("sucre", 1)),
            starter("pates_au_thon", 4, "marmite", 35, "base", "commune", new Ing("paquet_de_pates", 1), new Ing("boite_de_thon", 1), new Ing("boite_de_tomates", 1)),
            starter("soupe_du_pecheur", 3, "marmite", 40, "base", "commune", new Ing("filet_de_poisson", 1), new Ing("minecraft:kelp", 1), new Ing("pomme_de_terre", 1)),
            starter("poelee_de_cepes", 1, "poele", 25, "base", "commune", new Ing("cepe_frais", 2), new Ing("ail_des_ours", 1), new Ing("graisse_animale", 1)),
            starter("omelette_aux_orties", 1, "poele", 20, "base", "commune", new Ing("oeuf", 2), new Ing("feuille_d_ortie", 1), new Ing("sel", 1)),
            starter("galettes_de_glands", 1, "poele", 25, "base", "commune", new Ing("glands", 2), new Ing("sel", 1), new Ing("graisse_animale", 1)),
            starter("rosti_du_campeur", 1, "poele", 30, "base", "commune", new Ing("pomme_de_terre", 2), new Ing("oignon", 1), new Ing("graisse_animale", 1)),
            starter("hachis_de_corned_beef", 1, "poele", 25, "base", "commune", new Ing("boite_de_corned_beef", 1), new Ing("pomme_de_terre", 1), new Ing("oignon", 1)),
            starter("raviolis_dores", 1, "poele", 20, "base", "commune", new Ing("boite_de_raviolis", 1), new Ing("ail_des_ours", 1)),
            starter("steak_d_ours_aux_mures", 1, "poele", 35, "page", "commune", new Ing("viande_d_ours", 1), new Ing("mures", 2)),
            starter("lievre_aux_girolles", 1, "poele", 30, "page", "commune", new Ing("viande_de_lievre", 1), new Ing("girolle", 2), new Ing("graisse_animale", 1)),
            starter("haricots_au_lard", 1, "poele", 20, "base", "commune", new Ing("boite_de_haricots", 1), new Ing("bacon", 2)),
            starter("galettes_de_thon", 1, "poele", 25, "base", "commune", new Ing("boite_de_thon", 1), new Ing("oeuf", 1), new Ing("farine", 1)),
            starter("beignets_de_pissenlit", 1, "poele", 20, "page", "commune", new Ing("fleur_de_pissenlit", 2), new Ing("farine", 1), new Ing("huile", 1)),
            starter("chenille_sautee_aux_epices", 1, "poele", 25, "page", "commune", new Ing("chair_de_chenille", 2), new Ing("pot_d_epices", 1), new Ing("huile", 1)),
            starter("brochettes_de_sanglier_crues", 1, "planche", 0, "base", "commune", new Ing("viande_de_sanglier", 1), new Ing("petite_branche", 1), new Ing("oignon", 1), new Ing("champignon", 1)),
            starter("brochettes_de_champignons_crues", 1, "planche", 0, "base", "commune", new Ing("petite_branche", 1), new Ing("cepe_frais", 1), new Ing("girolle", 1), new Ing("pleurote", 1)),
            starter("poisson_a_l_ail_des_ours_cru", 1, "planche", 0, "base", "commune", new Ing("filet_de_poisson", 1), new Ing("ail_des_ours", 1), new Ing("sel", 1)),
            starter("saucisses_de_gibier_crues", 1, "planche", 0, "page", "commune", new Ing("viande_de_cerf", 1), new Ing("graisse_animale", 1), new Ing("sel", 1)),
            starter("pommes_de_terre_farcies_crues", 1, "planche", 0, "base", "commune", new Ing("pomme_de_terre", 2), new Ing("boite_de_thon", 1), new Ing("fromage", 1)),
            starter("lievre_a_la_moutarde_cru", 1, "planche", 0, "page", "commune", new Ing("viande_de_lievre", 1), new Ing("moutarde", 1)),
            starter("salade_de_pissenlit", 1, "planche", 0, "base", "commune", new Ing("fleur_de_pissenlit", 2), new Ing("trefle", 1), new Ing("noisettes", 1)),
            starter("salade_du_placard", 2, "planche", 0, "base", "commune", new Ing("boite_de_haricots", 1), new Ing("boite_de_mais", 1), new Ing("boite_de_pois_chiches", 1)),
            starter("tartine_de_sardines", 1, "planche", 0, "base", "commune", new Ing("pain", 1), new Ing("boite_de_sardines", 1)),
            starter("pemmican", 2, "planche", 0, "page", "commune", new Ing("viande_de_cerf_cuite", 1), new Ing("graisse_animale", 1), new Ing("mures", 2)),
            starter("melange_du_randonneur", 2, "planche", 0, "base", "commune", new Ing("noisettes", 2), new Ing("raisin", 1), new Ing("barre_chocolatee", 1)),
            starter("peches_aux_noisettes", 2, "planche", 0, "base", "commune", new Ing("boite_de_peches", 1), new Ing("noisettes", 1), new Ing("miel", 1)));

    /** Plats de la ferme, desserts, boissons chaudes, séchés et plats de fête ; ajoutés une seule fois aux mondes déjà commencés. */
    private static final List<Recipe> FERME = List.of(
            starter("navarin_de_mouton", 4, "marmite", 50, "base", "commune", new Ing("minecraft:mutton", 1), new Ing("carotte", 1), new Ing("petits_pois", 1), new Ing("pomme_de_terre", 1)),
            starter("curry_de_mouton", 4, "marmite", 45, "page", "commune", new Ing("minecraft:mutton", 1), new Ing("pot_d_epices", 1), new Ing("lait", 1), new Ing("oignon", 1)),
            starter("poule_au_pot", 4, "marmite", 50, "base", "commune", new Ing("poulet_cru", 1), new Ing("carotte", 2), new Ing("pomme_de_terre", 1), new Ing("oignon", 1)),
            starter("boeuf_aux_raisins", 4, "marmite", 60, "page", "commune", new Ing("boeuf_cru", 2), new Ing("raisin", 1), new Ing("carotte", 1), new Ing("champignon", 1)),
            starter("soupe_a_l_oignon", 3, "marmite", 40, "base", "commune", new Ing("oignon", 3), new Ing("pain", 1), new Ing("fromage", 1)),
            starter("pot_au_feu", 4, "marmite", 55, "base", "commune", new Ing("boeuf_cru", 1), new Ing("os", 1), new Ing("carotte", 1), new Ing("pomme_de_terre", 1)),
            starter("petit_sale_aux_lentilles", 4, "marmite", 50, "base", "commune", new Ing("cotelette_de_porc_crue", 1), new Ing("lentilles", 2), new Ing("carotte", 1)),
            starter("blanquette_de_dinde", 4, "marmite", 50, "page", "commune", new Ing("dinde_crue", 1), new Ing("lait", 1), new Ing("champignon", 1), new Ing("carotte", 1)),
            starter("cerf_du_reveillon", 4, "marmite", 60, "page", "rare", new Ing("viande_de_cerf", 1), new Ing("morille", 1), new Ing("mures", 1), new Ing("noisettes", 1)),
            starter("tisane_d_ortie", 3, "marmite", 20, "base", "commune", new Ing("feuille_d_ortie", 2), new Ing("miel", 1)),
            starter("tisane_de_coquelicot", 3, "marmite", 20, "base", "commune", new Ing("petale_de_coquelicot", 3), new Ing("miel", 1)),
            starter("cafe_de_glands", 3, "marmite", 25, "base", "commune", new Ing("glands", 2), new Ing("sucre", 1)),
            starter("chocolat_chaud", 3, "marmite", 20, "base", "commune", new Ing("lait", 1), new Ing("barre_chocolatee", 1), new Ing("sucre", 1)),
            starter("raisin_chaud_aux_epices", 3, "marmite", 25, "page", "peu", new Ing("raisin", 2), new Ing("orange", 1), new Ing("pot_d_epices", 1)),
            starter("riz_au_lait", 4, "marmite", 35, "base", "commune", new Ing("lait", 2), new Ing("paquet_de_riz", 1), new Ing("sucre", 1)),
            starter("confiture_de_fraises", 4, "marmite", 40, "base", "commune", new Ing("fraise", 3), new Ing("sucre", 2)),
            starter("pain_de_campement", 2, "poele", 30, "base", "commune", new Ing("farine", 2), new Ing("sel", 1)),
            starter("escalope_de_dinde_panee", 1, "poele", 30, "base", "commune", new Ing("dinde_crue", 1), new Ing("oeuf", 1), new Ing("pain", 1)),
            starter("mouton_aux_haricots_verts", 1, "poele", 30, "base", "commune", new Ing("minecraft:mutton", 1), new Ing("haricot_vert", 2), new Ing("beurre", 1)),
            starter("poulet_miel_citron", 1, "poele", 30, "base", "commune", new Ing("poulet_cru", 1), new Ing("citron", 1), new Ing("miel", 1)),
            starter("boeuf_aux_oignons", 1, "poele", 30, "base", "commune", new Ing("boeuf_cru", 1), new Ing("oignon", 2), new Ing("beurre", 1)),
            starter("porc_aux_pommes", 1, "poele", 30, "page", "commune", new Ing("cotelette_de_porc_crue", 1), new Ing("pomme", 2), new Ing("beurre", 1)),
            starter("tarte_tatin", 2, "poele", 35, "page", "peu", new Ing("pomme", 2), new Ing("sucre", 1), new Ing("farine", 1)),
            starter("clafoutis_aux_mures", 2, "poele", 35, "base", "commune", new Ing("mures", 1), new Ing("oeuf", 1), new Ing("lait", 1), new Ing("farine", 1)),
            starter("bananes_flambees", 1, "poele", 20, "page", "peu", new Ing("banane", 2), new Ing("sucre", 1), new Ing("bourbon", 1)),
            starter("gateau_au_chocolat", 3, "poele", 40, "page", "peu", new Ing("barre_chocolatee", 2), new Ing("oeuf", 1), new Ing("farine", 1)),
            starter("cookies_aux_noisettes", 3, "poele", 25, "base", "commune", new Ing("farine", 1), new Ing("beurre", 1), new Ing("sucre", 1), new Ing("noisettes", 1)),
            starter("dinde_farcie_crue", 1, "planche", 0, "page", "rare", new Ing("dinde_crue", 1), new Ing("pain", 1), new Ing("noisettes", 1), new Ing("ail_des_ours", 1)),
            starter("gigot_de_mouton_cru", 1, "planche", 0, "page", "peu", new Ing("minecraft:mutton", 2), new Ing("ail_des_ours", 1), new Ing("sel", 1)),
            starter("viande_sechee_crue", 2, "planche", 0, "base", "commune", new Ing("boeuf_cru", 1), new Ing("sel", 2), new Ing("pot_d_epices", 1)),
            starter("poisson_fume_cru", 1, "planche", 0, "base", "commune", new Ing("filet_de_poisson", 1), new Ing("sel", 1), new Ing("petite_branche", 1)),
            starter("travers_de_porc_au_miel_crus", 1, "planche", 0, "base", "commune", new Ing("cotelette_de_porc_crue", 2), new Ing("miel", 1)),
            starter("champignons_seches_crus", 1, "planche", 0, "base", "commune", new Ing("cepe_frais", 2), new Ing("morille", 1), new Ing("petite_branche", 1)),
            starter("saucisson_sec", 2, "planche", 0, "page", "commune", new Ing("viande_de_sanglier_cuite", 1), new Ing("graisse_animale", 1), new Ing("sel", 1)),
            starter("fruits_seches", 2, "planche", 0, "base", "commune", new Ing("pomme", 1), new Ing("banane", 1), new Ing("raisin", 1)),
            starter("salade_de_fruits", 2, "planche", 0, "base", "commune", new Ing("pomme", 1), new Ing("banane", 1), new Ing("fraise", 1), new Ing("orange", 1)),
            starter("barres_de_cereales", 2, "planche", 0, "base", "commune", new Ing("ble", 1), new Ing("miel", 1), new Ing("noisettes", 1), new Ing("raisin", 1)),
            starter("sandwich_a_la_dinde", 1, "planche", 0, "base", "commune", new Ing("pain", 1), new Ing("dinde_cuite", 1), new Ing("laitue", 1), new Ing("tomate", 1)),
            starter("plateau_du_fermier", 2, "planche", 0, "base", "commune", new Ing("pain", 1), new Ing("fromage", 1), new Ing("jambon", 1), new Ing("raisin", 1)),
            starter("buche_de_fete", 3, "planche", 0, "page", "rare", new Ing("biscuits", 1), new Ing("barre_chocolatee", 1), new Ing("lait_concentre", 1), new Ing("sucre", 1)));

    /** Boissons fraîches préparées sur la planche ; ajoutées une seule fois aux mondes déjà commencés. */
    private static final List<Recipe> BOISSONS = List.of(
            starter("citronnade", 2, "planche", 0, "base", "commune", new Ing("bouteille_eau", 1), new Ing("citron", 2), new Ing("sucre", 1)),
            starter("jus_d_orange", 2, "planche", 0, "base", "commune", new Ing("bouteille_vide", 1), new Ing("orange", 3)),
            starter("jus_de_pomme", 2, "planche", 0, "base", "commune", new Ing("bouteille_vide", 1), new Ing("pomme", 3)),
            starter("jus_de_carotte", 2, "planche", 0, "page", "commune", new Ing("bouteille_vide", 1), new Ing("carotte", 3)),
            starter("smoothie_fraise_banane", 2, "planche", 0, "base", "commune", new Ing("fraise", 2), new Ing("banane", 1), new Ing("lait", 1)),
            starter("milkshake_au_chocolat", 2, "planche", 0, "page", "commune", new Ing("lait", 1), new Ing("glace", 1), new Ing("barre_chocolatee", 1)),
            starter("eau_au_concombre", 2, "planche", 0, "base", "commune", new Ing("bouteille_eau", 1), new Ing("concombre", 1), new Ing("trefle", 1)),
            starter("sirop_de_mures", 2, "planche", 0, "base", "commune", new Ing("bouteille_eau", 1), new Ing("mures", 2), new Ing("sucre", 1)),
            starter("lait_de_noisettes", 2, "planche", 0, "base", "commune", new Ing("bouteille_eau", 1), new Ing("noisettes", 3)),
            starter("boisson_du_coureur", 2, "planche", 0, "page", "commune", new Ing("bouteille_eau", 1), new Ing("miel", 1), new Ing("sel", 1), new Ing("citron", 1)));

    private static Recipe starter(String dish, int count, String method, int seconds, String learn, String rarity, Ing... ings) {
        List<Ing> list = new ArrayList<>();
        for (Ing i : ings) list.add(new Ing(i.item().contains(":") ? i.item() : PandoraMC.MODID + ":" + i.item(), i.count()));
        String id = "base_" + dish;
        return new Recipe(id.length() > 32 ? id.substring(0, 32) : id, "", PandoraMC.MODID + ":" + dish, count, method, seconds, "", List.copyOf(list), learn, rarity, List.of());
    }

    /** Les plats qui n'avaient pas encore de recette. */
    private static final List<Recipe> AUTRES = List.of(
            starter("chili_con_carne", 4, "marmite", 45, "page", "commune", new Ing("boeuf_cru", 1), new Ing("haricot_vert", 2), new Ing("tomate", 2)),
            starter("compote_de_pommes", 3, "marmite", 25, "base", "commune", new Ing("pomme", 3), new Ing("sucre", 1)),
            starter("hachis_parmentier", 4, "marmite", 45, "page", "commune", new Ing("boeuf_cru", 1), new Ing("pomme_de_terre", 2), new Ing("fromage", 1)),
            starter("mac_and_cheese", 3, "marmite", 30, "base", "commune", new Ing("pates", 2), new Ing("fromage", 1), new Ing("lait", 1)),
            starter("puree_maison", 3, "marmite", 30, "base", "commune", new Ing("pomme_de_terre", 3), new Ing("beurre", 1), new Ing("lait", 1)),
            starter("ragout_de_viande", 4, "marmite", 50, "base", "commune", new Ing("boeuf_cru", 2), new Ing("carotte", 1), new Ing("pomme_de_terre", 1), new Ing("oignon", 1)),
            starter("ramen", 3, "marmite", 35, "page", "peu", new Ing("nouilles", 2), new Ing("oeuf", 1), new Ing("cotelette_de_porc_crue", 1), new Ing("cube_de_bouillon", 1)),
            starter("ratatouille", 3, "marmite", 40, "page", "commune", new Ing("tomate", 2), new Ing("courgette", 2), new Ing("oignon", 1), new Ing("huile", 1)),
            starter("soupe_de_legumes", 3, "marmite", 35, "base", "commune", new Ing("carotte", 2), new Ing("pomme_de_terre", 1), new Ing("oignon", 1), new Ing("petits_pois", 1)),
            starter("soupe_de_tomate", 3, "marmite", 30, "base", "commune", new Ing("tomate", 3), new Ing("sel", 1)),
            starter("spaghetti_boulettes", 3, "marmite", 40, "page", "commune", new Ing("pates", 2), new Ing("tomate", 2), new Ing("boeuf_cru", 1)),
            starter("tartiflette", 4, "marmite", 45, "page", "peu", new Ing("pomme_de_terre", 2), new Ing("bacon", 1), new Ing("oignon", 1), new Ing("fromage", 1)),
            starter("bol_de_pate", 2, "marmite", 25, "base", "commune", new Ing("pates", 2), new Ing("sel", 1)),
            starter("bol_de_ragout", 3, "marmite", 45, "base", "commune", new Ing("cotelette_de_porc_crue", 1), new Ing("champignon", 2), new Ing("pomme_de_terre", 1)),
            starter("bol_de_riz", 2, "marmite", 25, "base", "commune", new Ing("paquet_de_riz", 1), new Ing("sel", 1)),
            starter("burrito", 1, "poele", 25, "page", "commune", new Ing("boeuf_cru", 1), new Ing("haricot_vert", 1), new Ing("tomate", 1), new Ing("farine", 1)),
            starter("crepes_au_miel", 2, "poele", 20, "base", "commune", new Ing("farine", 1), new Ing("oeuf", 1), new Ing("lait", 1), new Ing("miel", 1)),
            starter("pancakes", 2, "poele", 20, "base", "commune", new Ing("farine", 1), new Ing("oeuf", 2), new Ing("sucre", 1)),
            starter("croque_monsieur", 1, "poele", 20, "base", "commune", new Ing("pain", 1), new Ing("jambon", 1), new Ing("fromage", 1)),
            starter("fish_and_chips", 1, "poele", 30, "page", "commune", new Ing("filet_de_poisson", 1), new Ing("pomme_de_terre", 2), new Ing("huile", 1)),
            starter("lasagnes", 2, "poele", 40, "page", "peu", new Ing("pates", 1), new Ing("boeuf_cru", 1), new Ing("tomate", 1), new Ing("fromage", 1)),
            starter("oeufs_au_bacon", 1, "poele", 15, "base", "commune", new Ing("oeuf", 2), new Ing("bacon", 1)),
            starter("omelette_aux_champignons", 1, "poele", 20, "base", "commune", new Ing("oeuf", 2), new Ing("champignon", 1)),
            starter("pad_thai", 1, "poele", 25, "page", "peu", new Ing("nouilles", 1), new Ing("oeuf", 1), new Ing("filet_de_poisson", 1), new Ing("citron", 1)),
            starter("paella", 3, "poele", 40, "page", "peu", new Ing("paquet_de_riz", 1), new Ing("filet_de_poisson", 1), new Ing("tomate", 1), new Ing("petits_pois", 1)),
            starter("pain_perdu", 1, "poele", 20, "base", "commune", new Ing("pain", 1), new Ing("oeuf", 1), new Ing("lait", 1), new Ing("sucre", 1)),
            starter("pizza_margherita", 2, "poele", 35, "page", "peu", new Ing("farine", 1), new Ing("tomate", 1), new Ing("fromage", 1), new Ing("olives", 1)),
            starter("riz_cantonais", 2, "poele", 25, "page", "commune", new Ing("paquet_de_riz", 1), new Ing("oeuf", 1), new Ing("petits_pois", 1), new Ing("jambon", 1)),
            starter("taco_au_boeuf", 1, "poele", 20, "page", "commune", new Ing("boeuf_cru", 1), new Ing("epi_de_mais", 1), new Ing("laitue", 1)),
            starter("brochettes_de_boeuf", 1, "planche", 0, "base", "commune", new Ing("minecraft:cooked_beef", 1), new Ing("tomate", 1), new Ing("oignon", 1), new Ing("petite_branche", 1)),
            starter("burger", 1, "planche", 0, "page", "commune", new Ing("pain", 1), new Ing("minecraft:cooked_beef", 1), new Ing("laitue", 1), new Ing("fromage", 1)),
            starter("hot_dog", 1, "planche", 0, "base", "commune", new Ing("pain", 1), new Ing("saucisses_de_gibier", 1), new Ing("moutarde", 1)),
            starter("salade_de_poulet", 1, "planche", 0, "base", "commune", new Ing("laitue", 1), new Ing("minecraft:cooked_chicken", 1), new Ing("tomate", 1)),
            starter("sandwich_au_jambon", 1, "planche", 0, "base", "commune", new Ing("pain", 1), new Ing("jambon", 1), new Ing("laitue", 1), new Ing("beurre", 1)),
            starter("steak_pommes_de_terre", 1, "planche", 0, "base", "commune", new Ing("minecraft:cooked_beef", 1), new Ing("minecraft:baked_potato", 2)),
            starter("poisson_grille_au_citron", 1, "planche", 0, "base", "commune", new Ing("filet_de_poisson_cuit", 1), new Ing("citron", 1)),
            starter("epi_de_mais_grille", 1, "planche", 0, "base", "commune", new Ing("epi_de_mais", 1), new Ing("beurre", 1)),
            starter("tarte_aux_myrtilles", 2, "planche", 0, "page", "commune", new Ing("farine", 1), new Ing("mures", 2), new Ing("beurre", 1)),
            starter("donut_rose", 2, "planche", 0, "page", "commune", new Ing("pain", 1), new Ing("sucre", 1), new Ing("huile", 1), new Ing("fraise", 1)),
            starter("donut_chocolat", 2, "planche", 0, "page", "commune", new Ing("pain", 1), new Ing("sucre", 1), new Ing("huile", 1), new Ing("barre_chocolatee", 1)),
            starter("donut_blanc_noir", 2, "planche", 0, "page", "commune", new Ing("pain", 1), new Ing("sucre", 1), new Ing("huile", 1), new Ing("lait", 1)),
            starter("bacon", 2, "planche", 0, "base", "commune", new Ing("porc_cru", 1), new Ing("sel", 1)),
            starter("jambon", 2, "planche", 0, "base", "commune", new Ing("cotelette_de_porc_crue", 1), new Ing("sel", 1)),
            starter("pain", 2, "planche", 0, "base", "commune", new Ing("farine", 3), new Ing("bouteille_eau", 1)),
            starter("pates", 3, "planche", 0, "base", "commune", new Ing("farine", 2), new Ing("oeuf", 1)),
            starter("nouilles", 3, "planche", 0, "base", "commune", new Ing("farine", 2), new Ing("huile", 1), new Ing("bouteille_eau", 1)),
            starter("biscuits", 3, "planche", 0, "base", "commune", new Ing("farine", 1), new Ing("beurre", 1), new Ing("sucre", 1)),
            starter("ration_militaire", 1, "planche", 0, "page", "peu", new Ing("biscuits", 1), new Ing("boite_de_corned_beef", 1), new Ing("barre_chocolatee", 1), new Ing("bouteille_eau", 1)));

    /** Mondes d'avant la pêche : les recettes de départ au poisson prennent les filets du mod, plus la morue de Minecraft. */
    private static Recipe pecheDuMod(Recipe r) {
        if (!r.id().startsWith("base_") || r.ingredients().stream().noneMatch(i -> PECHE.containsKey(i.item()))) return r;
        return new Recipe(r.id(), r.name(), r.result(), r.count(), r.method(), r.seconds(), r.tool(),
                r.ingredients().stream().map(i -> new Ing(PECHE.getOrDefault(i.item(), i.item()), i.count())).toList(), r.learn(), r.rarity(), r.tips());
    }

    private static final java.util.Map<String, String> PECHE = java.util.Map.of("minecraft:cod", PandoraMC.MODID + ":filet_de_poisson",
            "minecraft:salmon", PandoraMC.MODID + ":filet_de_poisson", "minecraft:cooked_cod", PandoraMC.MODID + ":filet_de_poisson_cuit");

    /** Ajoute les recettes de départ qui manquent (rareté remplacée par la première si elle n'existe plus). */
    private static void addStarters(List<Recipe> starters, List<Recipe> recipes, List<String> rarityIds) {
        for (Recipe r : starters) {
            if (recipes.size() >= MAX_RECIPES || recipes.stream().anyMatch(x -> x.id().equals(r.id()) || x.result().equals(r.result()))) continue;
            recipes.add(new Recipe(r.id(), r.name(), r.result(), r.count(), r.method(), r.seconds(), r.tool(), r.ingredients(),
                    r.learn(), oneOf(r.rarity(), rarityIds), r.tips()));
        }
    }

    private static volatile State current = State.EMPTY;
    /** Côté client : appelé quand de nouvelles recettes arrivent (pour rafraîchir le menu ouvert). */
    public static Runnable listener = () -> {};

    private Recipes() {}

    public static List<Recipe> all() {
        return current.recipes();
    }

    public static List<Rarity> rarities() {
        return current.rarities();
    }

    public static Recipe get(String id) {
        if (id == null) return null;
        for (Recipe r : current.recipes()) if (r.id().equals(id)) return r;
        return null;
    }

    /** La rareté de cet id (la première s'il n'existe plus). */
    /** Couleur d'une rareté (même ordre que dans l'éditeur Nourriture › Recettes). */
    public static int rarityColor(String id) {
        int[] colors = {0xC8CBD0, 0x8BE0A8, 0x5AC8FA, 0xBF8BFF, 0xFFD27A, 0xFF8A80, 0xFFB340, 0x7FE3E0};
        List<Rarity> list = current.rarities();
        for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(id)) return colors[i % colors.length];
        return colors[0];
    }

    public static Rarity rarity(String id) {
        for (Rarity r : current.rarities()) if (r.id().equals(id)) return r;
        return current.rarities().get(0);
    }

    public static void set(State state) {
        current = state;
    }

    /** Les recettes qu'on peut trouver sur une page. */
    public static List<Recipe> pageRecipes() {
        return current.recipes().stream().filter(r -> r.learn().equals("page")).toList();
    }

    /**
     * Une recette « page à trouver » au hasard ; null s'il n'y en a aucune.
     * On tire d'abord une rareté selon son taux (parmi celles qui ont au moins une recette), puis une de ses recettes.
     */
    public static Recipe draw(RandomSource random) {
        List<Recipe> pages = pageRecipes();
        if (pages.isEmpty()) return null;
        List<Rarity> used = new ArrayList<>();
        int total = 0;
        for (Rarity ra : current.rarities()) {
            if (pages.stream().anyMatch(r -> r.rarity().equals(ra.id()))) {
                used.add(ra);
                total += ra.rate();
            }
        }
        if (total <= 0) return pages.get(random.nextInt(pages.size()));
        int n = random.nextInt(total);
        Rarity picked = used.get(used.size() - 1);
        for (Rarity ra : used) {
            n -= ra.rate();
            if (n < 0) {
                picked = ra;
                break;
            }
        }
        String id = picked.id();
        List<Recipe> same = pages.stream().filter(r -> r.rarity().equals(id)).toList();
        return same.get(random.nextInt(same.size()));
    }

    public static ItemStack stack(String fullId) {
        ResourceLocation rl = fullId == null || fullId.isEmpty() ? null : ResourceLocation.tryParse(fullId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    /** Nom de la recette : celui choisi, sinon le nom du plat. */
    public static String displayName(Recipe r) {
        if (!r.name().isEmpty()) return r.name();
        ItemStack s = stack(r.result());
        return s.isEmpty() ? "Recette sans nom" : s.getHoverName().getString();
    }

    public static String methodName(String m) {
        return switch (m) {
            case "poele" -> "Poêle";
            case "grill" -> "Grill";
            case "planche" -> "Planche";
            case "main" -> "Sans cuisson";
            default -> "Marmite";
        };
    }

    public static String bonusName(String b) {
        return switch (b) {
            case "nut4" -> "plus nourrissant (+4)";
            case "jours2" -> "se garde 2 jours de plus";
            case "vit30" -> "effet Vitesse (30 s)";
            case "regen10" -> "effet Régénération (10 s)";
            case "force30" -> "effet Force (30 s)";
            default -> "plus nourrissant (+2)";
        };
    }

    /** Le bonus en mots RP, pour le carnet (Ethan : pas de « effet Force (30 s) »). */
    public static String bonusRp(String b) {
        return switch (b) {
            case "nut4" -> "cale vraiment l'estomac";
            case "jours2" -> "se garde plus longtemps";
            case "vit30" -> "boost d'énergie";
            case "regen10" -> "aide à guérir";
            case "force30" -> "plus de force";
            default -> "plus nourrissant";
        };
    }

    public static String toJson(State state) {
        JsonArray rar = new JsonArray();
        for (Rarity r : state.rarities()) {
            JsonObject e = new JsonObject();
            e.addProperty("id", r.id());
            e.addProperty("nom", r.name());
            e.addProperty("taux", r.rate());
            rar.add(e);
        }
        JsonArray list = new JsonArray();
        for (Recipe r : state.recipes()) list.add(r.toJson());
        JsonObject o = new JsonObject();
        o.add("raretes", rar);
        o.add("recettes", list);
        o.addProperty("v", 7);
        return o.toString();
    }

    public static State fromJson(String json) {
        if (json == null || json.isBlank()) {
            List<Recipe> all = new ArrayList<>(STARTERS);
            all.addAll(SURVIE);
            all.addAll(FERME);
            all.addAll(BOISSONS);
            all.addAll(AUTRES);
            return new State(DEFAULT_RARITIES, List.copyOf(all));
        }
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            List<Rarity> rarities = new ArrayList<>();
            List<String> rarityIds = new ArrayList<>();
            if (o.has("raretes")) {
                for (JsonElement e : o.getAsJsonArray("raretes")) {
                    JsonObject r = e.getAsJsonObject();
                    String id = str(r, "id", "");
                    if (id.isEmpty() || id.length() > 16 || rarityIds.contains(id) || rarities.size() >= MAX_RARITIES) continue;
                    String name = str(r, "nom", "").strip();
                    if (name.isEmpty()) name = "Rareté";
                    if (name.length() > 24) name = name.substring(0, 24);
                    rarities.add(new Rarity(id, name, r.has("taux") ? Math.clamp(r.get("taux").getAsInt(), 1, 100) : 10));
                    rarityIds.add(id);
                }
            }
            if (rarities.isEmpty()) {
                rarities.addAll(DEFAULT_RARITIES);
                for (Rarity r : DEFAULT_RARITIES) rarityIds.add(r.id());
            }
            List<Recipe> out = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            if (o.has("recettes")) {
                for (JsonElement e : o.getAsJsonArray("recettes")) {
                    Recipe r = Recipe.fromJson(e.getAsJsonObject(), rarityIds);
                    if (r != null && (!o.has("v") || o.get("v").getAsInt() < 7)) r = pecheDuMod(r);
                    if (r == null || ids.contains(r.id()) || out.size() >= MAX_RECIPES) continue;
                    ids.add(r.id());
                    out.add(r);
                }
            }
            if (!o.has("v")) addStarters(STARTERS, out, rarityIds);
            if (!o.has("v") || o.get("v").getAsInt() < 3) addStarters(SURVIE, out, rarityIds);
            if (!o.has("v") || o.get("v").getAsInt() < 4) addStarters(FERME, out, rarityIds);
            if (!o.has("v") || o.get("v").getAsInt() < 5) addStarters(BOISSONS, out, rarityIds);
            if (!o.has("v") || o.get("v").getAsInt() < 6) addStarters(AUTRES, out, rarityIds);
            return new State(List.copyOf(rarities), List.copyOf(out));
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : recettes illisibles", e);
            return State.EMPTY;
        }
    }

    // ---- sauvegarde ----

    static class Data extends SavedData {
        private String json = "";

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_recettes");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.json = tag.getString("Recettes");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Recettes", json);
            return tag;
        }
    }

    // ---- réseau ----

    /** Serveur → client : toutes les recettes. */
    public record AllPayload(String json) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "recettes_liste"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), AllPayload::json, AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un administrateur actualise les recettes. */
    public record SavePayload(String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "recettes_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 18), SavePayload::json, SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            current = fromJson(p.json());
            listener.run();
        }));
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, Recipes::handleSave);
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les recettes."), true);
                return;
            }
            current = fromJson(payload.json());
            String json = toJson(current);
            Data data = Data.get(player.server);
            data.json = json;
            data.setDirty();
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé les recettes ({})", player.getGameProfile().getName(), current.recipes().size());
            PacketDistributor.sendToAllPlayers(new AllPayload(json));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        current = fromJson(Data.get(event.getServer()).json);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        current = State.EMPTY;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AllPayload(toJson(current)));
        }
    }
}
