package fr.pandoramc.content;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Digicode posé sur un mur (champ "digicode") : le bon code ouvre la porte à laquelle il est relié. Voir {@link Digicodes}. */
public class DigicodeBlock extends ContentBlock implements EntityBlock {
    /** Voyant et écran : en attente (jaune), porte ouverte (vert), code refusé (rouge). */
    public static final int ATTENTE = 0, OUVERT = 1, REFUS = 2;
    public static final IntegerProperty ETAT = IntegerProperty.create("etat", 0, 2);
    private final MapCodec<DigicodeBlock> codec;

    public DigicodeBlock(Properties properties, double[][] boxes) {
        super(properties, boxes);
        this.codec = simpleCodec(p -> new DigicodeBlock(p, boxes));
        registerDefaultState(defaultBlockState().setValue(ETAT, ATTENTE));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(ETAT);
    }

    // ---------------------------------------------------------------- pose sur un mur

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.getClickedFace().getAxis().isVertical()) return null;
        BlockState s = defaultBlockState().setValue(FACING, context.getClickedFace());
        return s.canSurvive(context.getLevel(), context.getClickedPos()) ? s : null;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos mur = pos.relative(state.getValue(FACING).getOpposite());
        return !level.getBlockState(mur).getCollisionShape(level, mur).isEmpty() && !Digicodes.aCode(level.getBlockState(mur));
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction cote, BlockState voisin, LevelAccessor level, BlockPos pos, BlockPos autre) {
        return cote == state.getValue(FACING).getOpposite() && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, cote, voisin, level, pos, autre);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DigicodeBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof ServerPlayer player && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof DigicodeBlockEntity be) {
            be.setOwner(player.getUUID());
            Digicodes.pose(player, server, be);
        }
    }

    // ---------------------------------------------------------------- utilisation

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof DigicodeBlockEntity be) Digicodes.clic(sp, sp.serverLevel(), be);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Fin du voyant rouge, ou porte à refermer. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof DigicodeBlockEntity be) Digicodes.tick(level, be);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState neuf, boolean pousse) {
        if (!state.is(neuf.getBlock()) && level instanceof ServerLevel server) {
            Safes.remove(server, pos);
            // Enlevé pendant que la porte est ouverte : elle ne reste pas ouverte pour toujours.
            if (state.getValue(ETAT) == OUVERT && level.getBlockEntity(pos) instanceof DigicodeBlockEntity be) Digicodes.fermer(server, be);
        }
        super.onRemove(state, level, pos, neuf, pousse);
    }
}
