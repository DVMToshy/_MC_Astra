package fr.pandoramc.content.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.math.Transformation;

import fr.pandoramc.content.GiantBlocks;
import fr.pandoramc.generateur.client.GeneratorModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.CompositeModel;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;

/**
 * Modèle de bloc agrandi (blocs "echelle", voir {@link GiantBlocks}) : les faces du modèle normal sont agrandies
 * autour du milieu du bloc, posées au sol. Un modèle Minecraft ne peut pas dépasser 3 blocs (-16..32 px) ;
 * les faces déjà calculées, elles, peuvent. Aucune face n'est cachée par les blocs voisins (elles dépassent du bloc).
 */
public class GiantModel extends BakedModelWrapper<BakedModel> {
    protected static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    private final IQuadTransformer transformer;
    private record Cle(BlockState state, @Nullable RenderType type) {}

    private final Map<Cle, List<BakedQuad>> cache = new ConcurrentHashMap<>();
    /** Le modèle ne dépend que de l'état du bloc : ses faces agrandies sont gardées, sinon chaque morceau de monde redessiné les recalcule. */
    private final boolean fixe;

    public GiantModel(BakedModel original, float scale) {
        super(original);
        Matrix4f m = new Matrix4f().translate(0.5f, 0f, 0.5f).scale(scale).translate(-0.5f, 0f, -0.5f);
        this.fixe = original.getClass() == SimpleBakedModel.class || original instanceof CompositeModel.Baked || original instanceof GeneratorModel;
        this.transformer = QuadTransformers.applying(new Transformation(m));
    }

    /** Remplace le modèle de chaque état des blocs agrandis. */
    public static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        GiantBlocks.SCALES.forEach((holder, scale) -> {
            Block block = holder.get();
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                ModelResourceLocation key = BlockModelShaper.stateToModelLocation(state);
                BakedModel model = models.get(key);
                if (model != null && !(model instanceof GiantModel)) models.put(key,
                        block instanceof fr.pandoramc.epave.EpaveBlock epave ? new fr.pandoramc.epave.client.EpaveModel(model, scale, epave, models) : new GiantModel(model, scale));
            }
        });
    }

    private List<BakedQuad> all(@Nullable BlockState state, RandomSource rand, ModelData data, @Nullable RenderType type) {
        List<BakedQuad> out = new ArrayList<>();
        for (Direction side : SIDES) {
            for (BakedQuad quad : originalModel.getQuads(state, side, rand, data, type)) out.add(transformer.process(quad));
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
        if (state == null || type != null && !fixe) return all(state, rand, data, type);
        // Un modèle en plusieurs matières (vitre et métal) a ses faces à lui pour chaque matière.
        Cle cle = new Cle(state, originalModel.getClass() == SimpleBakedModel.class ? null : type);
        List<BakedQuad> faces = cache.get(cle);
        return faces != null ? faces : cache.computeIfAbsent(cle, c -> all(c.state, rand, data, c.type));
    }

    /** L'ombrage des coins (occlusion ambiante) se calcule autour d'un seul bloc : faux sur un modèle géant. */
    @Override
    public boolean useAmbientOcclusion() {
        return false;
    }

    @Override
    public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType renderType) {
        return TriState.FALSE;
    }
}
