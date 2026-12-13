package fr.pandoramc.station;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Bloc « Station » configurable en jeu.
 * Clic droit : ouvre la station (échange ou machine).
 * Accroupi + clic droit main vide, en étant OP : ouvre le menu de configuration.
 */
public class StationBlock extends BaseEntityBlock {
    public static final MapCodec<StationBlock> CODEC = simpleCodec(StationBlock::new);

    public StationBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StationBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null
                : createTickerHelper(type, StationRegistry.STATION_BE.get(), StationBlockEntity::serverTick);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof StationBlockEntity station)
                || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }

        if (player.isShiftKeyDown() && player.hasPermissions(2)) {
            serverPlayer.openMenu(new SimpleMenuProvider(
                            (id, inventory, p) -> new StationEditMenu(id, inventory, station),
                            Component.literal("Configurer : " + station.config.name)),
                    buf -> {
                        buf.writeBlockPos(pos);
                        station.config.write(buf);
                    });
        } else {
            serverPlayer.openMenu(new SimpleMenuProvider(
                            (id, inventory, p) -> new StationMenu(id, inventory, station),
                            Component.literal(station.config.name)),
                    buf -> {
                        buf.writeBlockPos(pos);
                        station.config.write(buf);
                    });
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof StationBlockEntity station) {
            // Rend les items laissés dans la machine.
            Containers.dropContents(level, pos, station.inventory);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
