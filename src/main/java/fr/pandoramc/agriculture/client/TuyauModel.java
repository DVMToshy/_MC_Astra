package fr.pandoramc.agriculture.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.math.Transformation;

import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.agriculture.TuyauBlock.Segment;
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
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import net.neoforged.neoforge.common.util.TriState;

/** Tuyau d'arrosage : assemble les morceaux (content/cultures/tuyau_*) selon les voisins. Fait partie du monde comme un bloc. */
public class TuyauModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<List<Morceau>> MORCEAUX = new ModelProperty<>();
    /** Longueurs modélisées, en centièmes de pixel. */
    private static final int[] LONGUEURS = {225, 575, 800, 1150, 1375};

    /** Un modèle à placer : {@code x} = où va son axe x, {@code bas} = où va son côté bas ; {@code etire} : longueur corrigée. */
    record Morceau(String modele, Vec3 ou, Direction x, Direction bas, float etire) {
        /** {@code ou} : le point du modèle (0 ou 8, 8, 8), en pixels. */
        List<BakedQuad> quads(RandomSource rand, @Nullable RenderType type) {
            BakedModel m = BacModel.modele(modele);
            if (m == null) return List.of();
            Vector3f ax = x.step(), ay = bas.getOpposite().step(), az = ax.cross(ay, new Vector3f());
            Matrix4f t = new Matrix4f().translate((float) ou.x / 16, (float) ou.y / 16, (float) ou.z / 16)
                    .mul(new Matrix4f(ax.x, ax.y, ax.z, 0, ay.x, ay.y, ay.z, 0, az.x, az.y, az.z, 0, 0, 0, 0, 1))
                    .scale(etire, 1, 1).translate(modele.charAt(6) <= '9' ? 0 : -0.5F, -0.5F, -0.5F);
            IQuadTransformer f = QuadTransformers.applying(new Transformation(t));
            List<BakedQuad> out = new ArrayList<>();
            for (Direction s : BacModel.SIDES) for (BakedQuad q : m.getQuads(null, s, rand, ModelData.EMPTY, type)) {
                BakedQuad r = f.process(q);
                // La face change de sens avec le morceau : son ombrage aussi.
                Vector3f n = t.transformDirection(q.getDirection().step());
                out.add(new BakedQuad(r.getVertices(), r.getTintIndex(), Direction.getNearest(n.x, n.y, n.z), r.getSprite(), r.isShade(), false));
            }
            return out;
        }
    }

    private TuyauModel(BakedModel base) {
        super(base);
    }

    public static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof TuyauBlock)) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (k, b) -> b instanceof TuyauModel ? b : new TuyauModel(b));
            }
        }
    }

    private static Direction travers(Direction d) {
        return d.getAxis() == Direction.Axis.Y ? Direction.NORTH : Direction.DOWN;
    }

    /** Un tube droit, coupé s'il est long, avec le modèle le plus proche de la bonne longueur. */
    static void tube(List<Morceau> l, Segment s) {
        int n = (int) Math.ceil(s.longueur() / 16);
        double part = s.longueur() / n;
        int mieux = LONGUEURS[0];
        for (int m : LONGUEURS) if (Math.abs(m / 100.0 - part) < Math.abs(mieux / 100.0 - part)) mieux = m;
        for (int i = 0; i < n; i++) l.add(new Morceau("tuyau_" + mieux, s.de().relative(s.vers(), part * i), s.vers(), travers(s.vers()), (float) (part * 100 / mieux)));
    }

    static Morceau coude(Vec3 p) {
        return new Morceau("tuyau_coude", p, Direction.EAST, Direction.DOWN, 1);
    }

    static Morceau bague(Vec3 p, Direction d) {
        return new Morceau("tuyau_bague", p, d, travers(d), 1);
    }

    private static List<Morceau> morceaux(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        List<Morceau> l = new ArrayList<>();
        Vec3 n = TuyauBlock.noeud(state);
        Direction support = state.getValue(TuyauBlock.SUPPORT);
        List<Direction> departs = new ArrayList<>();
        for (Direction d : Direction.values()) {
            if (!TuyauBlock.relie(level, pos, d)) continue;
            List<Segment> b = TuyauBlock.branche(level, pos, state, d);
            for (int i = 0; i < b.size(); i++) {
                tube(l, b.get(i));
                if (i < b.size() - 1) l.add(coude(b.get(i).fin()));
            }
            departs.add(b.get(0).vers());
            Segment bout = b.get(b.size() - 1);
            if (bout.vers() != d) l.add(coude(bout.fin()));   // décalage au bord : un angle de chaque côté
            else if (!(level.getBlockState(pos.relative(d)).getBlock() instanceof TuyauBlock) || d.getAxisDirection() == Direction.AxisDirection.POSITIVE) l.add(bague(bout.fin(), d));
        }
        if (TuyauBlock.fuit(state)) {
            Direction d = departs.isEmpty() ? TuyauBlock.seul(state)[0] : departs.get(0);
            l.add(new Morceau("tuyau_fuite", n, d, d.getAxis() == support.getAxis() ? travers(d) : support, 1));
        }
        if (state.getBlock() instanceof TuyauBlock.Raccord) {
            l.add(new Morceau("tuyau_raccord", n, Direction.EAST, Direction.DOWN, 1));
            return l;
        }
        if (departs.isEmpty()) for (Direction d : TuyauBlock.seul(state)) {
            departs.add(d);
            tube(l, new Segment(n, d, 8));
            l.add(bague(n.relative(d, 7), d));
        }
        boolean droit = departs.stream().distinct().count() == 2 && departs.contains(departs.get(0).getOpposite());
        if (!droit) l.add(coude(n));
        else if (departs.get(0).getAxis() != support.getAxis()) l.add(new Morceau("tuyau_bride", n, departs.get(0), support, 1));
        return l;
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        return ModelData.builder().with(MORCEAUX, morceaux(level, pos, state)).build();
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        List<Morceau> l = data.get(MORCEAUX);
        if (state == null || l == null) return super.getQuads(state, side, rand, data, type);
        if (side != null) return List.of();
        List<BakedQuad> out = new ArrayList<>();
        for (Morceau m : l) out.addAll(m.quads(rand, type));
        return out;
    }

    /** Sans ombres de coin : collé au sol, le tuyau deviendrait noir. */
    @Override
    public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType type) {
        return TriState.FALSE;
    }
}
