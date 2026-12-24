package fr.pandoramc.flore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.math.Transformation;

import fr.pandoramc.flore.FloreBlock;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Plante en train de repousser : ses racines, et la plante par-dessus, de plus en plus grande.
 * Les fichiers blockstates donnent la plante sans sa base (« _haut ») pour les âges 1 à 7 ; on la met ici à la taille de l'âge.
 */
public class PousseModel extends BakedModelWrapper<BakedModel> {
    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    /** Les champignons ne montrent pas leurs racines. */
    private final boolean cachees;
    private final BakedModel plant;
    private final IQuadTransformer transformer;
    private final Map<BlockState, List<BakedQuad>> cache = new ConcurrentHashMap<>();

    private PousseModel(BakedModel roots, BakedModel plant, BlockState state) {
        super(roots);
        this.cachees = ((FloreBlock) state.getBlock()).disparait();
        this.plant = plant;
        this.transformer = QuadTransformers.applying(new Transformation(size(state)));
    }

    /** Agrandissement depuis le pied de la plante. */
    private static Matrix4f size(BlockState state) {
        FloreBlock block = (FloreBlock) state.getBlock();
        float k = state.getValue(FloreBlock.AGE) / (float) FloreBlock.MUR;
        Direction out = FloreBlock.outward(state);
        float x = 0.5F - out.getStepX() * 0.5F, y = 0.5F - out.getStepY() * 0.5F, z = 0.5F - out.getStepZ() * 0.5F;
        if (block.hangs() && state.getValue(FloreBlock.FACE) == AttachFace.WALL) y = 0.95F;   // lianes au mur : accrochées en haut
        float s = 0.14F + 0.86F * k, along = s;
        if (block.stump()) {   // les champignons sortent du tronc, à leur hauteur
            s = 0.6F + 0.4F * k;
            along = 1;
        }
        Direction.Axis a = out.getAxis();
        return new Matrix4f().translate(x, y, z)
                .scale(a == Direction.Axis.X ? along : s, a == Direction.Axis.Y ? along : s, a == Direction.Axis.Z ? along : s)
                .translate(-x, -y, -z);
    }

    /** Ce qui reste d'un champignon cueilli : rien. */
    private static final class Rien extends BakedModelWrapper<BakedModel> {
        Rien(BakedModel roots) {
            super(roots);
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
            return List.of();
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
            return List.of();
        }
    }

    public static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof FloreBlock flore)) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                int age = state.getValue(FloreBlock.AGE);
                if (flore.disparait() && (age == 0 || state.getValue(FloreBlock.CUEILLIE))) {
                    models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (k, m) -> m instanceof Rien ? m : new Rien(m));
                    continue;
                }
                if (age == 0 || age == FloreBlock.MUR || state.getValue(FloreBlock.CUEILLIE)) continue;
                ModelResourceLocation key = BlockModelShaper.stateToModelLocation(state);
                BakedModel plant = models.get(key), roots = models.get(BlockModelShaper.stateToModelLocation(state.setValue(FloreBlock.AGE, 0)));
                if (plant != null && roots != null && !(plant instanceof PousseModel)) models.put(key, new PousseModel(roots, plant, state));
            }
        }
    }

    /** La plante entière sans ses racines, tournée comme ce bloc (pour l'animation de cueillette). */
    static BakedModel plant(BlockModelShaper models, BlockState state) {
        BakedModel m = models.getBlockModel(state.setValue(FloreBlock.CUEILLIE, false).setValue(FloreBlock.AGE, 1));
        return m instanceof PousseModel p ? p.plant : m;
    }

    private List<BakedQuad> all(@Nullable BlockState state, RandomSource rand, ModelData data, @Nullable RenderType type) {
        List<BakedQuad> out = new ArrayList<>();
        for (Direction side : SIDES) {
            if (!cachees) out.addAll(originalModel.getQuads(state, side, rand, data, type));
            for (BakedQuad quad : plant.getQuads(state, side, rand, data, type)) out.add(transformer.process(quad));
        }
        return out;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
        return getQuads(state, side, rand, ModelData.EMPTY, null);
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data,
                                    @Nullable RenderType type) {
        if (side != null) return List.of();
        if (state == null || type != null && !type.equals(RenderType.cutout())) return all(state, rand, data, type);
        return cache.computeIfAbsent(state, s -> all(s, rand, data, type));
    }
}
