package fr.pandoramc.eau;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Récupérateur ou traitement de l'eau ({@code "eau": true} dans content/blocks). */
public class EauBlock extends ContentBlock implements EntityBlock {
    /** Modèle en marche ; pour le récupérateur du camp : il y a de l'eau dans le fût. Sinon {@code <id>_eteinte.bbmodel}. */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    private final Machine machine;
    private final MapCodec<EauBlock> codec;

    private EauBlock(Properties properties, double[][] boxes, Machine machine) {
        super(properties, boxes);
        this.machine = machine;
        this.codec = simpleCodec(p -> new EauBlock(p, boxes, machine));
        registerDefaultState(defaultBlockState().setValue(LIT, false));
    }

    public static EauBlock creer(Properties properties, double[][] boxes, String id) {
        Machine m = Machine.parId(id);
        if (m == null) throw new IllegalStateException("content/blocks/" + id + ".json : machine à eau inconnue (voir eau.Machine)");
        if (m == Machine.STATION_DE_TRAITEMENT) properties.lightLevel(s -> s.getValue(LIT) ? 7 : 0);
        return new EauBlock(properties, boxes, m);
    }

    public Machine machine() {
        return machine;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LIT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EauBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != Eau.MACHINE.get()) return null;
        BlockEntityTicker<EauBlockEntity> t = EauBlockEntity::serverTick;
        return (BlockEntityTicker<T>) t;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) TuyauBlock.brancher(level, pos);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        // Tuyau en main : on le pose contre la machine.
        if (stack.getItem() instanceof BlockItem b && b.getBlock() instanceof TuyauBlock) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (!(level.getBlockEntity(pos) instanceof EauBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (machine.cuve() && !(stack.getItem() instanceof BlockItem) && (player.isSecondaryUseActive() || !stack.isEmpty() && !be.accepte(stack))) {
            if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer p) be.cuve(p);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!be.accepte(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (player instanceof ServerPlayer p) be.utiliser(p, hand, stack);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof EauBlockEntity be)) return InteractionResult.PASS;
        // Un bloc en main se pose à côté ; il faut la main vide pour le bouton.
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer p) {
            if (machine.cuve()) be.cuve(p);
            else be.mainVide(p);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        super.animateTick(state, level, pos, random);
        if (!(level.getBlockEntity(pos) instanceof EauBlockEntity be) || be.etat() != EauBlockEntity.Etat.MARCHE) return;
        for (double[] g : machine.gouttes()) {
            if (random.nextInt(2) == 0) continue;
            Vec3 v = BacBlock.monde(state, pos, g[0], g[1], g[2]);
            level.addParticle(ParticleTypes.FALLING_WATER, v.x, v.y, v.z, 0, 0, 0);
            if (random.nextInt(4) == 0) level.playLocalSound(v.x, v.y, v.z, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER_INTO_CAULDRON, SoundSource.BLOCKS, 0.2F + random.nextFloat() * 0.2F, 0.9F + random.nextFloat() * 0.3F, false);
        }
        if (machine == Machine.RECUPERATEUR_DE_RIVIERE) {
            Vec3 r = BacBlock.monde(state, pos, 5 + random.nextInt(7), -1, 22.5);
            level.addParticle(ParticleTypes.SPLASH, r.x, r.y, r.z, 0, 0.1, 0);
        }
    }
}
