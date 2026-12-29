package fr.pandoramc.generateur.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.client.TuyauModel;
import fr.pandoramc.generateur.GeneratorBlock;
import fr.pandoramc.generateur.Piece;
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
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Générateur : son modèle, plus les pièces d'amélioration montées dessus (content/cultures/&lt;générateur&gt;_plus_*). À placer avant GiantModel, qui agrandit le tout. */
public final class GeneratorModel extends BakedModelWrapper<BakedModel> {
    private GeneratorModel(BakedModel base) {
        super(base);
    }

    public static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof GeneratorBlock)) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                if (state.getValue(GeneratorBlock.PIECES) == 0) continue;
                models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (k, b) -> b instanceof GeneratorModel ? b : new GeneratorModel(b));
            }
        }
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        List<BakedQuad> base = super.getQuads(state, side, rand, data, type);
        if (state == null || side != null) return base;
        List<BakedQuad> out = new ArrayList<>(base);
        String id = state.getBlock() instanceof GeneratorBlock g ? g.modele().id : "generateur";
        for (Piece p : Piece.values()) {
            if (!p.dans(state.getValue(GeneratorBlock.PIECES))) continue;
            out.addAll(TuyauModel.tourne(id + "_plus_" + p.name().toLowerCase(Locale.ROOT), state.getValue(GeneratorBlock.FACING), rand, type));
        }
        return out;
    }
}
