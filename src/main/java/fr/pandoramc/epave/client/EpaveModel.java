package fr.pandoramc.epave.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.math.Transformation;

import fr.pandoramc.content.client.GiantModel;
import fr.pandoramc.epave.EpaveBlock;
import fr.pandoramc.epave.EpaveBlock.Ouvrant;
import fr.pandoramc.epave.EpaveBlockEntity;
import fr.pandoramc.epave.Epaves;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Épave : la caisse, plus chaque pièce fermée ou ouverte. Une pièce en mouvement est laissée à {@link EpaveRenderer}. */
public class EpaveModel extends GiantModel {
    private record Cle(BlockState state, int piece, boolean ouvert) {}

    private final EpaveBlock block;
    private final float echelle;
    private final BakedModel[] pieces;
    private final Map<Cle, List<BakedQuad>> cache = new ConcurrentHashMap<>();

    public EpaveModel(BakedModel caisse, float echelle, EpaveBlock block, Map<ModelResourceLocation, BakedModel> modeles) {
        super(caisse, echelle);
        this.block = block;
        this.echelle = echelle;
        this.pieces = block.ouvrants().stream().map(o -> modeles.get(ModelResourceLocation.standalone(o.modele()))).toArray(BakedModel[]::new);
    }

    /** Les pièces ne sont reliées à aucun état de bloc : il faut demander leur chargement. */
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        Epaves.BLOCKS.forEach(b -> ((EpaveBlock) b.get()).ouvrants().forEach(o -> event.register(ModelResourceLocation.standalone(o.modele()))));
    }

    /** Du modèle de la pièce (tourné vers le nord, fermée) à sa place dans le monde. ouverture : 0 fermée, 1 ouverte. */
    static Matrix4f place(BlockState state, Ouvrant o, float echelle, float ouverture) {
        float a = (float) Math.toRadians(o.angle() * ouverture), x = o.pivot()[0] / 16, y = o.pivot()[1] / 16, z = o.pivot()[2] / 16;
        return new Matrix4f().translate(0.5F, 0, 0.5F).rotateY((float) Math.toRadians(-90 * EpaveBlock.quarts(state))).scale(echelle).translate(-0.5F, 0, -0.5F)
                .translate(x, y, z).rotate(a, o.axe() == 'x' ? 1 : 0, o.axe() == 'y' ? 1 : 0, o.axe() == 'z' ? 1 : 0).translate(-x, -y, -z);
    }

    /** Les faces d'une pièce, à cette ouverture. */
    static void faces(BakedModel modele, Matrix4f place, List<BakedQuad> out) {
        IQuadTransformer t = QuadTransformers.applying(new Transformation(place));
        RandomSource hasard = RandomSource.create(42);
        for (Direction s : SIDES) for (BakedQuad q : modele.getQuads(null, s, hasard, ModelData.EMPTY, null)) {
            out.add(new BakedQuad(t.process(q).getVertices(), q.getTintIndex(), Direction.rotate(place, q.getDirection()), q.getSprite(), q.isShade(), q.hasAmbientOcclusion()));
        }
    }

    private List<BakedQuad> piece(Cle c) {
        List<BakedQuad> out = new ArrayList<>();
        if (pieces[c.piece] != null) faces(pieces[c.piece], place(c.state, block.ouvrants().get(c.piece), echelle, c.ouvert ? 1 : 0), out);
        return out;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        if (side != null || state == null || type != null && !type.equals(RenderType.cutout())) return List.of();
        EpaveBlockEntity.Pose pose = data.get(EpaveBlockEntity.POSE);
        int ouvertes = pose == null ? 0 : pose.ouvertes(), mobiles = pose == null ? 0 : pose.mobiles();
        List<BakedQuad> out = new ArrayList<>(super.getQuads(state, null, rand, ModelData.EMPTY, null));
        for (Ouvrant o : block.ouvrants()) {
            if ((mobiles >> o.bit() & 1) == 0) out.addAll(cache.computeIfAbsent(new Cle(state, o.bit(), (ouvertes >> o.bit() & 1) != 0), this::piece));
        }
        return out;
    }
}
