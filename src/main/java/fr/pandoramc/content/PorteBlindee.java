package fr.pandoramc.content;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Porte blindée (champ "porte") : digicode intégré dehors, volant dedans ({@link Digicodes}). Le bloc du bas dessine le battant qui pivote. */
public class PorteBlindee extends DoorBlock implements EntityBlock {
    /** Dedans, un clic l'ouvre sans code ; faux pour une cellule ("interieur": "ferme"). */
    final boolean ouvreDedans;

    public PorteBlindee(float durete, boolean ouvreDedans) {
        super(BlockSetType.IRON, BlockBehaviour.Properties.of().strength(durete, 1200F).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
        this.ouvreDedans = ouvreDedans;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? new PorteBlindeeEntity(pos, state) : null;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    /** Posée fermée, même à côté d'un courant de redstone. */
    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = super.getStateForPlacement(context);
        return s == null ? null : s.setValue(OPEN, false).setValue(POWERED, false);
    }

    /** La redstone ne l'ouvre pas. */
    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos voisin, boolean pousse) {}

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        BlockPos bas = state.getValue(HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
        if (player instanceof ServerPlayer sp && level.getBlockEntity(bas) instanceof PorteBlindeeEntity be) {
            // Dehors, c'est le côté de celui qui l'a posée.
            boolean dedans = player.position().subtract(Vec3.atBottomCenterOf(bas)).dot(Vec3.atLowerCornerOf(state.getValue(FACING).getNormal())) > 0;
            Digicodes.clicPorte(sp, sp.serverLevel(), be, dedans);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof PorteBlindeeEntity be) Digicodes.porte(player, player.serverLevel(), be);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof PorteBlindeeEntity be) Digicodes.tick(level, be);
    }

    /** Code refusé : l'écran passe au rouge chez tous les joueurs proches. */
    @Override
    protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int param) {
        return level.getBlockEntity(pos) instanceof PorteBlindeeEntity be && be.triggerEvent(id, param);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState neuf, boolean pousse) {
        if (!state.is(neuf.getBlock()) && state.getValue(HALF) == DoubleBlockHalf.LOWER && level instanceof ServerLevel server) Safes.remove(server, pos);
        super.onRemove(state, level, pos, neuf, pousse);
    }
}
