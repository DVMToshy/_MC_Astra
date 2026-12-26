package fr.pandoramc.cadre;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Cadre photo (champ "cadre") : accroché si on clique sur un mur, debout si on clique sur le dessus d'un bloc.
 * Debout, il regarde le joueur qui le pose, dans 16 directions comme une pancarte : FACING + CRAN x 22,5°.
 */
public class CadreBlock extends ContentBlock {
    public static final BooleanProperty MUR = BooleanProperty.create("mur");
    /** Quarts de quart de tour (22,5°) ajoutés à FACING, dans le sens des aiguilles d'une montre vu du dessus. */
    public static final IntegerProperty CRAN = IntegerProperty.create("cran", 0, 3);

    private final MapCodec<CadreBlock> codec;
    private final VoxelShape[] mur;
    /** Debout : une forme par direction (FACING, puis cran). */
    private final VoxelShape[] debout = new VoxelShape[16];

    public CadreBlock(Properties properties, double[][] boxes, double[][] boxesMur) {
        super(properties, boxes);
        this.codec = simpleCodec(p -> new CadreBlock(p, boxes, boxesMur));
        this.mur = rotatedShapes(boxesMur);
        for (int cran = 0; cran < 4; cran++) {
            VoxelShape[] formes = rotatedShapes(cran == 0 ? boxes : tournees(boxes, Math.toRadians(cran * 22.5)));
            for (int d = 0; d < 4; d++) debout[d * 4 + cran] = formes[d];
        }
        registerDefaultState(defaultBlockState().setValue(MUR, false).setValue(CRAN, 0));
    }

    /** Les boîtes tournées autour du milieu du bloc : on garde les colonnes d'un pixel dont le centre tombe dedans. */
    private static double[][] tournees(double[][] boxes, double angle) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        java.util.List<double[]> out = new java.util.ArrayList<>();
        for (double[] b : boxes) {
            for (int z = -4; z < 20; z++) {
                int debut = Integer.MIN_VALUE;
                for (int x = -4; x <= 20; x++) {
                    double dx = x - 7.5, dz = z - 7.5;
                    double mx = 8 + dx * cos + dz * sin, mz = 8 - dx * sin + dz * cos;   // point du modèle non tourné
                    boolean plein = x < 20 && mx >= b[0] && mx <= b[3] && mz >= b[2] && mz <= b[5];
                    if (plein && debut == Integer.MIN_VALUE) debut = x;
                    if (!plein && debut != Integer.MIN_VALUE) {
                        out.add(new double[]{debut, b[1], z, x, b[4], z + 1});
                        debut = Integer.MIN_VALUE;
                    }
                }
            }
        }
        return out.isEmpty() ? boxes : out.toArray(double[][]::new);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(MUR, CRAN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(MUR) ? mur[shapeIndex(state)] : debout[shapeIndex(state) * 4 + state.getValue(CRAN)];
    }

    /** Angle (degrés, sens des aiguilles d'une montre vu du dessus) entre le modèle tourné vers le nord et ce cadre. */
    public static float angle(BlockState state) {
        return shapeIndex(state) * 90 + (state.getValue(MUR) ? 0 : state.getValue(CRAN) * 22.5F);
    }

    // ---------------------------------------------------------------- pose

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        BlockState s;
        if (face.getAxis().isHorizontal()) {
            s = defaultBlockState().setValue(MUR, true).setValue(FACING, face);
        } else {
            int seizieme = RotationSegment.convertToSegment(context.getRotation() + 180);   // 0 = sud, 4 = ouest...
            s = defaultBlockState().setValue(FACING, Direction.from2DDataValue(seizieme / 4)).setValue(CRAN, seizieme % 4);
        }
        return s.canSurvive(context.getLevel(), context.getClickedPos()) ? s : null;
    }

    private static Direction appui(BlockState state) {
        return state.getValue(MUR) ? state.getValue(FACING).getOpposite() : Direction.DOWN;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos p = pos.relative(appui(state));
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** Le mur ou le meuble est cassé : le cadre tombe. */
    @Override
    protected BlockState updateShape(BlockState state, Direction cote, BlockState voisin, LevelAccessor level, BlockPos pos, BlockPos autre) {
        return cote == appui(state) && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, cote, voisin, level, pos, autre);
    }
}
