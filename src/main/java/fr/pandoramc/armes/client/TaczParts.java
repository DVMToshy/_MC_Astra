package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.GunDisplayInstance;

import fr.pandoramc.armes.TaczGuns;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Dessine des morceaux (os) du modèle 3D d'une arme TaCZ, un groupe à la fois : c'est ce qui découpe l'arme en pièces
 * pour le montage pièce par pièce. Seule classe qui touche au modèle de TaCZ : ne l'appeler que si TaCZ est chargé.
 *
 * <p>Une pièce dessine chacun de ses os avec leurs sous-os, sauf ceux d'une autre pièce et les os « techniques »
 * (mains, balles, chargeurs allongés, accessoires, positions de caméra…).
 */
final class TaczParts {
    /** Os jamais dessinés : mains, balles, douilles, chargeurs allongés, accessoires, repères. */
    static final Pattern JUNK = Pattern.compile("^(left|right)hand(_pos)?$|_pos$|flash|^bullet|bullet_in|round|extended|extd|shell"
            + "|camera|view|positioning|ground|fixed|refit|constraint|additional|illuminated|mount|rail|stock_light|stock_tactical"
            + "|stock_tac|ar_stock_adapter|loader|762x|laser", Pattern.CASE_INSENSITIVE);

    /** Un modèle prêt à découper : sa texture, sa racine, et la vue de profil (modèle → écran, en unités du modèle). */
    record Model(ResourceLocation texture, BedrockPart root, Matrix4f view, float[] box) {
    }

    private static final Map<String, Optional<Model>> CACHE = new HashMap<>();

    private TaczParts() {
    }

    static void clear() {
        CACHE.clear();
    }

    /** Le modèle de cette arme (null si TaCZ ne la connaît pas). */
    static Model model(String gunId) {
        return CACHE.computeIfAbsent(gunId, k -> {
            try {
                ItemStack stack = ArmurerieClient.gun(k);
                Optional<GunDisplayInstance> d = TimelessAPI.getGunDisplay(stack);
                if (d.isEmpty()) return Optional.empty();
                BedrockGunModel m = d.get().getGunModel();
                ResourceLocation tex = d.get().getModelTexture();
                if (m == null || tex == null || m.getRootNode() == null) return Optional.empty();
                return Optional.of(build(m.getRootNode(), tex));
            } catch (RuntimeException | LinkageError e) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    /** Vue de profil : la longueur de l'arme à l'horizontale, la bouche du canon à droite, le haut en haut. */
    private static Model build(BedrockPart root, ResourceLocation tex) {
        float[] b = box(root, null, null, new Matrix4f());
        float ex = b[3] - b[0], ey = b[4] - b[1], ez = b[5] - b[2];
        boolean alongX = ex > ez;
        float cx = (b[0] + b[3]) / 2, cy = (b[1] + b[4]) / 2, cz = (b[2] + b[5]) / 2;
        Vector3f muzzle = find(root, "muzzle", new PoseStack());
        float sL = 1, sU = -1;
        if (muzzle != null) {
            sL = (alongX ? muzzle.x - cx : muzzle.z - cz) >= 0 ? 1 : -1;
            // la bouche du canon est au-dessus du centre de l'arme (la crosse et le chargeur descendent)
            sU = muzzle.y < cy ? 1 : -1;
        }
        Matrix4f view = alongX
                ? new Matrix4f(sL, 0, 0, 0, 0, sU, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1)
                : new Matrix4f(0, 0, 1, 0, 0, sU, 0, 0, sL, 0, 0, 0, 0, 0, 0, 1);
        return new Model(tex, root, view, box(root, null, null, view));
    }

    /** Position (dans le repère du modèle) du premier os dont le nom contient {@code part}. */
    private static Vector3f find(BedrockPart p, String part, PoseStack ps) {
        ps.pushPose();
        p.translateAndRotateAndScale(ps);
        Vector3f found = null;
        if (p.name != null && p.name.toLowerCase().contains(part)) found = ps.last().pose().transformPosition(new Vector3f());
        for (BedrockPart c : p.children) {
            if (found != null) break;
            found = find(c, part, ps);
        }
        ps.popPose();
        return found;
    }

    /** Tous les os qui ont de la matière (pour l'éditeur), dans l'ordre du modèle. */
    static List<String> bones(Model m) {
        List<String> out = new ArrayList<>();
        collect(m.root(), out);
        return out;
    }

    private static void collect(BedrockPart p, List<String> out) {
        if (p.name != null && JUNK.matcher(p.name).find()) return;
        if (p.name != null && !p.cubes.isEmpty()) out.add(p.name);
        for (BedrockPart c : p.children) collect(c, out);
    }

    /** Parcourt les os d'une pièce ({@code want}) en sautant ceux des autres pièces ({@code others}). */
    private interface Visit {
        void at(PoseStack.Pose pose, BedrockPart part);
    }

    private static void walk(BedrockPart p, PoseStack ps, Set<String> want, Set<String> others, boolean inside, Visit v) {
        if (p.name != null && JUNK.matcher(p.name).find()) return;
        ps.pushPose();
        p.translateAndRotateAndScale(ps);
        boolean in = want == null || (p.name != null && want.contains(p.name)) || (inside && (p.name == null || !others.contains(p.name)));
        if (in && !p.cubes.isEmpty()) v.at(ps.last(), p);
        for (BedrockPart c : p.children) walk(c, ps, want, others, in, v);
        ps.popPose();
    }

    /** Boîte (min x,y,z, max x,y,z) d'une pièce, après {@code view}. {@code want} null = toute l'arme. */
    static float[] box(BedrockPart root, Set<String> want, Set<String> others, Matrix4f view) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        Recorder rec = new Recorder(b);
        PoseStack ps = new PoseStack();
        ps.last().pose().set(view);
        walk(root, ps, want, others == null ? Set.of() : others, false,
                (pose, part) -> part.compile(pose, rec, 0xF000F0, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1));
        if (b[0] > b[3]) return new float[]{0, 0, 0, 0, 0, 0};
        return b;
    }

    static float[] box(Model m, Set<String> want, Set<String> others) {
        return box(m.root(), want, others, m.view());
    }

    /**
     * Dessine une pièce (ou toute l'arme si {@code want} est null). Le {@code ps} doit déjà placer le repère de la vue
     * (unités du modèle) à l'écran ; la vue de profil est ajoutée ici.
     */
    static void render(PoseStack ps, MultiBufferSource buffers, Model m, Set<String> want, Set<String> others,
                       float r, float g, float b, float a) {
        render(ps, buffers, m, want, others, r, g, b, a, 0xF000F0);
    }

    private static void render(PoseStack ps, MultiBufferSource buffers, Model m, Set<String> want, Set<String> others,
                               float r, float g, float b, float a, int light) {
        RenderType type = a < 1 ? RenderType.entityTranslucent(m.texture()) : RenderType.entityCutoutNoCull(m.texture());
        VertexConsumer vc = buffers.getBuffer(type);
        ps.pushPose();
        ps.last().pose().mul(m.view());
        ps.last().normal().mul(new org.joml.Matrix3f(m.view()));
        walk(m.root(), ps, want, others == null ? Set.of() : others, false,
                (pose, part) -> part.compile(pose, vc, light, OverlayTexture.NO_OVERLAY, r, g, b, a));
        ps.popPose();
    }

    // ---- façade sans type TaCZ (l'écran peut se charger même sans TaCZ) ----

    static Object modelFor(String gun) {
        return model(gun);
    }

    static List<String> bonesOf(Object m) {
        return bones((Model) m);
    }

    static float[] boxOf(Object m, Set<String> want, Set<String> others) {
        return box((Model) m, want, others);
    }

    static void draw(PoseStack ps, MultiBufferSource buffers, Object m, Set<String> want, Set<String> others, float r, float g, float b, float a) {
        render(ps, buffers, (Model) m, want, others, r, g, b, a);
    }

    /** Pièce dessinée dans le monde, avec la lumière de l'endroit. */
    static void drawLit(PoseStack ps, MultiBufferSource buffers, Object m, Set<String> want, Set<String> others, int light) {
        render(ps, buffers, (Model) m, want, others, 1, 1, 1, 1, light);
    }

    /** La vue de profil inverse-t-elle la gauche et la droite de l'arme ? */
    static boolean miroir(Object m) {
        return ((Model) m).view().determinant3x3() < 0;
    }

    /** Découpe automatique : toutes les pièces proposées pour cette arme (aucun morceau oublié). */
    static List<Decoupe.Piece> decouper(Object m, String gun) {
        Model md = (Model) m;
        List<Decoupe.Os> out = new ArrayList<>();
        PoseStack ps = new PoseStack();
        ps.last().pose().set(md.view());
        os(md.root(), ps, List.of(), out);
        return Decoupe.decouper(out, gun, TaczGuns.type(gun));
    }

    private static void os(BedrockPart p, PoseStack ps, List<String> parents, List<Decoupe.Os> out) {
        if (p.name != null && JUNK.matcher(p.name).find()) return;
        ps.pushPose();
        p.translateAndRotateAndScale(ps);
        if (p.name != null && !p.cubes.isEmpty()) {
            float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            p.compile(ps.last(), new Recorder(b), 0xF000F0, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
            out.add(new Decoupe.Os(p.name, parents, b));
        }
        List<String> next = parents;
        if (p.name != null) {
            next = new ArrayList<>();
            next.add(p.name);
            next.addAll(parents);
        }
        for (BedrockPart c : p.children) os(c, ps, next, out);
        ps.popPose();
    }

    /** Toutes les faces de l'arme, de profil, avec le numéro de leur pièce (sans pièce réglée : toute l'arme, numéro -1). */
    static List<Dessin.Face> faces(Object m, List<Set<String>> parts) {
        Model md = (Model) m;
        List<Dessin.Face> out = new ArrayList<>();
        boolean none = parts.stream().allMatch(Set::isEmpty);
        for (int i = none ? -1 : 0; i < (none ? 0 : parts.size()); i++) {
            int part = i;
            PoseStack ps = new PoseStack();
            ps.last().pose().set(md.view());
            VertexConsumer rec = new Faces(out, part);
            walk(md.root(), ps, none ? null : parts.get(i), none ? Set.of() : others(parts, i), false,
                    (pose, p) -> p.compile(pose, rec, 0xF000F0, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1));
        }
        return out;
    }

    /** Os des autres pièces d'un craft (pour ne pas les dessiner avec celle-ci). */
    static Set<String> others(List<Set<String>> all, int i) {
        Set<String> out = new HashSet<>();
        for (int k = 0; k < all.size(); k++) if (k != i) out.addAll(all.get(k));
        return out;
    }

    /** Faux tampon qui ne dessine rien : on ne lui prend que la position des sommets. */
    private abstract static class Silent implements VertexConsumer {
        @Override
        public VertexConsumer setColor(int r, int g, int bl, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    /** Note seulement où tombent les sommets (pour mesurer une pièce). */
    private static final class Recorder extends Silent {
        private final float[] b;

        Recorder(float[] b) {
            this.b = b;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            b[0] = Math.min(b[0], x);
            b[1] = Math.min(b[1], y);
            b[2] = Math.min(b[2], z);
            b[3] = Math.max(b[3], x);
            b[4] = Math.max(b[4], y);
            b[5] = Math.max(b[5], z);
            return this;
        }
    }

    /** Range les sommets par faces de 4 (pour le dessin du plan). */
    private static final class Faces extends Silent {
        private final List<Dessin.Face> out;
        private final int part;
        private float[] cur = new float[12];
        private int n;

        Faces(List<Dessin.Face> out, int part) {
            this.out = out;
            this.part = part;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            cur[n] = x;
            cur[n + 1] = y;
            cur[n + 2] = z;
            n += 3;
            if (n == 12) {
                out.add(new Dessin.Face(cur, part));
                cur = new float[12];
                n = 0;
            }
            return this;
        }
    }
}
