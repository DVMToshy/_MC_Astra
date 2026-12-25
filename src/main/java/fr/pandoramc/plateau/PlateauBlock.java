package fr.pandoramc.plateau;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Échiquier ou damier (champ "plateau" des blocs) : clic droit d'un côté pour jouer les blancs, de l'autre pour jouer les noirs. */
public class PlateauBlock extends ContentBlock implements EntityBlock {
    private final MapCodec<PlateauBlock> codec;
    public final Regles.Jeu jeu;

    public PlateauBlock(Properties properties, double[][] boxes, Regles.Jeu jeu) {
        super(properties, boxes);
        this.jeu = jeu;
        this.codec = simpleCodec(p -> new PlateauBlock(p, boxes, jeu));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    /** Côté du plateau où se tient le joueur : 0 = blancs (l'avant du bloc), 1 = noirs. */
    private static int cote(BlockState state, BlockPos pos, Player player) {
        Direction avant = state.getValue(FACING);
        double x = player.getX() - pos.getX() - 0.5, z = player.getZ() - pos.getZ() - 0.5;
        return x * avant.getStepX() + z * avant.getStepZ() >= 0 ? 0 : 1;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown()) return super.useWithoutItem(state, level, pos, player, hit);
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof PlateauBlockEntity be) {
            be.installer(sp, cote(state, pos, player));
            Plateaux.ouvrir(sp, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PlateauBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || type != Plateaux.TYPE.get() ? null : (l, p, s, be) -> ((PlateauBlockEntity) be).tick();
    }
}
