package fr.pandoramc.agriculture.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.Materiel;
import fr.pandoramc.agriculture.MaterielBlock;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

/**
 * Rampe de goutteurs : posées bout à bout, elles n'en forment qu'une, avec une barre continue, un pied à chaque bout (et un tous les
 * {@link #PIED} blocs) et une seule vanne. Les morceaux sont dans content/cultures/rampe_*.
 */
public class RampeModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<List<TuyauModel.Morceau>> MORCEAUX = new ModelProperty<>();
    private static final int PIED = 3;
    private static final Vec3 MILIEU = new Vec3(8, 8, 8);

    private RampeModel(BakedModel base) {
        super(base);
    }

    private static boolean rampe(BlockState s) {
        return s.getBlock() instanceof MaterielBlock m && m.materiel() == Materiel.RAMPE_GOUTTEURS;
    }

    public static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!rampe(block.defaultBlockState())) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (k, b) -> b instanceof RampeModel ? b : new RampeModel(b));
            }
        }
    }

    /** Une rampe dans la même ligne, tournée pareil. */
    private static boolean suite(BlockAndTintGetter level, BlockPos p, BlockState state) {
        BlockState s = level.getBlockState(p);
        return rampe(s) && s.getValue(MaterielBlock.FACING) == state.getValue(MaterielBlock.FACING);
    }

    /** La vanne est sur la première rampe d'une rangée. */
    static boolean vanne(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        return !suite(level, pos.relative(state.getValue(MaterielBlock.FACING).getCounterClockWise()), state);
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        // L'axe x du modèle, une fois le bloc tourné.
        Direction x = state.getValue(MaterielBlock.FACING).getClockWise();
        boolean avant = suite(level, pos.relative(x.getOpposite()), state), apres = suite(level, pos.relative(x), state);
        List<String> noms = new ArrayList<>(List.of("rampe_barre"));
        if (avant) {
            noms.add("rampe_joint");
            if (Math.floorMod(pos.get(x.getAxis()), PIED) == 0) noms.add("rampe_pied_c");
        } else noms.addAll(List.of("rampe_pied_g", "rampe_bout_g", "rampe_vanne"));
        if (!apres) noms.addAll(List.of("rampe_pied_d", "rampe_bout_d"));
        return ModelData.builder().with(MORCEAUX, noms.stream().map(n -> new TuyauModel.Morceau(n, MILIEU, x, Direction.DOWN, 1)).toList()).build();
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        List<TuyauModel.Morceau> l = data.get(MORCEAUX);
        if (state == null || l == null) return super.getQuads(state, side, rand, data, type);
        if (side != null) return List.of();
        List<BakedQuad> out = new ArrayList<>();
        for (TuyauModel.Morceau m : l) out.addAll(m.quads(rand, type));
        return out;
    }
}
