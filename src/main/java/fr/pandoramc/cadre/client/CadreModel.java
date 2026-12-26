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
        for (String m : Cadres.MODELES.keySet()) {
            BakedModel b = models.get(cle(m));
            if (b != null) c.put(m, b);
        }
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
                models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (k, b) -> b instanceof CadreModel ? b : new CadreModel(b));
            }
        }
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        if (state == null) return super.getQuads(null, side, rand, data, type);
        if (side != null || data.has(CadreBlockEntity.ATTENTE) || type != null && !type.equals(RenderType.cutout())) return List.of();
        Tirage t = data.get(CadreBlockEntity.TIRAGE);
        if (t == null) t = Cadres.DEFAUT;
        boolean mur = state.getValue(CadreBlock.MUR);
        BakedModel cadre = cadres.get(t.modele(mur));
        TextureAtlasSprite photo = photos.get(t.photo());
        if (cadre == null || photo == null) return super.getQuads(state, null, rand, data, type);
        double[] o = CadreBlock.centre(mur);
        float x = (float) o[0] / 16, y = (float) o[1] / 16, z = (float) o[2] / 16;
        Matrix4f m = new Matrix4f().translate(0.5F, 0, 0.5F).rotateY((float) Math.toRadians(-CadreBlock.angle(state))).translate(-0.5F, 0, -0.5F)
                .translate(x, y, z).scale(t.taille()).translate(-x, -y, -z);
        IQuadTransformer place = QuadTransformers.applying(new Transformation(m));
        String code = data.get(CadreBlockEntity.CODE);
        List<BakedQuad> out = new ArrayList<>();
        for (Direction s : FACES) for (BakedQuad q : cadre.getQuads(state, s, rand, ModelData.EMPTY, null)) {
            BakedQuad n = place.process(q);
            TextureAtlasSprite sprite = q.getSprite();
            boolean estPhoto = sprite.contents().name().getPath().endsWith("_1");   // la photo d'exemple du modèle
            if (estPhoto && code != null && !code.isEmpty() && q.getDirection() == Direction.NORTH) CodePhoto.ecrire(out, n, sprite, Direction.rotate(m, Direction.NORTH), t.photo(), code);
            if (estPhoto) changerPhoto(n.getVertices(), sprite, photo);
            out.add(new BakedQuad(n.getVertices(), q.getTintIndex(), Direction.rotate(m, q.getDirection()), estPhoto ? photo : sprite, q.isShade(), q.hasAmbientOcclusion()));
        }
        return out;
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
