package fr.pandoramc.agriculture.client;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.math.Transformation;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.BacBlock;
import fr.pandoramc.agriculture.BacBlockEntity;
import fr.pandoramc.agriculture.BacBlockEntity.Pose;
import fr.pandoramc.content.ContentItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;

/** Bac de culture : son modèle, plus ses plants. Ils font partie du monde comme des blocs : un champ entier ne ralentit pas le jeu. */
public class BacModel extends BakedModelWrapper<BakedModel> {
    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    /** Modèles des plants (content/cultures), par nom : ex. tomate_2_sain. */
    private static volatile Map<String, BakedModel> plants = Map.of();

    /** Texture toute blanche fournie par NeoForge. */
    private static final ResourceLocation BLANC = ResourceLocation.fromNamespaceAndPath("neoforge", "white");

    private BacModel(BakedModel bac) {
        super(bac);
    }

    private static ModelResourceLocation cle(String id) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "culture/" + id));
    }

    private static List<String> noms() {
        List<String> l = new ArrayList<>();
        try (InputStream in = ContentItems.class.getResourceAsStream("cultures.json")) {
            if (in != null) for (JsonElement e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray()) l.add(e.getAsString());
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : plantes cultivées illisibles", e);
        }
        return l;
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (String id : noms()) event.register(cle(id));
    }

    public static void wrap(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        Map<String, BakedModel> m = new HashMap<>();
        for (String id : noms()) {
            BakedModel b = models.get(cle(id));
            if (b != null) m.put(id, b);
        }
        plants = m;
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof BacBlock)) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                models.computeIfPresent(BlockModelShaper.stateToModelLocation(state), (k, b) -> b instanceof BacModel ? b : new BacModel(b));
            }
        }
    }

    /** Le plant, pied au point voulu du bac, tourné comme lui. */
    private static IQuadTransformer place(BlockState state, Pose p) {
        return QuadTransformers.applying(new Transformation(new Matrix4f()
                .translate(0.5F, 0, 0.5F).rotateY((float) Math.toRadians(-90 * BacBlock.tours(state))).translate(-0.5F, 0, -0.5F)
                .translate(p.x() / 16, p.y() / 16, p.z() / 16).rotateY((float) Math.toRadians(90 * p.tour())).scale(p.taille())
                .translate(-0.5F, 0, -0.5F)));
    }

    /** Fluorescence d'un OGM lumineux : couleur du liseré (0xAABBGGRR) et son épaisseur autour de chaque morceau, en blocs. */
    private static final int FLUO = 0xFFFFF03C;
    private static final float LISERE = 0.07F / 16;

    /**
     * Le liseré lumineux d'une face : la même, un peu plus grande et retournée. On n'en voit que ce qui dépasse derrière la plante,
     * donc un trait vif sur tout son contour.
     */
    private static BakedQuad lisere(BakedQuad q, TextureAtlasSprite blanc) {
        int[] v = q.getVertices().clone();
        int pas = IQuadTransformer.STRIDE;
        Vector3f[] p = new Vector3f[4];
        Vector3f milieu = new Vector3f();
        for (int i = 0; i < 4; i++) {
            int k = i * pas + IQuadTransformer.POSITION;
            p[i] = new Vector3f(Float.intBitsToFloat(v[k]), Float.intBitsToFloat(v[k + 1]), Float.intBitsToFloat(v[k + 2]));
            milieu.add(p[i]);
        }
        milieu.div(4);
        Vector3f a = p[1].sub(p[0], new Vector3f()), b = p[2].sub(p[1], new Vector3f());
        Vector3f n = a.cross(b, new Vector3f());
        if (n.lengthSquared() < 1.0E-14F) return null;
        n.normalize(LISERE);
        a.normalize(LISERE);
        b.normalize(LISERE);
        float u = blanc.getU(0.5F), w = blanc.getV(0.5F);
        for (int i = 0; i < 4; i++) {
            // Les coins s'écartent du milieu de la face, et la face de son morceau.
            Vector3f d = p[i].sub(milieu, new Vector3f());
            Vector3f s = p[i].add(n, new Vector3f()).add(a.mul(Math.signum(d.dot(a)), new Vector3f())).add(b.mul(Math.signum(d.dot(b)), new Vector3f()));
            int k = (3 - i) * pas;
            v[k + IQuadTransformer.POSITION] = Float.floatToRawIntBits(s.x);
            v[k + IQuadTransformer.POSITION + 1] = Float.floatToRawIntBits(s.y);
            v[k + IQuadTransformer.POSITION + 2] = Float.floatToRawIntBits(s.z);
            v[k + IQuadTransformer.COLOR] = FLUO;
            v[k + IQuadTransformer.UV0] = Float.floatToRawIntBits(u);
            v[k + IQuadTransformer.UV0 + 1] = Float.floatToRawIntBits(w);
        }
        BakedQuad out = new BakedQuad(v, -1, q.getDirection().getOpposite(), blanc, false, false);
        QuadTransformers.settingMaxEmissivity().processInPlace(out);
        return out;
    }

    /** Un plant fluorescent : ses propres couleurs en pleine lumière, et son liseré. */
    private static void fluo(BakedQuad q, TextureAtlasSprite blanc, List<BakedQuad> out) {
        BakedQuad vif = new BakedQuad(q.getVertices().clone(), q.getTintIndex(), q.getDirection(), q.getSprite(), false, false);
        QuadTransformers.settingMaxEmissivity().processInPlace(vif);
        out.add(vif);
        BakedQuad l = lisere(q, blanc);
        if (l != null) out.add(l);
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType type) {
        List<BakedQuad> bac = super.getQuads(state, side, rand, data, type);
        List<Pose> poses = data.get(BacBlockEntity.POSES);
        if (state == null || side != null || poses == null || poses.isEmpty() || type != null && !type.equals(RenderType.cutout())) return bac;
        List<BakedQuad> out = new ArrayList<>(bac);
        TextureAtlasSprite blanc = poses.stream().anyMatch(Pose::fluo)
                ? Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(BLANC) : null;
        for (Pose p : poses) {
            BakedModel plant = plants.get(p.modele());
            if (plant == null) continue;
            IQuadTransformer t = place(state, p);
            for (Direction s : SIDES) for (BakedQuad q : plant.getQuads(state, s, rand, ModelData.EMPTY, type)) {
                if (p.fluo()) fluo(t.process(q), blanc, out);
                else out.add(t.process(q));
            }
        }
        return out;
    }

    /** Sans ombres de coin : les plants dépassent du bloc et deviendraient noirs. */
    @Override
    public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType type) {
        return TriState.FALSE;
    }
}
