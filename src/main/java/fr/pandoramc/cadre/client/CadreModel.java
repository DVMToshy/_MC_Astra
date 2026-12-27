package fr.pandoramc.cadre.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.math.Transformation;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.cadre.CadreBlock;
import fr.pandoramc.cadre.CadreBlockEntity;
import fr.pandoramc.cadre.Cadres;
import fr.pandoramc.cadre.Cadres.Tirage;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;

/** Cadre photo posé : le modèle du cadre tiré au hasard, avec sa photo, à sa taille et tourné comme il faut. Fait partie du monde comme un bloc. */
public class CadreModel extends BakedModelWrapper<BakedModel> {
    private static final Direction[] FACES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    private static volatile Map<String, BakedModel> cadres = Map.of();
    private static volatile Map<String, TextureAtlasSprite> photos = Map.of();
    private static volatile Map<String, float[][]> coins = Map.of();

    private CadreModel(BakedModel base) {
        super(base);
    }

    private static ModelResourceLocation cle(String modele) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/cadre/" + modele));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (String m : Cadres.MODELES.keySet()) event.register(cle(m));
    }

    public static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        Map<String, BakedModel> c = new HashMap<>();
        Map<String, float[][]> k = new HashMap<>();
        for (String m : Cadres.MODELES.keySet()) {
            BakedModel b = models.get(cle(m));
            if (b == null) continue;
            c.put(m, b);
            float[][] q = lireCoins(b);
            if (q != null) k.put(m, q);
        }
        coins = k;
        Map<String, TextureAtlasSprite> p = new HashMap<>();
        for (String photo : Cadres.PHOTOS) {
            p.put(photo, event.getTextureGetter().apply(new Material(TextureAtlas.LOCATION_BLOCKS,
                    ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/cadre/photo/" + photo))));
        }
        cadres = c;
        photos = p;
        CodePhoto.charger(p, event.getTextureGetter().apply(new Material(TextureAtlas.LOCATION_BLOCKS,
                ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/cadre/code"))));
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof CadreBlock)) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (cle, b) -> b instanceof CadreModel ? b : new CadreModel(b));
            }
        }
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        if (state == null) return super.getQuads(null, side, rand, data, type);
        if (side != null || data.has(CadreBlockEntity.ATTENTE) || type != null && !type.equals(RenderType.cutout())) return List.of();
        Tirage t = data.get(CadreBlockEntity.TIRAGE);
        if (t == null) t = Cadres.defaut(state);
        boolean mur = state.getValue(CadreBlock.MUR);
        BakedModel cadre = cadres.get(t.modele(mur));
        TextureAtlasSprite photo = photos.get(t.photo());
        if (cadre == null || photo == null && !t.vide()) return super.getQuads(state, null, rand, data, type);
        Matrix4f m = place(state, t);
        IQuadTransformer place = QuadTransformers.applying(new Transformation(m));
        String code = data.get(CadreBlockEntity.CODE);
        List<BakedQuad> out = new ArrayList<>();
        for (Direction s : FACES) for (BakedQuad q : cadre.getQuads(state, s, rand, ModelData.EMPTY, null)) {
            BakedQuad n = place.process(q);
            TextureAtlasSprite sprite = q.getSprite();
            boolean estPhoto = sprite.contents().name().getPath().endsWith("_1");   // la photo d'exemple du modèle
            if (estPhoto && t.vide()) continue;
            if (estPhoto && code != null && !code.isEmpty() && (q.getDirection() == Direction.NORTH || q.getDirection() == Direction.UP)) {
                CodePhoto.ecrire(out, n, sprite, Direction.rotate(m, q.getDirection()), t.photo(), code);
            }
            if (estPhoto) changerPhoto(n.getVertices(), sprite, photo);
            out.add(new BakedQuad(n.getVertices(), q.getTintIndex(), Direction.rotate(m, q.getDirection()), estPhoto ? photo : sprite, q.isShade(), q.hasAmbientOcclusion()));
        }
        return out;
    }

    /** Du modèle tourné vers le nord au cadre tel qu'il est posé. */
    static Matrix4f place(BlockState state, Tirage t) {
        boolean mur = state.getValue(CadreBlock.MUR);
        double[] o = CadreBlock.centre(mur);
        float penche = (float) Math.toRadians(t.penche());
        float x = (float) o[0] / 16, y = (float) o[1] / 16, z = (float) o[2] / 16;
        return new Matrix4f().translate(0.5F, 0, 0.5F).rotateY((float) Math.toRadians(-CadreBlock.angle(state))).translate(-0.5F, 0, -0.5F)
                .translate(x, y, z).rotate(penche, 0, mur ? 0 : 1, mur ? 1 : 0).scale(t.taille()).translate(-x, -y, -z);
    }

    /** L'endroit de la photo dans un modèle de cadre : 4 coins { x, y, z, u, v }, ou null. */
    @Nullable
    static float[][] coins(String modele) {
        return coins.get(modele);
    }

    @Nullable
    private static float[][] lireCoins(BakedModel cadre) {
        for (Direction s : FACES) for (BakedQuad q : cadre.getQuads(null, s, RandomSource.create(0), ModelData.EMPTY, null)) {
            TextureAtlasSprite sprite = q.getSprite();
            if (q.getDirection() != Direction.NORTH || !sprite.contents().name().getPath().endsWith("_1")) continue;
            int[] v = q.getVertices();
            float[][] out = new float[4][5];
            for (int i = 0; i < 4; i++) {
                int k = i * IQuadTransformer.STRIDE;
                for (int j = 0; j < 3; j++) out[i][j] = Float.intBitsToFloat(v[k + IQuadTransformer.POSITION + j]);
                out[i][3] = Math.round((Float.intBitsToFloat(v[k + IQuadTransformer.UV0]) - sprite.getU0()) / (sprite.getU1() - sprite.getU0()));
                out[i][4] = Math.round((Float.intBitsToFloat(v[k + IQuadTransformer.UV0 + 1]) - sprite.getV0()) / (sprite.getV1() - sprite.getV0()));
            }
            return out;
        }
        return null;
    }

    private static void changerPhoto(int[] v, TextureAtlasSprite avant, TextureAtlasSprite apres) {
        for (int i = 0; i < 4; i++) {
            int k = i * IQuadTransformer.STRIDE + IQuadTransformer.UV0;
            float u = (Float.intBitsToFloat(v[k]) - avant.getU0()) / (avant.getU1() - avant.getU0());
            float w = (Float.intBitsToFloat(v[k + 1]) - avant.getV0()) / (avant.getV1() - avant.getV0());
            v[k] = Float.floatToRawIntBits(apres.getU(u));
            v[k + 1] = Float.floatToRawIntBits(apres.getV(w));
        }
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
        return ChunkRenderTypeSet.of(RenderType.cutout());
    }

    /** Sans ombres de coin : un cadre tourné dépasse un peu du bloc et deviendrait noir. */
    @Override
    public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType type) {
        return TriState.FALSE;
    }
}
