package fr.pandoramc.computer;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.laptop.LaptopBlock;
import fr.pandoramc.laptop.LaptopNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Un ordinateur de la gamme : il marche comme le PC portable ({@link LaptopBlock}, même interface à l'écran),
 * avec son propre modèle, sa forme et ses écrans. Les PC fixes n'ont pas d'écran à ouvrir : ils s'allument au 1er clic.
 */
public class ComputerBlock extends LaptopBlock {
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
    }

    public ComputerSpec spec() {
        return spec;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected boolean hasLid() {
        return spec.lid();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ComputerBlockEntity(pos, state);
    }

    /** Terminal : s'éteint tout seul quand son générateur s'arrête (vérifié toutes les 2 secondes). */
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || !spec.terminal()) return null;
        return (lvl, pos, st, be) -> {
            if (lvl.getGameTime() % 40 == Math.floorMod(pos.asLong(), 40) && lvl instanceof ServerLevel sl) LaptopNetwork.checkPower(sl, pos, st);
        };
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
