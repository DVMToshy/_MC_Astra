package fr.pandoramc.content;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.food.Expiry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.common.SimpleTier;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;

/**
 * Enregistre les items, les blocs et les dossiers (onglets créatifs) décrits dans content/,
 * le dossier rempli par la plateforme. Le build le transforme en index
 * (tabs.json, items.json, blocks.json, loot.json) rangés à côté de cette classe.
 *
 * Le champ "loot" (catégorie de loot) est déjà enregistré dans les index mais pas encore utilisé en jeu :
 * il servira aux tables de loot (coffres, zombies...).
 */
public final class ContentItems {
    /** Items de chaque dossier, dans l'ordre : id du dossier -> items. */
    public static final Map<String, List<DeferredItem<? extends Item>>> ITEMS_BY_TAB = new LinkedHashMap<>();

    private ContentItems() {}

    public static void register() {
        JsonArray tabs = readIndex("tabs.json");
        ItemEdits.loadIndexes();
        for (JsonElement tab : tabs) {
            ITEMS_BY_TAB.put(tab.getAsJsonObject().get("id").getAsString(), new ArrayList<>());
        }

        int count = 0;
        for (JsonElement element : readIndex("items.json")) {
            JsonObject json = element.getAsJsonObject();
            String id = json.get("id").getAsString();
            DeferredItem<Item> item = PandoraMC.ITEMS.register(id, () -> create(json));
            ItemEdits.remember(json, "item");
            fr.pandoramc.inventory.Reserve.remember(id, json.get("tab").getAsString());
            if (json.has("equipement")) {
                // Cagoule, collier, gilet pare-balles, sac (avec ses places) ou montre : case d'équipement de l'inventaire.
                fr.pandoramc.inventory.Equipment.declare(id, json.get("equipement").getAsString(),
                        json.has("places") ? json.get("places").getAsInt() : 0);
            }
            if (json.has("food") && json.getAsJsonObject("food").has("expiryDays")) {
                Expiry.setContentDays(id, json.getAsJsonObject("food").get("expiryDays").getAsDouble());
            }
            if (json.has("food") && json.getAsJsonObject("food").has("thirst")) {
                fr.pandoramc.thirst.Thirst.setContent(id, json.getAsJsonObject("food").get("thirst").getAsInt());
            }
            if (json.has("cuisson")) {
                // Se cuit sur un grill (cuisine interactive).
                JsonObject c = json.getAsJsonObject("cuisson");
                fr.pandoramc.cuisine.Cuisine.addRecipe(id, c.get("resultat").getAsString(), c.get("duree").getAsDouble());
            }
            // La lance d'arrosage n'existe qu'attachée à son robinet : pas dans le créatif.
            if (!id.equals(fr.pandoramc.agriculture.Lance.ID)) ITEMS_BY_TAB.computeIfAbsent(json.get("tab").getAsString(), k -> new ArrayList<>()).add(item);
            count++;
        }
        int blocks = 0;
        GiantBlocks.init();
        for (JsonElement element : readIndex("blocks.json")) {
            JsonObject json = element.getAsJsonObject();
            String id = json.get("id").getAsString();
            if (json.has("porte")) {
                // Porte blindée : une vraie porte de deux blocs, ouverte par un digicode.
                var porte = Digicodes.porte(id, json);
                ItemEdits.remember(json, "block");
                ITEMS_BY_TAB.computeIfAbsent(json.get("tab").getAsString(), k -> new ArrayList<>())
                        .add(PandoraMC.ITEMS.register(id, () -> new net.minecraft.world.item.DoubleHighBlockItem(porte.get(), itemProperties(json))));
                blocks++;
                continue;
            }
            if (json.has("trappe")) {
                // Trappe de bunker : encastrée dans le sol, sur 2 x 2 blocs.
                var trappe = fr.pandoramc.trappe.Trappes.bloc(id, json.get("hardness").getAsFloat());
                ItemEdits.remember(json, "block");
                ITEMS_BY_TAB.computeIfAbsent(json.get("tab").getAsString(), k -> new ArrayList<>())
                        .add(PandoraMC.ITEMS.register(id, () -> new fr.pandoramc.trappe.TrappeItem(trappe.get(), itemProperties(json))));
                blocks++;
                continue;
            }
            DeferredBlock<ContentBlock> block = PandoraMC.BLOCKS.register(id, () -> {
                ContentBlock b = createBlock(json);
                b.setSwaps(swap(json, "poser"), swap(json, "retirer"));
                if (json.has("parties")) b.setParts(GiantBlocks.Parts.fromJson(json.getAsJsonArray("parties")));
                ItemEdits.LOURDS.forEach(json::remove);   // le bloc est fait : cette fiche reste en mémoire pour l'item
                return b;
            });
            ItemEdits.remember(json, "block");
            if (json.has("door")) {
                // Bloc qui s'ouvre au clic droit (coffre-fort...) : sa porte est un modèle à part.
                ContentDoors.add(block, ResourceLocation.parse(json.getAsJsonObject("door").get("model").getAsString()));
            }
            // Bloc agrandi au-delà de la taille max d'un modèle (draisine, cuve...) : le client agrandit son modèle.
            if (json.has("echelle") && json.get("echelle").getAsDouble() > 1.001) GiantBlocks.add(block, json.get("echelle").getAsFloat());
            if (json.has("ouvrants")) fr.pandoramc.epave.Epaves.add(block);
            if (json.has("labo")) fr.pandoramc.labo.Labo.addMachine(block);
            if (json.has("ambiance")) fr.pandoramc.ambiance.Ambiance.add(block);
            if (json.has("bac")) fr.pandoramc.agriculture.Agriculture.addBac(block);
            if (json.has("tuyau")) fr.pandoramc.agriculture.Agriculture.addTuyau(block);
            if (json.has("materiel")) fr.pandoramc.agriculture.Agriculture.addMateriel(block);
            if (json.has("eau")) fr.pandoramc.eau.Eau.add(block);
            if (json.has("engrais")) fr.pandoramc.agriculture.Agriculture.addEngrais(block);
            if (json.has("greffe")) fr.pandoramc.agriculture.Agriculture.addGreffe(block);
            if (json.has("ensachage")) fr.pandoramc.labo.Labo.addTable(id);
            if (json.has("grill")) fr.pandoramc.cuisine.Cuisine.addGrill(block);
            if (json.has("contenant")) fr.pandoramc.cuisine.Cuisine.addPot(block);
            if (json.has("affiches") && json.get("affiches").getAsBoolean()) fr.pandoramc.tableau.Tableaux.add(block);
            if (json.has("comptes") && json.get("comptes").getAsBoolean()) fr.pandoramc.comptes.Ledgers.add(block);
            if (json.has("plateau")) fr.pandoramc.plateau.Plateaux.add(block);
            if (json.has("casino")) fr.pandoramc.casino.Casino.add(block);
            if (json.has("cadre")) fr.pandoramc.cadre.Cadres.add(block);
            if (json.has("drapeau")) fr.pandoramc.blason.Drapeaux.add(block);
            if (json.has("amenager")) fr.pandoramc.tente.Tentes.add(block);
            if (json.has("digicode")) Digicodes.add(block);
            boolean catalogue = json.has("catalogue") && json.get("catalogue").getAsBoolean();
            if (catalogue) fr.pandoramc.catalogue.Catalogues.add(block);
            boolean immobilier = json.has("catalogue_immobilier") && json.get("catalogue_immobilier").getAsBoolean();
            if (immobilier) fr.pandoramc.immobilier.ImmobilierBlockEntity.add(block);
            boolean sonnette = json.has("sonnette") && json.get("sonnette").getAsBoolean();
            if (sonnette) fr.pandoramc.immobilier.SonnetteBlockEntity.add(block);
            DeferredItem<BlockItem> item = PandoraMC.ITEMS.register(id, () -> sonnette
                    ? new fr.pandoramc.immobilier.SonnetteItem(block.get(), itemProperties(json)) : immobilier
                    ? new fr.pandoramc.immobilier.ImmobilierItem(block.get(), itemProperties(json)) : catalogue
                    ? new fr.pandoramc.catalogue.CatalogueItem(block.get(), itemProperties(json))
                    : new BlockItem(block.get(), itemProperties(json)));
            // Lampe allumée : seul le bloc éteint est rangé dans l'inventaire créatif.
            // Générateur : seul le bloc éteint est rangé dans l'inventaire créatif (allumé / en panne = états).
            if (!json.has("allume") && (!json.has("generateur") || fr.pandoramc.generateur.GeneratorBlock.shownInTab(id, json.getAsJsonObject("generateur")))
                    && (!json.has("imprimante") || fr.pandoramc.imprimante.PrinterBlock.shownInTab(id, json.getAsJsonObject("imprimante")))
                    && (!json.has("composants") || fr.pandoramc.armes.ComposantsBlock.shownInTab(id, json.getAsJsonObject("composants")))
                    && (!json.has("carburant") || fr.pandoramc.carburant.FuelSourceBlock.shownInTab(id, json.getAsJsonObject("carburant")))) {
                ITEMS_BY_TAB.computeIfAbsent(json.get("tab").getAsString(), k -> new ArrayList<>()).add(item);
            }
            blocks++;
        }
        // Tenues : une pièce (tête, haut, bas, chaussures) = un item à mettre dans l'emplacement d'armure.
        int outfits = fr.pandoramc.outfit.Outfits.register(readIndex("outfits.json"), ITEMS_BY_TAB);
        PandoraMC.LOGGER.info("PandoraMC : {} item(s), {} bloc(s) et {} tenue(s) de contenu dans {} dossier(s)", count, blocks, outfits, ITEMS_BY_TAB.size());

        // Un onglet de l'inventaire créatif par dossier, dans l'ordre de la plateforme, puis des onglets
        // de réserve pour les dossiers créés en jeu (cachés tant qu'ils sont vides). Le nom et le contenu
        // de chaque onglet suivent les modifications faites en jeu (ItemEdits), sans redémarrer.
        List<String> tabIds = new ArrayList<>();
        for (JsonElement element : tabs) tabIds.add(element.getAsJsonObject().get("id").getAsString());
        for (int i = 1; i <= ItemEdits.EXTRA_TABS; i++) tabIds.add("extra_" + i);
        ResourceLocation previous = null;
        for (String tabId : tabIds) {
            String title = ItemEdits.TABS.getOrDefault(tabId, "Dossier");
            List<DeferredItem<? extends Item>> items = ITEMS_BY_TAB.computeIfAbsent(tabId, k -> new ArrayList<>());
            ResourceLocation before = previous;
            var holder = PandoraMC.CREATIVE_MODE_TABS.register("tab_" + tabId, () -> {
                CreativeModeTab.Builder builder = CreativeModeTab.builder()
                        .title(Component.literal(title))
                        .icon(() -> {
                            List<Item> shown = tabItems(tabId, items);
                            return shown.isEmpty() ? new ItemStack(Items.CHEST) : new ItemStack(shown.get(0));
                        })
                        .displayItems((parameters, output) -> tabItems(tabId, items).forEach(output::accept));
                if (before != null) builder.withTabsBefore(before);
                return builder.build();
            });
            ItemEdits.TAB_HOLDERS.put(tabId, holder);
            previous = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "tab_" + tabId);
        }
    }

    /** Items d'un onglet de l'inventaire créatif (ex. « plats », « ingredients »), avec les déplacements faits en jeu. */
    public static List<Item> itemsInTab(String tabId) {
        return tabItems(tabId, ITEMS_BY_TAB.getOrDefault(tabId, List.of()));
    }

    /** Items d'un onglet : ceux de la plateforme qui n'ont pas été déplacés, puis ceux déplacés dedans en jeu. */
    private static List<Item> tabItems(String tabId, List<DeferredItem<? extends Item>> items) {
        List<Item> out = new ArrayList<>();
        for (DeferredItem<? extends Item> item : items) {
            String id = item.getId().getPath();
            if (!ItemEdits.isContent(id) || tabId.equals(ItemEdits.tabOf(id))) out.add(item.get());
        }
        for (String id : ItemEdits.movedInto(tabId)) {
            Item item = ItemEdits.item(id);
            if (item != null && !out.contains(item)) out.add(item);
        }
        return out;
    }

    /** Fabrique le bloc Minecraft correspondant à une entrée de blocks.json. */
    private static ContentBlock createBlock(JsonObject json) {
        BlockBehaviour.Properties props = BlockBehaviour.Properties.of()
                .strength(json.get("hardness").getAsFloat())
                .sound(switch (json.get("sound").getAsString()) {
                    case "stone" -> SoundType.STONE;
                    case "metal" -> SoundType.METAL;
                    case "wool" -> SoundType.WOOL;
                    case "glass" -> SoundType.GLASS;
                    case "grass" -> SoundType.GRASS;
                    case "fungus" -> SoundType.FUNGUS;
                    default -> SoundType.WOOD;
                })
                .noOcclusion();
        if (json.has("pose")) {
            props.dynamicShape();
            props.offsetFunction = ContentBlock::lower;
        }
        int light = json.get("light").getAsInt();
        if (light > 0) props.lightLevel(state -> fr.pandoramc.flore.FloreBlock.light(state, light));
        if (!json.get("collision").getAsBoolean()) props.noCollission();
        // Hitbox : boîtes qui suivent les cubes du modèle (anciens index : une seule boîte "shape").
        JsonArray list = json.has("boxes") ? json.getAsJsonArray("boxes") : new JsonArray();
        if (list.isEmpty()) list.add(json.getAsJsonArray("shape"));
        double[][] box = new double[list.size()][];
        for (int b = 0; b < list.size(); b++) {
            JsonArray shape = list.get(b).getAsJsonArray();
            box[b] = new double[shape.size()];
            for (int i = 0; i < box[b].length; i++) box[b][i] = shape.get(i).getAsDouble();
        }
        if (json.has("ouvrants")) return fr.pandoramc.epave.EpaveBlock.fromJson(props, box, json);
        if (json.has("surfaces")) return fr.pandoramc.flore.FloreBlock.fromJson(props, box, json);
        if (json.has("generateur")) {
            return fr.pandoramc.generateur.GeneratorBlock.fromJson(props, box, json.get("id").getAsString(), json.getAsJsonObject("generateur"));
        }
        if (json.has("composants")) {
            return fr.pandoramc.armes.ComposantsBlock.fromJson(props, box, json.get("id").getAsString(), json.getAsJsonObject("composants"));
        }
        if (json.has("carburant")) {
            return fr.pandoramc.carburant.FuelSourceBlock.fromJson(props, box, json.get("id").getAsString(), json.getAsJsonObject("carburant"));
        }
        if (json.has("bac")) return fr.pandoramc.agriculture.BacBlock.fromJson(props, box, json.get("id").getAsString(), json.getAsJsonObject("bac"));
        if (json.has("tuyau")) return fr.pandoramc.agriculture.TuyauBlock.creer(props, box, json.get("id").getAsString());
        if (json.has("materiel")) return fr.pandoramc.agriculture.MaterielBlock.creer(props, box, json.get("id").getAsString());
        if (json.has("eau")) return fr.pandoramc.eau.EauBlock.creer(props, box, json.get("id").getAsString());
        if (json.has("engrais")) return fr.pandoramc.agriculture.EngraisBlock.creer(props, box, json.get("id").getAsString());
        if (json.has("greffe")) return new fr.pandoramc.agriculture.GreffeBlock(props, box);
        if (json.has("labo")) return fr.pandoramc.labo.LaboBlock.fromJson(props, box, json);
        if (json.has("ambiance")) return fr.pandoramc.ambiance.AmbianceBlock.fromJson(props, box, json.getAsJsonObject("ambiance"),
                json.has("atelier") ? fr.pandoramc.atelier.Atelier.Dossier.de(json.get("atelier").getAsString()) : null, json.has("niveau") ? json.get("niveau").getAsInt() : 1);
        if (json.has("imprimante")) {
            return fr.pandoramc.imprimante.PrinterBlock.fromJson(props, box, json.get("id").getAsString(), json.getAsJsonObject("imprimante"));
        }
        if (json.has("tall") && json.get("tall").getAsBoolean() && json.has("affiches") && json.get("affiches").getAsBoolean()) {
            return new fr.pandoramc.tableau.TableauBlock(props, box, boxes(json.getAsJsonArray("boxesHaut")));
        }
        if (json.has("tall") && json.get("tall").getAsBoolean()) return new ContentTallBlock(props, box, boxes(json.getAsJsonArray("boxesHaut")));
        if (json.has("door")) return new ContentDoorBlock(props, box, ContentDoorBlock.Door.fromJson(json.getAsJsonObject("door")),
                json.has("boxesHaut") ? boxes(json.getAsJsonArray("boxesHaut")) : null);
        boolean flames = json.has("flammes") && json.get("flammes").getAsBoolean();
        double steam = json.has("vapeur") ? json.get("vapeur").getAsDouble() : 0;
        if (json.has("armurier")) {
            JsonObject a = json.getAsJsonObject("armurier");
            return new fr.pandoramc.armes.ArmurierBlock(props, box, flames, steam,
                    new double[]{a.get("x").getAsDouble(), a.get("y").getAsDouble(), a.get("z").getAsDouble()});
        }
        if (json.has("comptes") && json.get("comptes").getAsBoolean()) {
            return new fr.pandoramc.comptes.LedgerBlock(props, box, flames, steam);
        }
        if (json.has("plateau")) return new fr.pandoramc.plateau.PlateauBlock(props, box, fr.pandoramc.plateau.Regles.Jeu.de(json.get("plateau").getAsString()));
        if (json.has("casino")) return new fr.pandoramc.casino.CasinoBlock(props, box, fr.pandoramc.casino.Jeu.de(json.get("casino").getAsString()));
        if (json.has("catalogue") && json.get("catalogue").getAsBoolean()) return new fr.pandoramc.catalogue.CatalogueBlock(props, box);
        if (json.has("amenager")) return fr.pandoramc.tente.TenteBlock.fromJson(props, box, json.getAsJsonArray("amenager"));
        if (json.has("catalogue_immobilier") && json.get("catalogue_immobilier").getAsBoolean()) return new fr.pandoramc.immobilier.ImmobilierBlock(props, box);
        if (json.has("sonnette") && json.get("sonnette").getAsBoolean()) return new fr.pandoramc.immobilier.SonnetteBlock(props, box);
        if (json.has("digicode")) return new DigicodeBlock(props, box);
        if (json.has("cadre")) return new fr.pandoramc.cadre.CadreBlock(props, box, json.has("cadre_vide") ? json.get("cadre_vide").getAsString() : null,
                json.has("indice") ? json.get("indice").getAsString() : null);
        if (json.has("drapeau")) return new fr.pandoramc.blason.DrapeauBlock(props, box);
        if (json.has("contenant")) {
            return new fr.pandoramc.cuisine.PotBlock(props, box, flames, steam, fr.pandoramc.cuisine.PotBlock.Spec.fromJson(json.getAsJsonObject("contenant")));
        }
        if (json.has("grill")) {
            return new fr.pandoramc.cuisine.GrillBlock(props, box, flames, steam, fr.pandoramc.cuisine.GrillBlock.Spec.fromJson(json.getAsJsonObject("grill")));
        }
        ContentBlock block = new ContentBlock(props, box, flames, steam);
        if (json.has("flammesHauteur")) block.setFlameHeight(json.get("flammesHauteur").getAsDouble());
        if (json.has("gouttes")) block.setDrips(boxes(json.getAsJsonArray("gouttes")));
        if (json.has("piquants")) {
            JsonObject p = json.getAsJsonObject("piquants");
            block.setSpikes(p.get("degats").getAsFloat(), boxes(p.getAsJsonArray("zones")));
        }
        if (json.has("siege")) {
            JsonObject s = json.getAsJsonObject("siege");
            List<ContentBlock.Seat> places = new ArrayList<>();
            boolean lying = s.get("allonge").getAsBoolean();
            int turns = s.has("quarts") ? s.get("quarts").getAsInt() : 0;
            places.add(seat(s, lying, turns));
            if (s.has("places")) s.getAsJsonArray("places").forEach(p -> places.add(seat(p.getAsJsonObject(), lying,
                    p.getAsJsonObject().has("quarts") ? p.getAsJsonObject().get("quarts").getAsInt() : turns)));
            block.setSeats(places);
        }
        if (json.has("pose")) block.setSmall();
        if (json.has("bascule")) block.setToggle(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, json.get("bascule").getAsString()));
        return block;
    }

    private static ContentBlock.Seat seat(JsonObject p, boolean lying, int turns) {
        return new ContentBlock.Seat(p.get("x").getAsDouble(), p.get("y").getAsDouble(), p.get("z").getAsDouble(), lying, turns);
    }

    /** "poser" / "retirer" : liste de item + bloc (id de contenu). */
    private static List<ContentBlock.Swap> swap(JsonObject json, String key) {
        List<ContentBlock.Swap> out = new ArrayList<>();
        if (!json.has(key)) return out;
        JsonArray list = json.get(key).isJsonArray() ? json.getAsJsonArray(key) : new JsonArray();
        if (json.get(key).isJsonObject()) list.add(json.get(key));
        for (JsonElement e : list) {
            JsonObject o = e.getAsJsonObject();
            String item = o.get("item").getAsString();
            out.add(new ContentBlock.Swap(item.contains(":") ? ResourceLocation.parse(item) : ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, item),
                    ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, o.get("bloc").getAsString())));
        }
        return out;
    }

    /** Nom affiché et description (lignes grises), communs aux items et aux blocs. */
    private static double[][] boxes(JsonArray list) {
        double[][] box = new double[list.size()][];
        for (int b = 0; b < list.size(); b++) {
            JsonArray shape = list.get(b).getAsJsonArray();
            box[b] = new double[shape.size()];
            for (int i = 0; i < box[b].length; i++) box[b][i] = shape.get(i).getAsDouble();
        }
        return box;
    }

    private static Item.Properties itemProperties(JsonObject json) {
        Item.Properties props = new Item.Properties();
        props.component(DataComponents.ITEM_NAME, Component.literal(json.get("name").getAsString()));
        String description = json.get("description").getAsString();
        if (!description.isBlank()) {
            List<Component> lines = description.lines()
                    .map(line -> (Component) Component.literal(line).withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false)))
                    .toList();
            props.component(DataComponents.LORE, new ItemLore(lines));
        }
        return props;
    }

    /** Fabrique l'item Minecraft correspondant à une entrée de items.json. */
    private static Item create(JsonObject json) {
        Item.Properties props = itemProperties(json);
        if (json.get("fireproof").getAsBoolean()) props.fireResistant();

        // Carnet de recettes et pages de recette : objets à part (voir fr.pandoramc.carnet).
        String id = json.get("id").getAsString();
        if (id.equals("livre_de_recettes")) return new fr.pandoramc.carnet.RecipeBookItem(props.stacksTo(1));
        if (id.equals("page_de_recette")) return new fr.pandoramc.carnet.RecipePageItem(props.stacksTo(1));
        if (id.equals("plan_d_arme")) return new fr.pandoramc.armes.PlanItem(props.stacksTo(1));
        if (id.startsWith(fr.pandoramc.guide.GuideItem.PREFIXE)) return new fr.pandoramc.guide.GuideItem(props.stacksTo(1), id);
        // Appareil photo instantané et la photo qui en sort (voir fr.pandoramc.polaroid).
        if (id.equals("polaroid")) return new fr.pandoramc.polaroid.PolaroidItem(props.stacksTo(1));
        if (id.equals("photo_polaroid")) return new fr.pandoramc.polaroid.PhotoItem(props.stacksTo(1));
        if (id.startsWith(fr.pandoramc.armes.Arc.ID)) return new fr.pandoramc.armes.ArcItem(props, id.substring(fr.pandoramc.armes.Arc.ID.length()));
        if (id.equals(fr.pandoramc.armes.Arc.ID_BOIS)) return new fr.pandoramc.armes.ArcItem(props, fr.pandoramc.armes.Arc.Genre.BOIS);
        if (id.equals(fr.pandoramc.armes.Arc.ID_BRUT)) return new fr.pandoramc.armes.ArcItem(props, fr.pandoramc.armes.Arc.Genre.BRUT);
        if (id.equals(fr.pandoramc.armes.Arc.ID_FERRAILLE)) return new fr.pandoramc.armes.ArcItem(props, fr.pandoramc.armes.Arc.Genre.FERRAILLE);
        if (id.equals(fr.pandoramc.armes.Arbalete.ID)) return new fr.pandoramc.armes.ArbaleteItem(props, fr.pandoramc.armes.Arbalete.Sorte.POULIES);
        if (id.equals(fr.pandoramc.armes.Arbalete.ID_FERRAILLE)) return new fr.pandoramc.armes.ArbaleteItem(props, fr.pandoramc.armes.Arbalete.Sorte.FERRAILLE);
        for (fr.pandoramc.peche.Canne c : fr.pandoramc.peche.Canne.values()) if (id.equals(c.id)) return new fr.pandoramc.peche.CanneItem(props, c);
        for (fr.pandoramc.peche.Nasse.Sorte s : fr.pandoramc.peche.Nasse.Sorte.values()) if (id.equals(s.id)) return new fr.pandoramc.peche.NasseItem(props, s);
        if (id.equals(fr.pandoramc.peche.CarnetItem.ID)) return new fr.pandoramc.peche.CarnetItem(props.stacksTo(1));
        if (id.equals("metre_ruban")) return new fr.pandoramc.immobilier.MetreItem(props.stacksTo(1));
        if (id.equals(fr.pandoramc.agriculture.Lance.ID)) return new fr.pandoramc.agriculture.Lance(props.stacksTo(1));
        if (fr.pandoramc.carburant.JerricanItem.POSES.containsKey(id)) return new fr.pandoramc.carburant.JerricanItem(props.stacksTo(json.get("stack").getAsInt()));
        if (id.equals("arrosoir")) return new fr.pandoramc.agriculture.ArrosoirItem(props.stacksTo(1));
        // Feuille sur laquelle on écrit / dessine, crayon et stylo (voir fr.pandoramc.ecriture).
        if (id.equals("feuille")) return new fr.pandoramc.ecriture.FeuilleItem(props.stacksTo(json.get("stack").getAsInt()));
        if (id.equals("crayon") || id.equals("stylo")) return new fr.pandoramc.ecriture.OutilEcriture(props.stacksTo(json.get("stack").getAsInt()));

        if (fr.pandoramc.labo.LaboItem.IDS.contains(id)) return new fr.pandoramc.labo.LaboItem(props.stacksTo(json.get("stack").getAsInt()), id);

        if (json.has("lumiere")) return fr.pandoramc.lumiere.LumiereItem.creer(props.stacksTo(1), json.getAsJsonObject("lumiere"));

        String type = json.get("type").getAsString();
        switch (type) {
            case "food": {
                JsonObject food = json.getAsJsonObject("food");
                props.stacksTo(json.get("stack").getAsInt()).food(food(food));
                return new ContentFoodItem(props, food.get("drink").getAsBoolean());
            }
            case "sword": {
                JsonObject t = json.getAsJsonObject("tool");
                Tier tier = tier(t);
                // Le joueur fait 1 dégât à mains nues et attaque 4 fois par seconde :
                // on retire ces valeurs de base pour que l'item affiche exactement ce qui a été choisi.
                var attributs = SwordItem.createAttributes(tier, Math.round(t.get("damage").getAsFloat()) - 1, t.get("attackSpeed").getAsFloat() - 4f);
                if (id.equals(fr.pandoramc.armes.Javelot.ID)) return new fr.pandoramc.armes.JavelotItem(tier, props, attributs);
                fr.pandoramc.armes.Melee melee = fr.pandoramc.armes.Melee.par(id);
                if (melee != null) return new fr.pandoramc.armes.MeleeItem(melee, tier, props, attributs);
                return new SwordItem(tier, props.attributes(attributs));
            }
            case "pickaxe":
            case "axe":
            case "shovel":
            case "hoe": {
                JsonObject t = json.getAsJsonObject("tool");
                Tier tier = tier(t);
                props.attributes(DiggerItem.createAttributes(tier,
                        t.get("damage").getAsFloat() - 1f, t.get("attackSpeed").getAsFloat() - 4f));
                return switch (type) {
                    case "pickaxe" -> new PickaxeItem(tier, props);
                    case "axe" -> new AxeItem(tier, props);
                    case "shovel" -> new ShovelItem(tier, props);
                    default -> new HoeItem(tier, props);
                };
            }
            default:
                return new fr.pandoramc.dependance.ProduitItem(props.stacksTo(json.get("stack").getAsInt()));
        }
    }

    private static FoodProperties food(JsonObject food) {
        FoodProperties.Builder builder = new FoodProperties.Builder()
                .nutrition(food.get("nutrition").getAsInt())
                .saturationModifier(food.get("saturation").getAsFloat());
        // Une boisson se boit même quand la faim est pleine (sinon la bouteille refuse de se boire).
        if (food.get("alwaysEdible").getAsBoolean() || food.get("drink").getAsBoolean()) builder.alwaysEdible();
        if (food.get("fast").getAsBoolean()) builder.fast();
        for (JsonElement element : food.getAsJsonArray("effects")) {
            JsonObject effect = element.getAsJsonObject();
            ResourceLocation effectId = ResourceLocation.parse(effect.get("effect").getAsString());
            int ticks = effect.get("duration").getAsInt() * 20;
            int amplifier = effect.get("level").getAsInt() - 1;
            float chance = effect.get("chance").getAsFloat() / 100f;
            builder.effect(() -> {
                Optional<Holder.Reference<MobEffect>> holder =
                        BuiltInRegistries.MOB_EFFECT.getHolder(ResourceKey.create(Registries.MOB_EFFECT, effectId));
                if (holder.isEmpty()) {
                    PandoraMC.LOGGER.warn("PandoraMC : effet inconnu {}, remplacé par aucun effet", effectId);
                    return new MobEffectInstance(BuiltInRegistries.MOB_EFFECT.getHolderOrThrow(
                            ResourceKey.create(Registries.MOB_EFFECT, ResourceLocation.withDefaultNamespace("luck"))), 1, 0);
                }
                // Sans particules autour du joueur (l'icône reste visible en haut à droite).
                return new MobEffectInstance(holder.get(), ticks, amplifier, false, false, true);
            }, chance);
        }
        return builder.build();
    }

    private static Tier tier(JsonObject tool) {
        TagKey<Block> incorrect = switch (tool.get("miningLevel").getAsString()) {
            case "wood" -> BlockTags.INCORRECT_FOR_WOODEN_TOOL;
            case "stone" -> BlockTags.INCORRECT_FOR_STONE_TOOL;
            case "diamond" -> BlockTags.INCORRECT_FOR_DIAMOND_TOOL;
            case "netherite" -> BlockTags.INCORRECT_FOR_NETHERITE_TOOL;
            default -> BlockTags.INCORRECT_FOR_IRON_TOOL;
        };
        return new SimpleTier(incorrect, tool.get("durability").getAsInt(), tool.get("miningSpeed").getAsFloat(),
                0f, tool.get("enchantability").getAsInt(), () -> Ingredient.EMPTY);
    }

    static JsonArray readIndex(String file) {
        try (InputStream in = ContentItems.class.getResourceAsStream(file)) {
            if (in == null) {
                PandoraMC.LOGGER.warn("PandoraMC : {} introuvable, aucun contenu chargé", file);
                return new JsonArray();
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (Exception e) {
            throw new IllegalStateException("PandoraMC : impossible de lire " + file, e);
        }
    }
}
