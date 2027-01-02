package fr.pandoramc.outfit.client;

import java.io.Reader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.outfit.Outfits;
import fr.pandoramc.outfit.Outfits.Bone;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.joml.Vector3f;

/**
 * Géométrie des tenues (assets/pandoramc/outfits/<id>.json, produite par le build) et son dessin.
 * Chaque face est rattachée à une partie du corps et exprimée par rapport à son pivot, en pixels :
 * il suffit de se placer sur la partie du corps du modèle (qui bouge avec le joueur) puis de dessiner.
 */
public final class OutfitModels extends SimplePreparableReloadListener<Map<String, Map<String, OutfitModels.Mesh>>> {
    public static final OutfitModels INSTANCE = new OutfitModels();

    /** Pivots des parties du modèle de joueur au repos (pixels), pour dessiner une pièce seule (icône). */
    static final Map<Bone, float[]> PIVOTS = new EnumMap<>(Map.of(
            Bone.HEAD, new float[]{0, 0, 0}, Bone.BODY, new float[]{0, 0, 0},
            Bone.RIGHT_ARM, new float[]{-5, 2, 0}, Bone.LEFT_ARM, new float[]{5, 2, 0},
            Bone.RIGHT_LEG, new float[]{-1.9f, 12, 0}, Bone.LEFT_LEG, new float[]{1.9f, 12, 0}));
    /** Une face = 4 sommets (x, y, z, u, v) + normale. */
    private static final int FACE = 23;

    /**
     * Une pièce prête à dessiner.
     * @param faces  par texture, puis par partie du corps : faces à la suite (FACE nombres chacune)
     * @param bounds boîte englobante au repos (min x, y, z, max x, y, z), en pixels
     */
    public record Mesh(List<ResourceLocation> textures, List<Map<Bone, float[]>> faces, float[] bounds) {
        public boolean has(Bone bone) {
            for (Map<Bone, float[]> m : faces) if (m.containsKey(bone)) return true;
            return false;
        }
    }

    private Map<String, Map<String, Mesh>> outfits = Map.of();

    private OutfitModels() {}

    public static Mesh mesh(Outfits.Piece piece) {
        Map<String, Mesh> pieces = INSTANCE.outfits.get(piece.outfit());
        return pieces == null ? null : pieces.get(piece.key());
    }

    /** Lues pendant que le reste se charge : près de mille fichiers, qui figeaient l'écran de chargement. */
    @Override
    protected Map<String, Map<String, Mesh>> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<String, Map<String, Mesh>> lues = new HashMap<>();
        Map<ResourceLocation, Resource> found = manager.listResources("outfits", rl -> rl.getPath().endsWith(".json"));
        found.forEach((location, resource) -> {
            if (!location.getNamespace().equals(PandoraMC.MODID)) return;
            String id = location.getPath().substring("outfits/".length(), location.getPath().length() - ".json".length());
            try (Reader reader = resource.openAsReader()) {
                lues.put(id, parse(JsonParser.parseReader(reader).getAsJsonObject()));
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : tenue {} illisible", location, e);
            }
        });
        return lues;
    }

    @Override
    protected void apply(Map<String, Map<String, Mesh>> lues, ResourceManager manager, ProfilerFiller profiler) {
        outfits = lues;
        Ajustement.vider();
        PandoraMC.LOGGER.info("PandoraMC : {} tenue(s) chargée(s)", outfits.size());
    }

    private static Map<String, Mesh> parse(JsonObject json) {
        List<ResourceLocation> textures = new ArrayList<>();
        for (JsonElement t : json.getAsJsonArray("textures")) textures.add(ResourceLocation.parse(t.getAsString()));
        Map<String, Mesh> pieces = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("pieces").entrySet()) {
            JsonObject piece = entry.getValue().getAsJsonObject();
            JsonArray b = piece.getAsJsonArray("bounds");
            float[] bounds = new float[6];
            for (int i = 0; i < 6; i++) bounds[i] = b.get(i).getAsFloat();
            // Regroupe les faces par texture puis par partie du corps.
            List<Map<Bone, List<JsonArray>>> grouped = new ArrayList<>();
            for (int i = 0; i < textures.size(); i++) grouped.add(new EnumMap<>(Bone.class));
            for (Map.Entry<String, JsonElement> bone : piece.getAsJsonObject("bones").entrySet()) {
                Bone key = Bone.valueOf(bone.getKey().toUpperCase());
                for (JsonElement f : bone.getValue().getAsJsonArray()) {
                    JsonArray face = f.getAsJsonArray();
                    int tex = face.get(0).getAsInt();
                    if (tex < 0 || tex >= textures.size() || face.size() != FACE + 1) continue;
                    grouped.get(tex).computeIfAbsent(key, k -> new ArrayList<>()).add(face);
                }
            }
            List<Map<Bone, float[]>> faces = new ArrayList<>();
            for (Map<Bone, List<JsonArray>> byBone : grouped) {
                Map<Bone, float[]> out = new EnumMap<>(Bone.class);
                byBone.forEach((bone, list) -> {
                    float[] data = new float[list.size() * FACE];
                    int i = 0;
                    for (JsonArray face : list) for (int k = 1; k <= FACE; k++) data[i++] = face.get(k).getAsFloat();
                    out.put(bone, data);
                });
                faces.add(out);
            }
            pieces.put(entry.getKey(), new Mesh(textures, faces, bounds));
        }
        return pieces;
    }

    // ------------------------------------------------------------------ dessin

    public static ModelPart part(HumanoidModel<?> model, Bone bone) {
        return switch (bone) {
            case HEAD -> model.head;
            case BODY -> model.body;
            case RIGHT_ARM -> model.rightArm;
            case LEFT_ARM -> model.leftArm;
            case RIGHT_LEG -> model.rightLeg;
            case LEFT_LEG -> model.leftLeg;
        };
    }

    /** Dessine une pièce sur un modèle humanoïde, en suivant la pose de chaque partie du corps. */
    public static void renderOnModel(Mesh mesh, HumanoidModel<?> model, boolean slim, PoseStack pose,
                                     MultiBufferSource buffers, int light, int overlay) {
        for (int t = 0; t < mesh.textures().size(); t++) {
            Map<Bone, float[]> byBone = mesh.faces().get(t);
            if (byBone.isEmpty()) continue;
            VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(mesh.textures().get(t)));
            for (Map.Entry<Bone, float[]> entry : byBone.entrySet()) {
                ModelPart part = part(model, entry.getKey());
                pose.pushPose();
                part.translateAndRotate(pose);
                pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
                slimArm(pose, entry.getKey(), slim);
                float genou = Genou.angle(part);
                if (genou == 0) emit(entry.getValue(), pose, consumer, light, overlay);
                else plier(entry.getValue(), Genou.haut(part), genou, pose, consumer, light, overlay);
                pose.popPose();
            }
        }
    }

    /** Dessine seulement la partie d'une pièce accrochée à une partie du corps (bras en vue à la 1re personne). */
    public static void renderPart(Mesh mesh, Bone bone, ModelPart part, boolean slim, PoseStack pose,
                                  MultiBufferSource buffers, int light, int overlay) {
        for (int t = 0; t < mesh.textures().size(); t++) {
            float[] data = mesh.faces().get(t).get(bone);
            if (data == null) continue;
            VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(mesh.textures().get(t)));
            pose.pushPose();
            part.translateAndRotate(pose);
            pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
            slimArm(pose, bone, slim);
            emit(data, pose, consumer, light, overlay);
            pose.popPose();
        }
    }

    /** Dessine la pièce seule, au repos, avec la pose déjà placée (en pixels). Sert à l'icône de l'item. */
    public static void renderRest(Mesh mesh, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        for (int t = 0; t < mesh.textures().size(); t++) {
            Map<Bone, float[]> byBone = mesh.faces().get(t);
            if (byBone.isEmpty()) continue;
            VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(mesh.textures().get(t)));
            for (Map.Entry<Bone, float[]> entry : byBone.entrySet()) {
                float[] p = PIVOTS.get(entry.getKey());
                pose.pushPose();
                pose.translate(p[0], p[1], p[2]);
                emit(entry.getValue(), pose, consumer, light, overlay);
                pose.popPose();
            }
        }
    }

    /** Reçoit une face au repos, debout et vue de face : sa texture (rang dans la pièce), ses 4 sommets en pixels, leurs u v, sa normale. */
    public interface FaceVue {
        void face(int texture, Vector3f[] sommets, float[][] uv, Vector3f normale);
    }

    /** Parcourt les faces de la pièce, pour la montrer ailleurs que sur un joueur (l'établi). */
    public static void parcourir(Mesh mesh, FaceVue vers) {
        for (int t = 0; t < mesh.textures().size(); t++) {
            int texture = t;
            mesh.faces().get(t).forEach((bone, d) -> {
                float[] c = PIVOTS.get(bone);
                for (int i = 0; i + FACE <= d.length; i += FACE) {
                    Vector3f[] p = new Vector3f[4];
                    float[][] uv = new float[4][];
                    for (int v = 0; v < 4; v++) {
                        int o = i + v * 5;
                        p[v] = new Vector3f(d[o] + c[0], -d[o + 1] - c[1], -d[o + 2] - c[2]);
                        uv[v] = new float[] {d[o + 3], d[o + 4]};
                    }
                    vers.face(texture, p, uv, new Vector3f(d[i + 20], -d[i + 21], -d[i + 22]));
                }
            });
        }
    }

    /**
     * Bras fins (skins "Alex") : 3 pixels de large au lieu de 4. Les tenues sont modélisées pour des bras larges,
     * on resserre donc la manche du côté extérieur pour qu'elle colle au bras.
     */
    private static void slimArm(PoseStack pose, Bone bone, boolean slim) {
        if (!slim || (bone != Bone.RIGHT_ARM && bone != Bone.LEFT_ARM)) return;
        float inner = bone == Bone.RIGHT_ARM ? 1 : -1;
        pose.translate(inner, 0, 0);
        pose.scale(0.75f, 1, 1);
        pose.translate(-inner, 0, 0);
    }

    /** La même chose sur une jambe au genou plié, ou un bras au coude plié. */
    private static void plier(float[] d, float haut, float genou, PoseStack pose, VertexConsumer consumer, int light, int overlay) {
        float[] f = new float[20];
        for (int i = 0; i + FACE <= d.length; i += FACE) {
            System.arraycopy(d, i, f, 0, 20);
            Genou.face(pose.last(), consumer, f, d[i + 20], d[i + 21], d[i + 22], haut, genou, 1, -1, light, overlay);
        }
    }

    private static void emit(float[] d, PoseStack pose, VertexConsumer consumer, int light, int overlay) {
        PoseStack.Pose last = pose.last();
        for (int i = 0; i + FACE <= d.length; i += FACE) {
            float nx = d[i + 20], ny = d[i + 21], nz = d[i + 22];
            for (int v = 0; v < 4; v++) {
                int o = i + v * 5;
                consumer.addVertex(last, d[o], d[o + 1], d[o + 2])
                        .setColor(-1)
                        .setUv(d[o + 3], d[o + 4])
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(last, nx, ny, nz);
            }
        }
    }
}
