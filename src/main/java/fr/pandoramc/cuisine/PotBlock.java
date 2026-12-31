package fr.pandoramc.cuisine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Feu de camp avec une marmite ou une poêle : clic droit avec un item = on l'ajoute dedans (dans la marmite il disparaît),
 * le plat monte petit à petit pendant la cuisson ; marmite cuite = on se sert avec un bol (une part par bol),
 * poêle cuite = le plat revient servi dans une assiette,
 * clic droit main vide = on reprend le dernier ajouté, shift + clic droit main vide = on reprend l'ustensile
 * (et tout ce qu'il y avait dedans).
 */
public class PotBlock extends ContentBlock implements EntityBlock {
    /**
     * Intérieur de l'ustensile, en pixels, modèle tourné vers le nord.
     * @param x       centre x
     * @param z       centre z
     * @param height  hauteur où se posent les ingrédients
     * @param radius  rayon de l'intérieur
     * @param places  nombre d'ingrédients maximum
     * @param liquid  true = marmite (plouf), false = poêle (grésille)
     * @param board   planche à découper : rien ne cuit, on découpe (recettes « planche »)
     */
    public record Spec(float x, float z, float height, float radius, int places, boolean liquid, boolean board) {
        public static Spec fromJson(JsonObject json) {
            JsonArray c = json.getAsJsonArray("centre");
            return new Spec(c.get(0).getAsFloat(), c.get(1).getAsFloat(), json.get("hauteur").getAsFloat(),
                    json.get("rayon").getAsFloat(), json.get("places").getAsInt(), json.get("liquide").getAsBoolean(),
                    json.has("planche") && json.get("planche").getAsBoolean());
        }
    }

    private final Spec spec;
    private final MapCodec<PotBlock> codec;

    public PotBlock(Properties properties, double[][] boxes, boolean flames, double steam, Spec spec) {
        super(properties, boxes, flames, steam);
        this.spec = spec;
        this.codec = simpleCodec(p -> new PotBlock(p, boxes, flames, steam, spec));
    }

    public Spec spec() {
        return spec;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PotBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (type != Cuisine.POT.get()) return null;
        BlockEntityTicker<PotBlockEntity> ticker = level.isClientSide ? PotBlockEntity::clientTick : PotBlockEntity::serverTick;
        return (BlockEntityTicker<T>) ticker;
    }

    private static PotBlockEntity entity(Level level, BlockPos pos) {
        BlockEntity be = level.isClientSide ? level.getBlockEntity(pos)
                : level.getChunkAt(pos).getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
        return be instanceof PotBlockEntity pot ? pot : null;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (player.isShiftKeyDown()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        PotBlockEntity pot = entity(level, pos);
        if (pot == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (pot.waiting()) {
            // Ça attache : on touille / fait sauter (mini-jeu), quoi qu'on ait en main.
            if (player instanceof net.minecraft.server.level.ServerPlayer sp) pot.startQte(sp);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (spec.board() && !pot.cooking()) {
            var r = pot.cutRecipe();
            if (r != null && toolId(stack).equals(r.tool())) {
                // Planche prête et bon ustensile en main (le couteau) : on découpe. Se relance si le mini-jeu ne s'est pas ouvert.
                if (player instanceof net.minecraft.server.level.ServerPlayer sp) pot.startQte(sp);
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            if (isCutTool(stack)) {
                // Le couteau ne se pose pas sur la planche : il sert à découper une fois les ingrédients posés.
                if (!level.isClientSide) player.displayClientMessage(Component.literal(pot.size() == 0
                        ? "Pose d'abord les ingrédients sur la planche, puis découpe avec le couteau."
                        : "Ces ingrédients ne font pas encore une recette de planche."), true);
                return ItemInteractionResult.CONSUME;
            }
        }
        if (pot.cooking()) {
            if (pot.servable() && isBowl(stack)) {
                // Marmite cuite : on se sert avec un bol (ou une gamelle), une part à la fois.
                if (!level.isClientSide) {
                    boolean gamelle = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals("gamelle_militaire");
                    if (!player.getAbilities().instabuild) stack.shrink(1);
                    give(player, pot.serve(gamelle));
                    level.playSound(null, pos, Sons.SERVIR.get(), SoundSource.PLAYERS, 0.8F, 0.95F + level.random.nextFloat() * 0.1F);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            if (pot.done() && (!spec.liquid() || pot.burnt())) {
                // Poêle : on récupère le plat, servi dans une assiette.
                if (!level.isClientSide) {
                    level.playSound(null, pos, spec.liquid() || pot.burnt() ? SoundEvents.ITEM_PICKUP : Sons.SERVIR_POELE.get(), SoundSource.PLAYERS, spec.liquid() || pot.burnt() ? 0.3F : 0.8F, 1.1F);
                    give(player, pot.takeResult());
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            if (!level.isClientSide && pot.done()) player.displayClientMessage(Component.literal("Il te faut un bol pour te servir."), true);
            return ItemInteractionResult.CONSUME;
        }
        if (pot.size() >= spec.places()) return ItemInteractionResult.CONSUME;   // plein
        if (!level.isClientSide) {
            pot.add(stack.copyWithCount(1));
            if (!player.getAbilities().instabuild) stack.shrink(1);
            int found = pot.check(player);
            if (found == 1) {
                player.displayClientMessage(Component.literal("La cuisson commence…"), true);
                level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.3F, 1.6F);
            } else if (found == 2) {
                player.displayClientMessage(Component.literal("Tu n'as pas cette recette dans ton carnet : pas les compétences pour la faire.")
                        .withStyle(net.minecraft.ChatFormatting.RED), true);
            } else if (found == 3) {
                var r = pot.cutRecipe();
                if (r != null && r.tool().isEmpty()) {
                    if (player instanceof net.minecraft.server.level.ServerPlayer sp) pot.startQte(sp);
                } else if (r != null) {
                    ItemStack tool = fr.pandoramc.carnet.Recipes.stack(r.tool());
                    player.displayClientMessage(Component.literal("Tout est prêt : prends " + (tool.isEmpty() ? "le bon ustensile"
                            : tool.getHoverName().getString().toLowerCase()) + " pour découper."), true);
                }
            }
            // Pas une recette (ou pas dans le carnet) : rien ne se passe, au joueur de trouver.
            if (spec.board()) {
                level.playSound(null, pos, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 0.4F, 1.4F);
            } else if (spec.liquid()) {
                level.playSound(null, pos, Sons.PLOUF.get(), SoundSource.BLOCKS, 0.7F, 0.9F + level.random.nextFloat() * 0.25F);
            } else {
                level.playSound(null, pos, Sons.DEPOSE.get(), SoundSource.BLOCKS, 0.7F, 0.9F + level.random.nextFloat() * 0.2F);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        PotBlockEntity pot = entity(level, pos);
        if (player.isShiftKeyDown()) {
            // On reprend l'ustensile : ce qu'il y avait dedans revient au joueur.
            if (!level.isClientSide && pot != null) for (ItemStack s : pot.clear()) give(player, s);
            return super.useWithoutItem(state, level, pos, player, hit);
        }
        if (pot != null && pot.waiting()) {
            if (player instanceof net.minecraft.server.level.ServerPlayer sp) pot.startQte(sp);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (pot != null && pot.cooking()) {
            if (!level.isClientSide) {
                if (pot.done() && spec.liquid() && !pot.burnt()) {
                    player.displayClientMessage(Component.literal("Il te faut un bol pour te servir."), true);
                } else if (pot.done()) {
                    if (pot.burnt()) player.displayClientMessage(Component.literal("Trop tard… le plat a cramé.").withStyle(net.minecraft.ChatFormatting.DARK_GRAY), true);
                    boolean poele = !spec.liquid() && !spec.board() && !pot.burnt();
                    level.playSound(null, pos, poele ? Sons.SERVIR_POELE.get() : SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, poele ? 0.8F : 0.3F, 1.1F);
                    give(player, pot.takeResult());
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (pot == null || pot.size() == 0) return InteractionResult.PASS;
        if (!level.isClientSide) {
            give(player, pot.removeLast());
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.3F, 1.2F);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Un ustensile de découpe (le couteau d'une recette de planche) qui n'est l'ingrédient d'aucune recette de planche. */
    private static boolean isCutTool(ItemStack stack) {
        String id = toolId(stack);
        if (id.isEmpty()) return false;
        boolean tool = false;
        for (var r : fr.pandoramc.carnet.Recipes.all()) {
            if (!r.method().equals("planche")) continue;
            if (r.tool().equals(id)) tool = true;
            for (var ing : r.ingredients()) if (ing.item().equals(id)) return false;
        }
        return tool;
    }

    private static String toolId(ItemStack stack) {
        return stack.isEmpty() ? "" : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Bol en bois ou gamelle militaire : de quoi se servir dans une marmite. */
    static boolean isBowl(ItemStack stack) {
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals("pandoramc") && (id.getPath().equals("bol") || id.getPath().equals("gamelle_militaire"));
    }

    private static void give(Player player, ItemStack stack) {
        if (!player.addItem(stack)) player.drop(stack, false);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof PotBlockEntity pot) {
            for (ItemStack stack : pot.clear()) Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, stack);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
