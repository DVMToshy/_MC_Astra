package fr.pandoramc.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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
import org.jetbrains.annotations.Nullable;

/** Porte blindée (champ "porte") : seul un digicode l'ouvre ({@link Digicodes}). Le bloc du bas dessine le battant qui pivote. */
public class PorteBlindee extends DoorBlock implements EntityBlock {
    public PorteBlindee(float durete) {
        super(BlockSetType.IRON, BlockBehaviour.Properties.of().strength(durete, 1200F).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK));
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
        if (!level.isClientSide && !state.getValue(OPEN)) player.displayClientMessage(Component.literal("Verrouillée : il faut taper le code sur son digicode."), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
