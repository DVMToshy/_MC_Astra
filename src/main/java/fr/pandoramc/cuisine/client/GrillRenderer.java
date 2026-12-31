package fr.pandoramc.cuisine.client;

import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.cuisine.Cuisine;
import fr.pandoramc.cuisine.GrillBlock;
import fr.pandoramc.cuisine.GrillBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Dessine les aliments posés sur un grill, à plat sur la grille. Pendant la cuisson, l'aliment cru brunit
 * et le modèle cuit apparaît par-dessus petit à petit : on voit l'aliment se transformer.
 */
public class GrillRenderer implements BlockEntityRenderer<GrillBlockEntity> {
    /** Taille de chaque modèle (min x, y, z puis max x, y, z, centré sur 0), calculée une fois. */
    private static final Map<BakedModel, float[]> BOUNDS = new WeakHashMap<>();
    /** Couleur de l'aliment cru quand il a fini de brunir. */
    private static final float[] BROWN = {0.62f, 0.45f, 0.30f};

    private final ItemRenderer items;

    public GrillRenderer(BlockEntityRendererProvider.Context context) {
        this.items = context.getItemRenderer();
    }

    @Override
    public void render(GrillBlockEntity grill, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        GrillBlock.Spec spec = grill.spec();
        if (spec == null || grill.getLevel() == null) return;
        BlockState state = grill.getBlockState();
        float yRot = switch (state.getValue(GrillBlock.FACING)) {
            case EAST -> 90f;
            case SOUTH -> 180f;
            case WEST -> 270f;
            default -> 0f;
        };
        long time = grill.getLevel().getGameTime();
        int quarter = Math.round(yRot / 90f);
        // Les braises rougeoient sous la grille pendant la cuisson, puis refroidissent doucement.
        float heat = grill.heat(partialTick);
        if (heat > 0.01f && PotRenderer.has("grill_braises") && near(grill)) {
            float beat = time + partialTick + grill.getBlockPos().hashCode() % 97;
            float glow = heat * (0.86f + 0.09f * Mth.sin(beat * 0.11f) + 0.05f * Mth.sin(beat * 0.37f));
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            PotRenderer.drawModel(grill.getLevel(), "grill_braises", quarter, pose, buffers, LightTexture.FULL_BRIGHT, overlay, glow, glow * (0.6f + 0.4f * heat), glow);
            pose.popPose();
        }
        for (int i = 0; i < grill.places(); i++) {
            if (!grill.used(i)) continue;
            float[] place = spec.place(i);
            float t = grill.progress(i, partialTick);
            boolean done = grill.done(i);
            pose.pushPose();
            // Repère du modèle tourné vers le nord, comme le bloc.
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            pose.translate(place[0] / 16f, spec.height() / 16f + 0.002f, place[1] / 16f);
            if (drawFood(grill, i, partialTick, quarter, time, pose, buffers, light, overlay)) {
                pose.popPose();
                continue;
            }
            // Pas de modèle fait pour la grille : on montre l'objet lui-même.
            // Pendant la cuisson, l'aliment frémit un peu sur la grille.
            if (!done) pose.translate(0, Math.max(0, Mth.sin((time + partialTick + i * 7) * 0.9f)) * 0.004f, 0);
            float width = place[2] / 16f * 0.9f, depth = place[3] / 16f * 0.9f;
            if (done || grill.raw(i).isEmpty()) {
                draw(items, grill.cooked(i), pose, buffers, light, overlay, width, depth, 1f, 1f, null, i);
            } else {
                float smooth = t * t * (3f - 2f * t);
                // Cru qui brunit et rétrécit un peu, puis le cuit qui apparaît par-dessus.
                float[] tint = {Mth.lerp(t, 1f, BROWN[0]), Mth.lerp(t, 1f, BROWN[1]), Mth.lerp(t, 1f, BROWN[2])};
                draw(items, grill.raw(i), pose, buffers, light, overlay, width, depth, 1f - 0.05f * t, 1f, tint, i);
                if (smooth > 0.01f) draw(items, grill.cooked(i), pose, buffers, light, overlay, width, depth, 1.012f - 0.05f * t, smooth, null, i);
            }
            pose.popPose();
        }
    }

    private static boolean near(GrillBlockEntity grill) {
        return grill.getBlockPos().distToCenterSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()) < 32 * 32;
    }

    /**
     * L'aliment dessiné pour la grille : cru, il brunit ; à mi-cuisson il saute et se retourne sur son côté grillé.
     * Une cuisson ratée noircit peu à peu. Renvoie false s'il n'y a pas de modèle pour cet aliment.
     */
    private static boolean drawFood(GrillBlockEntity grill, int i, float partialTick, int quarter, long time, PoseStack pose,
                                    MultiBufferSource buffers, int light, int overlay) {
        String raw = PotRenderer.grillModel(grill.raw(i)), cooked = PotRenderer.grillModel(grill.cooked(i));
        boolean burnt = BuiltInRegistries.ITEM.getKey(grill.cooked(i).getItem()).equals(Cuisine.BURNT);
        if (burnt) cooked = PotRenderer.grillCooked(raw);
        if (raw == null || cooked == null) return false;
        float t = grill.progress(i, partialTick), flip = grill.flip(i, partialTick);
        boolean done = grill.done(i), top = flip < 0.5f;
        float r = 1f, g = 1f, b = 1f;
        if (top) {
            float k = Math.min(1f, t * 2f);
            r = Mth.lerp(k, 1f, 0.74f);
            g = Mth.lerp(k, 1f, 0.56f);
            b = Mth.lerp(k, 1f, 0.42f);
        }
        if (burnt && !top) {
            float k = Mth.clamp((t - 0.5f) * 2f, 0f, 1f);
            r = Mth.lerp(k, 1f, 0.2f);
            g = Mth.lerp(k, 1f, 0.2f);
            b = Mth.lerp(k, 1f, 0.24f);
        }
        float hop = Mth.sin(flip * Mth.PI) * 0.3f;
        // Le gras frémit : l'aliment tremble à peine sur les barreaux.
        if (!done) hop += Math.max(0, Mth.sin((time + partialTick + i * 7) * 0.9f)) * 0.003f;
        float size = 1f - 0.06f * t;
        pose.pushPose();
        pose.translate(0, hop, 0);
        pose.mulPose(Axis.YP.rotationDegrees(i % 2 == 0 ? 7f : -9f));
        pose.translate(0, 0.05f, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(top ? flip * 180f : flip * 180f - 180f));
        pose.translate(0, -0.05f, 0);
        pose.scale(size, size, size);
        pose.translate(-0.5f, 0, -0.5f);
        PotRenderer.drawModel(grill.getLevel(), top ? raw : cooked, quarter, pose, buffers, light, overlay, r, g, b);
        pose.popPose();
        return true;
    }

    /** Dessine un item couché sur la grille, centré, à la taille de la place. */
    public static void draw(ItemRenderer items, ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                      float width, float depth, float grow, float alpha, float[] tint, int seed) {
        if (stack.isEmpty()) return;
        BakedModel model = items.getModel(stack, null, null, seed);
        boolean flat = !model.isGui3d();
        float[] b = BOUNDS.computeIfAbsent(model, m -> bounds(m, flat));
        float sx = b[3] - b[0], sz = b[5] - b[2];
        float scale = Math.min(width / Math.max(sx, 0.01f), depth / Math.max(sz, 0.01f)) * grow;
        pose.pushPose();
        pose.scale(scale, scale, scale);
        pose.translate(-(b[0] + b[3]) / 2, -b[1], -(b[2] + b[5]) / 2);
        // Item plat (image) : couché sur la grille, le haut de l'image vers le fond.
        if (flat) pose.mulPose(Axis.XP.rotationDegrees(90));
        float r = tint == null ? 1f : tint[0], g = tint == null ? 1f : tint[1], bl = tint == null ? 1f : tint[2];
        MultiBufferSource tinted = type -> new Tinted(buffers.getBuffer(Sheets.translucentItemSheet()), r, g, bl, alpha);
        items.render(stack, ItemDisplayContext.NONE, false, pose, tinted, light, overlay, model);
        pose.popPose();
    }

    /** Boîte du modèle telle qu'elle sera dessinée (centrée sur 0, couchée si plate). */
    private static float[] bounds(BakedModel model, boolean flat) {
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        RandomSource random = RandomSource.create(42);
        boolean any = false;
        for (Direction side : new Direction[] {null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
            for (BakedQuad quad : model.getQuads(null, side, random)) {
                int[] v = quad.getVertices();
                int stride = v.length / 4;
                for (int k = 0; k < 4; k++) {
                    float x = Float.intBitsToFloat(v[k * stride]) - 0.5f;
                    float y = Float.intBitsToFloat(v[k * stride + 1]) - 0.5f;
                    float z = Float.intBitsToFloat(v[k * stride + 2]) - 0.5f;
                    if (flat) {
                        // Rotation de 90° autour de X : y -> z, z -> -y.
                        float ny = -z, nz = y;
                        y = ny;
                        z = nz;
                    }
                    b[0] = Math.min(b[0], x); b[1] = Math.min(b[1], y); b[2] = Math.min(b[2], z);
                    b[3] = Math.max(b[3], x); b[4] = Math.max(b[4], y); b[5] = Math.max(b[5], z);
                    any = true;
                }
            }
        }
        return any ? b : new float[] {-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f};
    }

    /** Multiplie la couleur et la transparence de tout ce qui est dessiné. */
    private record Tinted(VertexConsumer inner, float r, float g, float b, float a) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            inner.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            inner.setColor((int) (red * r), (int) (green * g), (int) (blue * b), (int) (alpha * a));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            inner.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            inner.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            inner.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            inner.setNormal(x, y, z);
            return this;
        }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int packedOverlay, int packedLight,
                              float nx, float ny, float nz) {
            int ca = (int) (((color >>> 24) & 0xFF) * a), cr = (int) (((color >> 16) & 0xFF) * r);
            int cg = (int) (((color >> 8) & 0xFF) * g), cb = (int) ((color & 0xFF) * b);
            inner.addVertex(x, y, z, (ca << 24) | (cr << 16) | (cg << 8) | cb, u, v, packedOverlay, packedLight, nx, ny, nz);
        }
    }
}
