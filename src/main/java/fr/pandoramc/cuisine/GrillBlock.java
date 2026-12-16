package fr.pandoramc.cuisine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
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
 * Un grill : clic droit avec un aliment cru = on le pose sur la grille, il cuit (fumée, grésillement, il change
 * petit à petit), puis clic droit = on reprend l'aliment cuit.
 */
public class GrillBlock extends ContentBlock implements EntityBlock {
    /**
     * Grille, en pixels, modèle tourné vers le nord.
     * @param height hauteur de la grille (on y pose les aliments)
     * @param zone   x1, z1, x2, z2 de la grille
     * @param places nombre d'aliments en même temps (côte à côte)
     */
    public record Spec(float height, float[] zone, int places) {
        public static Spec fromJson(JsonObject json) {
            JsonArray z = json.getAsJsonArray("zone");
            return new Spec(json.get("hauteur").getAsFloat(),
                    new float[] {z.get(0).getAsFloat(), z.get(1).getAsFloat(), z.get(2).getAsFloat(), z.get(3).getAsFloat()},
                    json.get("places").getAsInt());
        }

        /** Les places côte à côte, sur la longueur de la grille : centre x, centre z, largeur, profondeur. */
        public float[] place(int i) {
            float w = zone[2] - zone[0], d = zone[3] - zone[1];
            if (w >= d) {
                float pw = w / places;
                return new float[] {zone[0] + pw * (i + 0.5f), zone[1] + d / 2, pw, d};
            }
            float pd = d / places;
            return new float[] {zone[0] + w / 2, zone[1] + pd * (i + 0.5f), w, pd};
        }
    }

    private final Spec spec;
    private final MapCodec<GrillBlock> codec;

    public GrillBlock(Properties properties, double[][] boxes, boolean flames, double steam, Spec spec) {
        super(properties, boxes, flames, steam);
        this.spec = spec;
        this.codec = simpleCodec(p -> new GrillBlock(p, boxes, flames, steam, spec));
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
        return new GrillBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (type != Cuisine.GRILL.get()) return null;
        BlockEntityTicker<GrillBlockEntity> ticker = level.isClientSide ? GrillBlockEntity::clientTick : GrillBlockEntity::serverTick;
        return (BlockEntityTicker<T>) ticker;
    }

    private static GrillBlockEntity entity(Level level, BlockPos pos) {
        BlockEntity be = level.isClientSide ? level.getBlockEntity(pos)
                : level.getChunkAt(pos).getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
        return be instanceof GrillBlockEntity grill ? grill : null;
    }

    /** Point visé, en pixels dans le repère du modèle tourné vers le nord (x, z). */
    private static float[] localHit(BlockState state, BlockPos pos, BlockHitResult hit) {
        float x = (float) (hit.getLocation().x - pos.getX()) * 16, z = (float) (hit.getLocation().z - pos.getZ()) * 16;
        return switch (shapeIndex(state)) {
            case 1 -> new float[] {z, 16 - x};
            case 2 -> new float[] {16 - x, 16 - z};
            case 3 -> new float[] {16 - z, x};
            default -> new float[] {x, z};
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        Cuisine.Recipe recipe = Cuisine.recipe(level, stack, state.getBlock());
        if (recipe == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        GrillBlockEntity grill = entity(level, pos);
        if (grill == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        int slot = grill.freePlace(localHit(state, pos, hit));
        if (slot < 0) {
            // Grille pleine : on peut quand même reprendre ce qui est cuit.
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            grill.put(slot, stack.copyWithCount(1), Cuisine.start(player, recipe));
            if (!player.getAbilities().instabuild) stack.shrink(1);
            // Tsss : l'aliment touche la grille chaude.
            level.playSound(null, pos, SoundEvents.GENERIC_EXTINGUISH_FIRE, SoundSource.BLOCKS, 0.35F, 1.7F + level.random.nextFloat() * 0.2F);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        GrillBlockEntity grill = entity(level, pos);
        if (grill == null || grill.isEmpty()) return InteractionResult.PASS;
        int slot = grill.cookedPlace(localHit(state, pos, hit));
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (slot >= 0) {
            ItemStack cooked = grill.take(slot);
            if (BuiltInRegistries.ITEM.getKey(cooked.getItem()).equals(Cuisine.BURNT)) {
                player.displayClientMessage(Component.literal("Raté… c'est brûlé ! Plus tu cuisines, moins tu rates."), true);
            }
            if (!player.addItem(cooked)) player.drop(cooked, false);
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.3F, 1.2F);
        } else {
            player.displayClientMessage(Component.literal("Cuisson… " + grill.percent() + " %"), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof GrillBlockEntity grill) {
            for (ItemStack stack : grill.drops()) Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, stack);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
