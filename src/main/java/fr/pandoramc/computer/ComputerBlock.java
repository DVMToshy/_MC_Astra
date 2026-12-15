package fr.pandoramc.computer;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Un ordinateur de la gamme. État : 0 fermé / éteint, 1 ouvert éteint (portables), 2 connexion (champ vide),
 * 3 connexion (mot de passe tapé), 4 bureau, 5 page ouverte — comme le PC portable.
 * Chaque clic droit passe à l'état suivant ; accroupi + clic droit le ferme / l'éteint.
 */
public class ComputerBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final int FERME = 0, OUVERT = 1, CONNEXION = 2, MOT_DE_PASSE = 3, BUREAU = 4, PAGE = 5;
    public static final IntegerProperty ETAT = IntegerProperty.create("etat", FERME, PAGE);

    private final ComputerSpec spec;
    private final MapCodec<ComputerBlock> codec;
    private final VoxelShape[] closed, open;

    public ComputerBlock(Properties properties, ComputerSpec spec) {
        super(properties);
        this.spec = spec;
        this.codec = simpleCodec(p -> new ComputerBlock(p, spec));
        float[] c = spec.shapeClosed();
        VoxelShape base = Block.box(c[0], c[1], c[2], c[3], c[4], c[5]);
        this.closed = shapes(base, null);
        float[] o = spec.shapeOpen();
        this.open = o == null ? closed : shapes(base, Block.box(o[0], o[1], o[2], o[3], o[4], o[5]));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ETAT, FERME));
    }

    public ComputerSpec spec() {
        return spec;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ETAT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ComputerBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        int etat = state.getValue(ETAT);
        int next;
        if (player.isShiftKeyDown()) next = FERME;
        else if (etat == PAGE) next = FERME;
        else if (etat == FERME && !spec.lid()) next = CONNEXION;   // PC fixe : pas d'écran à ouvrir, il s'allume
        else next = etat + 1;
        if (next == etat) return InteractionResult.CONSUME;
        level.setBlock(pos, state.setValue(ETAT, next), Block.UPDATE_ALL);
        if (spec.lid() && next == OUVERT) sound(level, pos, SoundEvents.BAMBOO_WOOD_TRAPDOOR_OPEN, 0.7f, 1.4f);
        else if (spec.lid() && next == FERME) sound(level, pos, SoundEvents.BAMBOO_WOOD_TRAPDOOR_CLOSE, 0.7f, 1.4f);
        else if (next == FERME) sound(level, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.3f, 1.2f);
        else if (next == CONNEXION) sound(level, pos, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.4f, 1.2f);
        else sound(level, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.25f, 1.8f);
        return InteractionResult.CONSUME;
    }

    private static void sound(Level level, BlockPos pos, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, pos, sound, SoundSource.BLOCKS, volume, pitch);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape[] s = state.getValue(ETAT) == FERME ? closed : open;
        return switch (state.getValue(FACING)) {
            case EAST -> s[1];
            case SOUTH -> s[2];
            case WEST -> s[3];
            default -> s[0];
        };
    }

    /** La même forme tournée vers le nord, l'est, le sud et l'ouest. */
    private static VoxelShape[] shapes(VoxelShape a, VoxelShape b) {
        VoxelShape[] out = new VoxelShape[4];
        for (int i = 0; i < 4; i++) {
            VoxelShape s = rotate(a, i);
            if (b != null) s = Shapes.or(s, rotate(b, i));
            out[i] = s;
        }
        return out;
    }

    private static VoxelShape rotate(VoxelShape shape, int quarter) {
        VoxelShape[] out = {Shapes.empty()};
        shape.forAllBoxes((x1, y1, z1, x2, y2, z2) -> {
            double[] b = switch (quarter) {
                case 1 -> new double[] {1 - z2, y1, x1, 1 - z1, y2, x2};
                case 2 -> new double[] {1 - x2, y1, 1 - z2, 1 - x1, y2, 1 - z1};
                case 3 -> new double[] {z1, y1, 1 - x2, z2, y2, 1 - x1};
                default -> new double[] {x1, y1, z1, x2, y2, z2};
            };
            out[0] = Shapes.or(out[0], Shapes.box(b[0], b[1], b[2], b[3], b[4], b[5]));
        });
        return out[0];
    }
}
