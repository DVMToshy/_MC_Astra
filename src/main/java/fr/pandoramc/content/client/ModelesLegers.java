package fr.pandoramc.content.client;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.math.Transformation;
import fr.pandoramc.PandoraMC;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Allège la mémoire des modèles du mod, sans rien changer à l'image.
 * Minecraft garde chaque bloc en cinq exemplaires (quatre directions et l'item) et tout ce qu'il a lu pour les fabriquer.
 * Ici l'item partage les faces du bloc, les autres directions sont refaites à partir du nord quand un tel bloc est
 * vraiment à l'écran, et les fiches de modèles sont oubliées une fois les modèles prêts.
 */
public final class ModelesLegers {
    private ModelesLegers() {}

    /** Les modèles viennent d'être fabriqués ; à appeler avant ceux qui les habillent (voir {@link GiantModel}). */
    public static void alleger(ModelEvent.ModifyBakingResult event) {
        Map<ModelBakery.BakedCacheKey, SimpleBakedModel> droits = new HashMap<>(), tournes = new HashMap<>();
        event.getModelBakery().bakedCache.forEach((cle, modele) -> {
            if (!cle.id().getNamespace().equals(PandoraMC.MODID) || cle.isUvLocked() || modele.getClass() != SimpleBakedModel.class) return;
            (cle.transformation().isIdentity() ? droits : tournes).put(cle, (SimpleBakedModel) modele);
        });
        Map<String, SimpleBakedModel> nord = new HashMap<>();
        Map<Integer, List<List<BakedQuad>>> connues = new HashMap<>();
        droits.forEach((cle, m) -> {
            m.unculledFaces = partager(m.unculledFaces, connues);
            nord.put(cle.id().getPath(), m);
        });
        long faites = tournes.entrySet().parallelStream().filter(e -> {
            SimpleBakedModel base = nord.get(e.getKey().id().getPath());
            return base != null && tourner(base, e.getValue(), e.getKey().transformation());
        }).count();
        PandoraMC.LOGGER.info("PandoraMC : {} modèle(s) tourné(s) allégé(s) sur {}", faites, tournes.size());
    }

    /** Tous les modèles sont en place : ce qui a servi à les fabriquer ne sert plus. */
    public static void oublier(ModelEvent.BakingCompleted event) {
        ModelBakery b = event.getModelBakery();
        b.modelResources = new HashMap<>(b.modelResources);   // il n'est pas modifiable
        b.modelResources.keySet().removeIf(k -> k.getNamespace().equals(PandoraMC.MODID));
        b.unbakedCache.keySet().removeIf(k -> k.getNamespace().equals(PandoraMC.MODID));
        b.topLevelModels.keySet().removeIf(k -> k.id().getNamespace().equals(PandoraMC.MODID));
    }

    // ---- faces partagées

    private static List<BakedQuad> partager(List<BakedQuad> faces, Map<Integer, List<List<BakedQuad>>> connues) {
        if (faces.isEmpty()) return faces;
        int h = faces.size();
        for (BakedQuad q : faces) h = h * 31 + Arrays.hashCode(q.getVertices());
        List<List<BakedQuad>> memes = connues.computeIfAbsent(h, k -> new ArrayList<>(1));
        for (List<BakedQuad> l : memes) if (pareilles(l, faces)) return l;
        memes.add(faces);
        return faces;
    }

    private static boolean pareilles(List<BakedQuad> a, List<BakedQuad> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            BakedQuad p = a.get(i), q = b.get(i);
            if (!memeGenre(p, q) || p.getDirection() != q.getDirection() || !Arrays.equals(p.getVertices(), q.getVertices())) return false;
        }
        return true;
    }

    private static boolean memeGenre(BakedQuad p, BakedQuad q) {
        return p.getSprite() == q.getSprite() && p.getTintIndex() == q.getTintIndex() && p.isShade() == q.isShade() && p.hasAmbientOcclusion() == q.hasAmbientOcclusion();
    }

    // ---- faces tournées

    /** Remplace les faces du modèle tourné par celles du nord, à tourner plus tard. Ne touche à rien si une seule face n'était pas la même. */
    private static boolean tourner(SimpleBakedModel base, SimpleBakedModel m, Transformation t) {
        Matrix4f place = t.getMatrix();
        List<BakedQuad> libres = Tournees.de(base.unculledFaces, m.unculledFaces, place);
        if (libres == null) return false;
        Map<Direction, List<BakedQuad>> cotes = new EnumMap<>(Direction.class);
        for (Direction d : Direction.values()) {
            Direction vers = Direction.rotate(place, d);
            List<BakedQuad> l = Tournees.de(base.culledFaces.get(d), m.culledFaces.get(vers), place);
            if (l == null) return false;
            cotes.put(vers, l);
        }
        m.unculledFaces = libres;
        m.culledFaces = cotes;
        return cotes.size() == 6;
    }

    private static final class Tournees extends AbstractList<BakedQuad> {
        private static final Direction[] DIRECTIONS = Direction.values();
        private final List<BakedQuad> base;
        private final Matrix4f place;
        /** Par face : sa direction, plus {@link #RANGER} si ses sommets sont remis dans l'ordre de cette direction. */
        private final byte[] sens;
        private static final int RANGER = 8;
        private volatile BakedQuad[] faces;

        private Tournees(List<BakedQuad> base, Matrix4f place, byte[] sens) {
            this.base = base;
            this.place = place;
            this.sens = sens;
        }

        /** Les faces de {@code base} tournées, ou null si cela ne redonne pas exactement {@code voulues}. */
        static List<BakedQuad> de(List<BakedQuad> base, List<BakedQuad> voulues, Matrix4f place) {
            if (base.size() != voulues.size()) return null;
            if (base.isEmpty()) return List.of();
            byte[] sens = new byte[base.size()];
            for (int i = 0; i < sens.length; i++) {
                BakedQuad q = base.get(i), v = voulues.get(i);
                if (!memeGenre(q, v)) return null;
                int d = v.getDirection().ordinal();
                if (proches(face(q, place, d | RANGER), v)) sens[i] = (byte) (d | RANGER);
                else if (proches(face(q, place, d), v)) sens[i] = (byte) d;
                else return null;
            }
            return new Tournees(base, place, sens);
        }

        private static boolean proches(BakedQuad a, BakedQuad b) {
            int[] p = a.getVertices(), q = b.getVertices();
            if (p.length != q.length) return false;
            for (int i = 0; i < p.length; i++) {
                int k = i & 7;
                if (p[i] == q[i]) continue;
                if (k < 3 && Math.abs(Float.intBitsToFloat(p[i]) - Float.intBitsToFloat(q[i])) < 1.0E-4F) continue;
                if (k == 7 && Math.abs((byte) p[i] - (byte) q[i]) <= 1 && Math.abs((byte) (p[i] >> 8) - (byte) (q[i] >> 8)) <= 1
                        && Math.abs((byte) (p[i] >> 16) - (byte) (q[i] >> 16)) <= 1) continue;
                return false;
            }
            return true;
        }

        /** Comme {@link FaceBakery} : tourne autour du milieu du bloc, range les sommets si besoin, puis recalcule la normale. */
        private static BakedQuad face(BakedQuad q, Matrix4f place, int sens) {
            int[] v = q.getVertices().clone();
            Vector4f p = new Vector4f();
            for (int o = 0; o < 32; o += 8) {
                place.transform(p.set(Float.intBitsToFloat(v[o]) - 0.5F, Float.intBitsToFloat(v[o + 1]) - 0.5F, Float.intBitsToFloat(v[o + 2]) - 0.5F, 1));
                v[o] = Float.floatToRawIntBits(p.x + 0.5F);
                v[o + 1] = Float.floatToRawIntBits(p.y + 0.5F);
                v[o + 2] = Float.floatToRawIntBits(p.z + 0.5F);
            }
            Direction d = DIRECTIONS[sens & 7];
            if ((sens & RANGER) != 0) v = ranger(v, d);
            ClientHooks.fillNormal(v, d);
            return new BakedQuad(v, q.getTintIndex(), d, q.getSprite(), q.isShade(), q.hasAmbientOcclusion());
        }

        /** Les mêmes sommets, chacun au rang que Minecraft lui donne pour une face de cette direction. */
        private static int[] ranger(int[] v, Direction d) {
            float[] bords = new float[6];
            for (int axe = 0; axe < 3; axe++) {
                float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
                for (int o = axe; o < 32; o += 8) {
                    float c = Float.intBitsToFloat(v[o]);
                    min = Math.min(min, c);
                    max = Math.max(max, c);
                }
                bords[axe == 0 ? FaceInfo.Constants.MIN_X : axe == 1 ? FaceInfo.Constants.MIN_Y : FaceInfo.Constants.MIN_Z] = min;
                bords[axe == 0 ? FaceInfo.Constants.MAX_X : axe == 1 ? FaceInfo.Constants.MAX_Y : FaceInfo.Constants.MAX_Z] = max;
            }
            int[] out = new int[32];
            for (int i = 0; i < 4; i++) {
                FaceInfo.VertexInfo c = FaceInfo.fromFacing(d).getVertexInfo(i);
                int meilleur = 0;
                float ecart = Float.MAX_VALUE;
                for (int o = 0; o < 32; o += 8) {
                    float e = Math.abs(Float.intBitsToFloat(v[o]) - bords[c.xFace]) + Math.abs(Float.intBitsToFloat(v[o + 1]) - bords[c.yFace])
                            + Math.abs(Float.intBitsToFloat(v[o + 2]) - bords[c.zFace]);
                    if (e < ecart) {
                        ecart = e;
                        meilleur = o;
                    }
                }
                System.arraycopy(v, meilleur, out, i * 8, 8);
            }
            return out;
        }

        private BakedQuad[] faces() {
            BakedQuad[] f = faces;
            if (f != null) return f;
            f = new BakedQuad[sens.length];
            for (int i = 0; i < f.length; i++) f[i] = face(base.get(i), place, sens[i]);
            return faces = f;
        }

        @Override
        public BakedQuad get(int i) {
            return faces()[i];
        }

        @Override
        public int size() {
            return sens.length;
        }
    }
}
