package fr.pandoramc.cuisine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.food.FoodSettings;
import java.util.function.Supplier;
import com.mojang.serialization.Codec;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Cuisine interactive : on pose un aliment cru sur un grill, il cuit sous nos yeux puis on le reprend cuit.
 * Les grills viennent de blocks.json (champ "grill"), les recettes de items.json (champ "cuisson").
 * Les aliments Minecraft (poulet, bœuf...) cuisent aussi, avec les recettes du feu de camp.
 */
public final class Cuisine {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);

    private static final List<DeferredBlock<? extends Block>> GRILLS = new ArrayList<>();
    /** id de l'item cru -> recette (item cuit, durée). */
    private static final Map<String, Content> RECIPES = new HashMap<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GrillBlockEntity>> GRILL =
            BLOCK_ENTITIES.register("grill", () -> BlockEntityType.Builder.of(GrillBlockEntity::new,
                    GRILLS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, PandoraMC.MODID);

    /** Expérience de cuisine : nombre de cuissons faites par le joueur (gardée à la mort). */
    public static final Supplier<AttachmentType<Integer>> XP = ATTACHMENTS.register("cuisine_xp",
            () -> AttachmentType.builder(() -> 0).serialize(Codec.INT).copyOnDeath().build());

    /** Ce que devient un aliment quand la cuisson rate. */
    public static final ResourceLocation BURNT = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "nourriture_brulee");

    private static final List<DeferredBlock<? extends Block>> POTS = new ArrayList<>();

    /** Marmite ou poêle posée sur un feu : les ingrédients ajoutés dedans. */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PotBlockEntity>> POT =
            BLOCK_ENTITIES.register("contenant", () -> BlockEntityType.Builder.of(PotBlockEntity::new,
                    POTS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static void addPot(DeferredBlock<? extends Block> block) {
        POTS.add(block);
    }

    private Cuisine() {}

    /** Chance de rater (0 à 1) pour un joueur : forte au début, nulle une fois qu'il a assez cuisiné. */
    public static double failChance(Player player) {
        FoodSettings.Settings s = FoodSettings.get();
        if (!s.burn() || s.burnPct() <= 0) return 0;
        int xp = player.getData(XP);
        return s.burnPct() / 100.0 * Math.max(0, 1 - xp / (double) s.burnXp());
    }

    /**
     * Une cuisson commence : on décide si elle rate (l'aliment finira brûlé) et le joueur gagne un point d'expérience.
     * Renvoie la recette à suivre.
     */
    public static Recipe start(Player player, Recipe recipe) {
        boolean fail = player.getRandom().nextDouble() < failChance(player);
        player.setData(XP, player.getData(XP) + 1);
        if (!fail) return recipe;
        ItemStack burnt = new ItemStack(BuiltInRegistries.ITEM.get(BURNT));
        return burnt.isEmpty() || burnt.is(Items.AIR) ? recipe : new Recipe(burnt, recipe.ticks());
    }

    private record Content(ResourceLocation result, int ticks) {}

    /** Ce que donne un aliment cuit, et en combien de ticks. */
    public record Recipe(ItemStack result, int ticks) {}

    public static void addGrill(DeferredBlock<? extends Block> block) {
        GRILLS.add(block);
    }

    /** resultat : id d'un item de contenu (« dinde_cuite ») ou id complet (« minecraft:cooked_chicken »). */
    public static void addRecipe(String rawId, String result, double seconds) {
        ResourceLocation id = result.contains(":") ? ResourceLocation.parse(result)
                : ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, result);
        RECIPES.put(rawId, new Content(id, Math.max(20, (int) Math.round(seconds * 20))));
    }

    /** Recettes du grill venues de la plateforme, pour le menu Systèmes › Nourriture : cru → [cuit, secondes]. */
    public static Map<String, String[]> contentRecipes() {
        Map<String, String[]> out = new java.util.TreeMap<>();
        RECIPES.forEach((raw, c) -> out.put(raw, new String[] {c.result().toString(), String.valueOf(c.ticks() / 20)}));
        return out;
    }

    /**
     * Les cuissons en vigueur : celles réglées en jeu (Systèmes › Nourriture › Cuisson) si on y a touché,
     * sinon celles de la plateforme. Les aliments Minecraft absents de la liste cuisent comme au feu de camp.
     */
    public static List<FoodSettings.Cook> cooks() {
        List<FoodSettings.Cook> set = FoodSettings.get().cooks();
        if (set != null) return set;
        List<FoodSettings.Cook> out = new ArrayList<>();
        new java.util.TreeMap<>(RECIPES).forEach((raw, c) ->
                out.add(new FoodSettings.Cook(PandoraMC.MODID + ":" + raw, c.result().toString(), Math.max(1, c.ticks() / 20), "")));
        return out;
    }

    /** La cuisson de cet item cru (id complet), ou null. */
    public static FoodSettings.Cook cookOf(String raw) {
        for (FoodSettings.Cook c : cooks()) if (c.raw().equals(raw)) return c;
        return null;
    }

    /** Les blocs où l'on peut cuire (ceux qui ont une grille). */
    public static List<ResourceLocation> cookingBlocks() {
        List<ResourceLocation> out = new ArrayList<>();
        for (DeferredBlock<? extends Block> b : GRILLS) out.add(b.getId());
        return out;
    }

    /** La recette de cuisson de cet item sur ce bloc, ou null s'il ne s'y cuit pas. */
    public static Recipe recipe(Level level, ItemStack stack, Block block) {
        if (stack.isEmpty()) return null;
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        FoodSettings.Cook c = cookOf(key.toString());
        if (c != null) {
            if (!c.block().isEmpty() && !c.block().equals(BuiltInRegistries.BLOCK.getKey(block).toString())) return null;
            ResourceLocation res = ResourceLocation.tryParse(c.result());
            ItemStack out = res == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(res));
            return out.isEmpty() || out.is(Items.AIR) ? null : new Recipe(out, Math.max(20, c.seconds() * 20));
        }
        // Un item du mod sans cuisson ne se cuit pas (même s'il en avait une, retirée en jeu).
        if (PandoraMC.MODID.equals(key.getNamespace())) return null;
        // Aliments Minecraft : recettes du feu de camp, deux fois plus rapides (15 s au lieu de 30).
        SingleRecipeInput input = new SingleRecipeInput(stack.copyWithCount(1));
        return level.getRecipeManager().getRecipeFor(RecipeType.CAMPFIRE_COOKING, input, level)
                .map(h -> new Recipe(h.value().assemble(input, level.registryAccess()), Math.max(20, h.value().getCookingTime() / 2)))
                .filter(r -> !r.result().isEmpty())
                .orElse(null);
    }

    /** Les grills posés avant cette version n'ont pas de bloc-entité : on la crée au chargement du chunk. */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel().isClientSide() || !(event.getChunk() instanceof LevelChunk chunk)) return;
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(state -> state.getBlock() instanceof GrillBlock)) continue;
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (section.getBlockState(x, y, z).getBlock() instanceof GrillBlock) {
                    chunk.getBlockEntity(chunk.getPos().getBlockAt(x, baseY + y, z), LevelChunk.EntityCreationType.IMMEDIATE);
                }
            }
        }
    }
}
