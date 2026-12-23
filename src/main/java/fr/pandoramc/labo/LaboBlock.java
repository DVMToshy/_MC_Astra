package fr.pandoramc.labo;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.phys.BlockHitResult;

/** Une machine du labo : clic droit avec un ingrédient = on le met dedans ; clic droit = le geste (mini-jeu) ; accroupi, main vide = on reprend tout. */
public class LaboBlock extends ContentBlock implements EntityBlock {
    private final Machine machine;
    /** Axe de chaque pièce mobile, en pixels du modèle tourné vers le nord. */
    private final Map<String, float[]> mobiles;
    private final MapCodec<LaboBlock> codec;

    private LaboBlock(Properties properties, double[][] boxes, Machine machine, Map<String, float[]> mobiles) {
        super(properties, boxes);
        this.machine = machine;
        this.mobiles = mobiles;
        this.codec = simpleCodec(p -> new LaboBlock(p, boxes, machine, mobiles));
    }

    public static LaboBlock fromJson(Properties properties, double[][] boxes, JsonObject json) {
        Map<String, float[]> mobiles = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("mobiles").entrySet()) {
            var a = e.getValue().getAsJsonArray();
            mobiles.put(e.getKey(), new float[] {a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()});
        }
        return new LaboBlock(properties, boxes, Machine.parId(json.get("labo").getAsString()), mobiles);
    }

    public Machine machine() {
        return machine;
    }

    public Map<String, float[]> mobiles() {
        return mobiles;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LaboBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (type != Labo.MACHINE.get()) return null;
        BlockEntityTicker<LaboBlockEntity> t = level.isClientSide ? LaboBlockEntity::clientTick : LaboBlockEntity::serverTick;
        return (BlockEntityTicker<T>) t;
    }

    /** Point visé, en pixels dans le repère du modèle tourné vers le nord (x, z). */
    private static float[] vise(BlockState state, BlockPos pos, BlockHitResult hit) {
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
        if (hand != InteractionHand.MAIN_HAND) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof LaboBlockEntity be) be.clic(p, stack, vise(state, pos, hit));
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof LaboBlockEntity be) {
            for (ItemStack s : be.contenuTombe()) Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, s);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
