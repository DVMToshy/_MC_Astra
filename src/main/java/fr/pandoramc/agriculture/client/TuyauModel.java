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
import fr.pandoramc.carburant.FuelSourceBlock;
import fr.pandoramc.content.GiantPartBlock;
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
import net.minecraft.world.phys.AABB;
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

    /** Un modèle de content/cultures, de la taille d'un bloc posé, tourné comme lui. */
    public static List<BakedQuad> tourne(String modele, Direction face, RandomSource rand, @Nullable RenderType type) {
        return new Morceau(modele, new Vec3(8, 8, 8), face.getClockWise(), Direction.DOWN, 1).quads(rand, type);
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

    /** Plus court, il n'y a pas la place pour un manchon ou une bague. */
    private static final double COURT = 4.5;

    /** Un angle : une boule, et un manchon sur chaque tuyau qui en part. */
    static void angle(List<Morceau> l, Vec3 p, Segment avant, Segment apres) {
        l.add(noyau(p));
        if (avant.longueur() >= COURT) l.add(manchon(p, avant.vers().getOpposite()));
        if (apres.longueur() >= COURT) l.add(manchon(p, apres.vers()));
    }

    static Morceau noyau(Vec3 p) {
        return new Morceau("tuyau_coude", p, Direction.EAST, Direction.DOWN, 1);
    }

    static Morceau manchon(Vec3 p, Direction d) {
        return new Morceau("tuyau_manchon", p, d, travers(d), 1);
    }

    /** Des tuyaux bout à bout, avec leurs angles. */
    static void chemin(List<Morceau> l, List<Segment> b) {
        for (int i = 0; i < b.size(); i++) {
            tube(l, b.get(i));
            if (i < b.size() - 1) angle(l, b.get(i).fin(), b.get(i), b.get(i + 1));
        }
    }

    /** Le collier qui tient un tuyau droit. Si le support est plus bas que le bloc (bac, table), deux tiges descendent jusqu'à lui. */
    private static void bride(List<Morceau> l, BlockAndTintGetter level, BlockPos pos, Vec3 n, Direction x, Direction support) {
        BlockPos q = pos.relative(support);
        List<AABB> boites = level.getBlockState(q).getCollisionShape(level, q).toAabbs();
        Vec3 cote = Vec3.atLowerCornerOf(x.getNormal()).cross(Vec3.atLowerCornerOf(support.getNormal()));
        List<Morceau> tiges = new ArrayList<>();
        boolean tenu = boites.isEmpty();
        for (int i = -1; i <= 1; i += 2) {
            Vec3 p = n.add(cote.scale(i * 2.3)).relative(support, TuyauBlock.ECART);
            double vide = vide(boites, p.scale(1 / 16.0), support) * 16;
            if (vide > 15.9) continue;
            tenu = true;
            if (vide < 0.3) continue;
            tiges.add(new Morceau("tuyau_tige", p, support, travers(support), (float) (vide / 8)));
            tiges.add(new Morceau("tuyau_semelle", p.relative(support, vide), support, travers(support), 1));
        }
        if (!tenu) return;
        l.add(new Morceau("tuyau_bride", n, x, support, 1));
        l.addAll(tiges);
    }

    /** Distance de {@code p}, sur le bord du bloc, à la première boîte du bloc voisin ; 1 s'il n'y a rien. */
    private static double vide(List<AABB> boites, Vec3 p, Direction d) {
        double mieux = 1;
        for (AABB b : boites) {
            boolean face = true;
            for (Direction.Axis a : Direction.Axis.values()) if (a != d.getAxis() && (p.get(a) < b.min(a) || p.get(a) > b.max(a))) face = false;
            if (face) mieux = Math.min(mieux, d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? b.min(d.getAxis()) : 1 - b.max(d.getAxis()));
        }
        return Math.max(0, mieux);
    }

    static Morceau bague(Vec3 p, Direction d) {
        return new Morceau("tuyau_bague", p, d, travers(d), 1);
    }

    /** Le bout d'un tuyau de carburant va jusqu'à la tôle de la machine ; au pied d'une cuve, il passe dessous et remonte jusqu'à elle. */
    private static void prolonger(List<Morceau> l, BlockAndTintGetter level, BlockPos pos, BlockState state, Segment bout, Direction d) {
        Vec3 bord = bout.fin();
        BlockPos q = pos.relative(d);
        BlockState machine = level.getBlockState(q);
        boolean pied = state.getValue(TuyauBlock.SUPPORT) == Direction.DOWN
                && (machine.getBlock() instanceof FuelSourceBlock || machine.getBlock() instanceof GiantPartBlock && GiantPartBlock.main(machine, q).getY() == q.getY());
        if (!pied) {
            double loin = vide(machine.getShape(level, q).toAabbs(), bord.scale(1 / 16.0), d) * 16;
            if (loin > 0.3 && loin < 15.9) tube(l, new Segment(bord, d, loin));
            return;
        }
        // On avance sous la cuve jusqu'à entrer dans son socle, ou jusqu'à avoir sa tôle au-dessus.
        for (int loin = 2; loin < 48; loin++) {
            Vec3 p = bord.relative(d, loin);
            double haut = tole(level, pos, p);
            if (haut < 0) continue;
            Segment dessous = new Segment(bord, d, haut == 0 ? loin : loin + 2);
            if (haut == 0) tube(l, dessous);
            else chemin(l, List.of(dessous, new Segment(dessous.fin(), Direction.UP, haut + 1)));
            return;
        }
    }

    /** Hauteur de la première tôle au-dessus de {@code p} (pixels, depuis {@code pos}), 0 si {@code p} est dedans, -1 s'il n'y en a pas. */
    private static double tole(BlockAndTintGetter level, BlockPos pos, Vec3 p) {
        Vec3 v = p.scale(1 / 16.0).add(Vec3.atLowerCornerOf(pos));
        double mieux = -1;
        for (int i = 0; i < 3; i++) {
            BlockPos c = BlockPos.containing(v).above(i);
            for (AABB b : level.getBlockState(c).getShape(level, c).toAabbs()) {
                AABB m = b.move(c);
                // L'échelle et la rambarde sont trop fines pour y brancher un tuyau.
                if (Math.min(b.getXsize(), b.getZsize()) < 0.25 || v.x < m.minX || v.x > m.maxX || v.z < m.minZ || v.z > m.maxZ || v.y > m.maxY) continue;
                double haut = Math.max(0, m.minY - v.y) * 16;
                if (mieux < 0 || haut < mieux) mieux = haut;
            }
        }
        return mieux;
    }

    private static List<Morceau> morceaux(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        List<Morceau> l = assembler(level, pos, state);
        if (TuyauBlock.carburant(state)) l.replaceAll(m -> new Morceau(m.modele.replace("tuyau_", "fioul_"), m.ou, m.x, m.bas, m.etire));
        return l;
    }

    private static List<Morceau> assembler(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        List<Morceau> l = new ArrayList<>();
        Vec3 n = TuyauBlock.noeud(state);
        Direction support = state.getValue(TuyauBlock.SUPPORT);
        List<Segment> departs = new ArrayList<>();
        for (Direction d : Direction.values()) {
            if (!TuyauBlock.relie(level, pos, d)) continue;
            List<Segment> b = TuyauBlock.branche(level, pos, state, d);
            chemin(l, b);
            departs.add(b.get(0));
            Segment bout = b.get(b.size() - 1);
            boolean tuyau = level.getBlockState(pos.relative(d)).getBlock() instanceof TuyauBlock;
            if (!tuyau && bout.vers() == d && TuyauBlock.carburant(state)) prolonger(l, level, pos, state, bout, d);
            if (bout.vers() != d) angle(l, bout.fin(), bout, new Segment(bout.fin(), d, 8));   // décalage au bord : un angle de chaque côté
            else if (bout.longueur() < COURT) continue;
            else if (!tuyau) l.add(bague(bout.fin().relative(d, -1.2), d));   // contre une machine, la bague reste de notre côté
            else if (d.getAxisDirection() == Direction.AxisDirection.POSITIVE) l.add(bague(bout.fin(), d));
        }
        if (state.getBlock() instanceof TuyauBlock.Raccord) {
            l.add(new Morceau("tuyau_raccord", n, Direction.EAST, Direction.DOWN, 1));
            for (Segment s : departs) l.add(new Morceau("tuyau_manchonl", n, s.vers(), travers(s.vers()), 1));
            return l;
        }
        if (departs.isEmpty()) for (Direction d : TuyauBlock.seul(state)) {
            Segment s = new Segment(n, d, 8);
            departs.add(s);
            tube(l, s);
            l.add(bague(n.relative(d, 7), d));
        }
        List<Direction> sens = departs.stream().map(Segment::vers).distinct().toList();
        if (sens.size() == 2 && sens.get(0) == sens.get(1).getOpposite()) {
            if (sens.get(0).getAxis() != support.getAxis()) bride(l, level, pos, n, sens.get(0), support);
            return l;
        }
        l.add(noyau(n));
        for (Segment s : departs) if (s.longueur() >= COURT) l.add(manchon(n, s.vers()));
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
