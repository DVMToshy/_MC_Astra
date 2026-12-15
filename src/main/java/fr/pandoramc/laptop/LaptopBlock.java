package fr.pandoramc.laptop;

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
 * Le PC portable. Son état : 0 fermé, 1 ouvert éteint, 2 connexion (champ vide), 3 connexion (mot de passe tapé),
 * 4 bureau, 5 page ouverte.
 * Chaque clic droit passe à l'état suivant (après la page, il se referme) ; accroupi + clic droit le referme.
 * L'écran (couvercle) et ce qu'il affiche sont dessinés par {@link fr.pandoramc.laptop.client.LaptopRenderer}.
 */
public class LaptopBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final int FERME = 0, OUVERT = 1, CONNEXION = 2, MOT_DE_PASSE = 3, BUREAU = 4, PAGE = 5;
    public static final IntegerProperty ETAT = IntegerProperty.create("etat", FERME, PAGE);
    public static final MapCodec<LaptopBlock> CODEC = simpleCodec(LaptopBlock::new);

    private static final VoxelShape[] CLOSED = shapes(Block.box(2, 0, 2.75, 14, 1.125, 11.5), null);
    private static final VoxelShape[] OPEN = shapes(Block.box(2, 0, 2.75, 14, 1.125, 11.5), Block.box(2, 0.75, 10.5, 14, 9.5, 15));

    public LaptopBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ETAT, FERME));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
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
        return new LaptopBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        int etat = state.getValue(ETAT);
        int next = player.isShiftKeyDown() ? FERME : (etat + 1) % (PAGE + 1);
        if (next == etat) return InteractionResult.CONSUME;
        level.setBlock(pos, state.setValue(ETAT, next), Block.UPDATE_ALL);
        if (next == OUVERT) sound(level, pos, SoundEvents.BAMBOO_WOOD_TRAPDOOR_OPEN, 0.7f, 1.4f);
        else if (next == FERME) sound(level, pos, SoundEvents.BAMBOO_WOOD_TRAPDOOR_CLOSE, 0.7f, 1.4f);
        else if (next == CONNEXION) sound(level, pos, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.4f, 1.2f);
        else sound(level, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.25f, 1.8f);
        return InteractionResult.CONSUME;
    }

    private static void sound(Level level, BlockPos pos, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, pos, sound, SoundSource.BLOCKS, volume, pitch);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape[] s = state.getValue(ETAT) == FERME ? CLOSED : OPEN;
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
