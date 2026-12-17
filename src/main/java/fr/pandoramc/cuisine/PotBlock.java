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
 * Feu de camp avec une marmite ou une poêle : clic droit avec un item = on l'ajoute dedans (on le voit),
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
     */
    public record Spec(float x, float z, float height, float radius, int places, boolean liquid) {
        public static Spec fromJson(JsonObject json) {
            JsonArray c = json.getAsJsonArray("centre");
            return new Spec(c.get(0).getAsFloat(), c.get(1).getAsFloat(), json.get("hauteur").getAsFloat(),
                    json.get("rayon").getAsFloat(), json.get("places").getAsInt(), json.get("liquide").getAsBoolean());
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
        if (pot.cooking()) {
            // Ça cuit déjà : on ne rajoute rien, on voit où en est la cuisson.
            if (!level.isClientSide) player.displayClientMessage(Component.literal(pot.done() ? "C'est prêt ! Clic droit main vide pour le prendre."
                    : "Cuisson… " + pot.percent() + " %"), true);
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
                player.displayClientMessage(Component.literal("Tu n'as pas les compétences pour cette recette : elle n'est pas dans ton carnet.")
                        .withStyle(net.minecraft.ChatFormatting.RED), true);
                level.playSound(null, pos, SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.5F, 1.0F);
            } else if (found == -1) {
                player.displayClientMessage(Component.literal("Aucune recette ne commence comme ça."), true);
            }
            if (spec.liquid()) {
                level.playSound(null, pos, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 0.25F, 1.4F + level.random.nextFloat() * 0.3F);
            } else {
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.3F, 1.7F + level.random.nextFloat() * 0.2F);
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
        if (pot != null && pot.cooking()) {
            if (!level.isClientSide) {
                if (pot.done()) {
                    give(player, pot.takeResult());
                    level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.3F, 1.2F);
                } else {
                    player.displayClientMessage(Component.literal("Cuisson… " + pot.percent() + " %"), true);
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
