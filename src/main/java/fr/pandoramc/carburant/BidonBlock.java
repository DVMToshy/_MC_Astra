package fr.pandoramc.carburant;

import java.util.List;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Jerrican vide posé, bouchon ouvert : un {@link Siphon} branché à une épave le remplit litre par litre. */
public class BidonBlock extends FuelSourceBlock {
    public static final IntegerProperty LITRES = IntegerProperty.create("litres", 0, Pompage.JERRICAN);
    private final ResourceLocation vide;
    private final MapCodec<BidonBlock> codec;

    public BidonBlock(Properties properties, double[][] boxes, ResourceLocation vide) {
        super(properties, boxes, null, null, false, null, vide, 0, 0);
        this.vide = vide;
        this.codec = simpleCodec(p -> new BidonBlock(p, boxes, vide));
        registerDefaultState(defaultBlockState().setValue(LITRES, 0));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LITRES);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = super.getStateForPlacement(context);
        return s == null ? null : s.setValue(LITRES, Math.clamp(JerricanItem.litres(context.getItemInHand()), 0, Pompage.JERRICAN - 1));
    }

    /** Le jerrican qu'on ramasse : plein, ou vide avec ses litres. */
    public ItemStack jerrican(BlockState state) {
        int l = state.getValue(LITRES);
        ItemStack s = new ItemStack(BuiltInRegistries.ITEM.get(vide));
        if (l >= Pompage.JERRICAN) return Pompage.filled(s);
        if (l > 0) s.set(Siphon.LITRES.get(), l);
        return s;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel) {
            ItemStack s = jerrican(state);
            level.removeBlock(pos, false);
            if (!player.getInventory().add(s)) player.drop(s, false);
            level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.7F, 0.8F);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of(jerrican(state));
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return jerrican(state);
    }
}
