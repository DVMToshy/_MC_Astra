package fr.pandoramc.trappe.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix3f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.trappe.TrappeBlock;
import fr.pandoramc.trappe.TrappeBlockEntity;
import fr.pandoramc.trappe.Trappes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ModelEvent;

/**
 * La trappe : son cadre, son couvercle, ses volants, ses verrous et ses vérins, puis la couche de sol qui la cache. Cette couche
 * a la texture des blocs qu'elle a remplacés ; elle a des trous d'où dépasse le fer, et se lève avec le couvercle.
 */
public class TrappeRenderer implements BlockEntityRenderer<TrappeBlockEntity> {
    private static final Direction[] FACES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    private static final String[] PIECES = {"cadre", "couvercle", "volant", "verrou_o", "verrou_e", "verin_corps", "verin_tige"};
    /** Charnière du couvercle, et milieu du volant, en pixels du modèle. */
    private static final float CH_Y = 15, CH_Z = 2.5F, VO_X = 16, VO_Z = 19, VERROU = 1.75F;
    /** Vérins : pied (y, z) sur le cadre, attache (y, z) sous le couvercle fermé. */
    private static final float PIED_Y = 4.5F, PIED_Z = 8, ATT_Y = 12.5F, ATT_Z = 17, TIGE = 17.5F - PIED_Y;

    /** Un morceau de sol, en pixels du modèle. */
    private record Plaque(float x0, float y0, float z0, float x1, float y1, float z1) {
        int partie() {
            return (x0 + x1 > 32 ? 1 : 0) + (z0 + z1 > 32 ? 2 : 0);
        }
    }

    /** Le sol resté sur le cadre, et celui qui est sur le couvercle. */
    private static final List<Plaque> SUR_CADRE = new ArrayList<>(), SUR_COUVERCLE = new ArrayList<>();
    /** Touffes d'herbe : x, z, hauteur, angle. */
    private static final float[][] TOUFFES = {{6, 7.5F, .5F, 20}, {25.5F, 6, .6F, 70}, {4.5F, 23, .6F, 50}, {27, 24, .5F, 10}, {17, 4.5F, .45F, 35}, {8.5F, 29, .5F, 80}, {22, 28.5F, .4F, 0},
            {1, 12, .6F, 30}, {31, 17, .55F, 60}, {13, 31, .6F, 15}, {24, 1, .6F, 45}};

    static {
        boolean[][] couvert = new boolean[32][32];
        for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
            double r = Math.hypot(x + .5 - VO_X, z + .5 - VO_Z);
            boolean cadre = cadre(x, z);
            // Il en manque autour du volant ; ailleurs, le sol a presque tout repris.
            double seuil = cadre ? 0.24 : 0.36 + Math.max(0, 1 - Math.max(0, r - 5.5) / 4) * 0.4;
            couvert[x][z] = r > 5 && bruit(x / 4.2, z / 4.2, 3) * 0.65 + bruit(x / 1.6, z / 1.6, 7) * 0.35 > seuil;
        }
        boolean[][] fait = new boolean[32][32];
        for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) {
            if (!couvert[x][z] || fait[x][z]) continue;
            int x1 = x + 1, z1 = z + 1;
            while (x1 < 32 && x1 % 16 != 0 && couvert[x1][z] && !fait[x1][z] && cadre(x1, z) == cadre(x, z)) x1++;
            suite:
            while (z1 < 32 && z1 % 16 != 0) {
                for (int i = x; i < x1; i++) if (!couvert[i][z1] || fait[i][z1] || cadre(i, z1) != cadre(x, z)) break suite;
                z1++;
            }
            for (int i = x; i < x1; i++) for (int j = z; j < z1; j++) fait[i][j] = true;
            (cadre(x, z) ? SUR_CADRE : SUR_COUVERCLE).add(new Plaque(x, 15.4F, z, x1, 16, z1));
        }
        // Petites mottes, un peu plus hautes que le sol.
        RandomSource r = RandomSource.create(12);
        for (int i = 0; i < 46; i++) {
            int l = 1 + r.nextInt(3), p = 1 + r.nextInt(2), x = r.nextInt(33 - l), z = r.nextInt(33 - p);
            if (x / 16 != (x + l - 1) / 16 || z / 16 != (z + p - 1) / 16 || cadre(x, z) != cadre(x + l - 1, z + p - 1)) continue;
            if (Math.hypot(x + l / 2F - VO_X, z + p / 2F - VO_Z) < 7.5 || !couvert[x][z]) continue;
            (cadre(x, z) ? SUR_CADRE : SUR_COUVERCLE).add(new Plaque(x + .1F, 15.9F, z + .1F, x + l - .1F, 16.25F + r.nextFloat() * 0.6F, z + p - .1F));
        }
    }

    private static boolean cadre(int x, int z) {
        return x < 2 || x >= 30 || z < 2 || z >= 30;
    }

    private static double bruit(double x, double z, int k) {
        int a = Mth.floor(x), b = Mth.floor(z);
        double u = Mth.smoothstep(x - a), v = Mth.smoothstep(z - b);
        return Mth.lerp2(u, v, hasard(a, b, k), hasard(a + 1, b, k), hasard(a, b + 1, k), hasard(a + 1, b + 1, k));
    }

    private static double hasard(int a, int b, int k) {
        int h = a * 374761393 + b * 668265263 + k * 1274126177;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535.0;
    }

    private final RandomSource random = RandomSource.create();

    public TrappeRenderer(BlockEntityRendererProvider.Context context) {}

    private static ModelResourceLocation modele(String id, String piece) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "block/mobile/" + id + "_" + piece));
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        for (String id : Trappes.ids()) for (String p : PIECES) event.register(modele(id, p));
    }

    /** Le dessin en cours. */
    private final class Dessin {
        final PoseStack pose;
        final VertexConsumer consumer;
        final Level level;
        final String id;
        final int overlay, haut, bas;
        /** La lumière du dessous n'entre plus par le dessus. */
        final boolean fermee;

        Dessin(PoseStack pose, VertexConsumer consumer, TrappeBlockEntity be, int overlay, boolean fermee) {
            this.pose = pose;
            this.consumer = consumer;
            this.overlay = overlay;
            this.fermee = fermee;
            level = be.getLevel();
            id = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getPath();
            Direction f = be.getBlockState().getValue(TrappeBlock.FACING);
            int h = 0, b = 0;
            for (int q = 0; q < 4; q++) {
                BlockPos p = be.getBlockPos().relative(f.getClockWise(), q & 1).relative(f.getOpposite(), q >> 1);
                h = max(h, LevelRenderer.getLightColor(level, p.above()));
                b = max(b, LevelRenderer.getLightColor(level, p.below()));
                if (!fermee) b = max(b, LevelRenderer.getLightColor(level, p));
            }
            haut = h;
            bas = b;
        }

        private static int max(int a, int b) {
            return LightTexture.pack(Math.max(LightTexture.block(a), LightTexture.block(b)), Math.max(LightTexture.sky(a), LightTexture.sky(b)));
        }

        float ombre(Vector3f n) {
            // Même ombrage que les blocs, fondu pendant que la pièce tourne.
            return n.x * n.x * level.getShade(Direction.EAST, true) + n.z * n.z * level.getShade(Direction.NORTH, true)
                    + n.y * n.y * level.getShade(n.y > 0 ? Direction.UP : Direction.DOWN, true);
        }

        /** Normale d'une face dans le monde : la pose contient aussi la vue de la caméra. */
        Vector3f normale(Direction d) {
            return new Matrix3f(monde).mul(new Matrix3f(pose.last().normal())).transform(new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ())).normalize();
        }

        Matrix3f monde = new Matrix3f();

        void piece(String nom, boolean dessus) {
            BakedModel model = Minecraft.getInstance().getModelManager().getModel(modele(id, nom));
            float[] ombres = new float[6];
            for (Direction d : Direction.values()) ombres[d.ordinal()] = ombre(normale(d));
            for (Direction face : FACES) {
                random.setSeed(42L);
                for (BakedQuad quad : model.getQuads(null, face, random)) {
                    float o = ombres[quad.getDirection().ordinal()];
                    boolean clair = !fermee || dessus && quad.getDirection() != Direction.DOWN;
                    consumer.putBulkData(pose.last(), quad, o, o, o, 1F, clair ? haut : bas, overlay);
                }
            }
        }

        void sol(TrappeBlockEntity be, List<Plaque> plaques, boolean couvercle) {
            Minecraft mc = Minecraft.getInstance();
            Direction f = be.getBlockState().getValue(TrappeBlock.FACING);
            TextureAtlasSprite[] images = new TextureAtlasSprite[4];
            int[] teintes = new int[4];
            for (int q = 0; q < 4; q++) {
                BlockState s = be.sol(q);
                BakedModel m = mc.getBlockRenderer().getBlockModel(s);
                random.setSeed(42L);
                List<BakedQuad> l = m.getQuads(s, Direction.UP, random);
                BlockPos p = be.getBlockPos().relative(f.getClockWise(), q & 1).relative(f.getOpposite(), q >> 1);
                images[q] = l.isEmpty() ? m.getParticleIcon() : l.get(0).getSprite();
                teintes[q] = !l.isEmpty() && l.get(0).isTinted() ? mc.getBlockColors().getColor(s, level, p, l.get(0).getTintIndex()) : -1;
            }
            Vector3f[] n = new Vector3f[6];
            float[] o = new float[6];
            for (Direction d : Direction.values()) o[d.ordinal()] = ombre(n[d.ordinal()] = normale(d));
            for (Plaque p : plaques) {
                TextureAtlasSprite t = images[p.partie()];
                int c = teintes[p.partie()];
                face(f, t, c, o[Direction.UP.ordinal()], Direction.UP, p.x0, p.y1, p.z0, p.x0, p.y1, p.z1, p.x1, p.y1, p.z1, p.x1, p.y1, p.z0);
                face(f, t, c, o[Direction.NORTH.ordinal()], Direction.NORTH, p.x1, p.y1, p.z0, p.x1, p.y0, p.z0, p.x0, p.y0, p.z0, p.x0, p.y1, p.z0);
                face(f, t, c, o[Direction.SOUTH.ordinal()], Direction.SOUTH, p.x0, p.y1, p.z1, p.x0, p.y0, p.z1, p.x1, p.y0, p.z1, p.x1, p.y1, p.z1);
                face(f, t, c, o[Direction.WEST.ordinal()], Direction.WEST, p.x0, p.y1, p.z0, p.x0, p.y0, p.z0, p.x0, p.y0, p.z1, p.x0, p.y1, p.z1);
                face(f, t, c, o[Direction.EAST.ordinal()], Direction.EAST, p.x1, p.y1, p.z1, p.x1, p.y0, p.z1, p.x1, p.y0, p.z0, p.x1, p.y1, p.z0);
            }
            BlockState herbe = Blocks.SHORT_GRASS.defaultBlockState();
            for (float[] h : TOUFFES) {
                int q = (h[0] > 16 ? 1 : 0) + (h[1] > 16 ? 2 : 0);
                if (cadre((int) h[0], (int) h[1]) == couvercle || !(be.sol(q).getBlock() instanceof GrassBlock)) continue;
                pose.pushPose();
                pose.translate(h[0] / 16, 15.9F / 16, h[1] / 16);
                pose.mulPose(Axis.YP.rotationDegrees(h[3]));
                pose.scale(h[2], h[2], h[2]);
                pose.translate(-0.5F, 0, -0.5F);
                random.setSeed(42L);
                for (BakedQuad quad : mc.getBlockRenderer().getBlockModel(herbe).getQuads(herbe, null, random)) {
                    int c = quad.isTinted() ? mc.getBlockColors().getColor(herbe, level, be.getBlockPos(), quad.getTintIndex()) : -1;
                    consumer.putBulkData(pose.last(), quad, (c >> 16 & 255) / 255F, (c >> 8 & 255) / 255F, (c & 255) / 255F, 1F, haut, overlay);
                }
                pose.popPose();
            }
        }

        private void face(Direction f, TextureAtlasSprite t, int c, float o, Direction d, float... p) {
            int r = (int) ((c >> 16 & 255) * o), g = (int) ((c >> 8 & 255) * o), b = (int) ((c & 255) * o);
            // Le milieu de la plaque dit dans quel bloc on est : la texture suit celle du sol voisin.
            double[] m = TrappeBlock.tourne(f, (p[0] + p[6]) / 2, (p[2] + p[8]) / 2);
            int bx = Mth.floor(m[0]), bz = Mth.floor(m[1]);
            for (int i = 0; i < 12; i += 3) {
                double[] w = TrappeBlock.tourne(f, p[i], p[i + 2]);
                float u = Mth.clamp((float) w[0] - bx, 0, 1), v = Mth.clamp((float) w[1] - bz, 0, 1);
                // Sur les côtés, un peu de texture vers l'intérieur.
                if (d != Direction.UP && p[i + 1] < 15.95F) {
                    if (d.getAxis() == Direction.Axis.X == (f.getAxis() == Direction.Axis.Z)) u += u > 0.5F ? -0.04F : 0.04F;
                    else v += v > 0.5F ? -0.04F : 0.04F;
                }
                consumer.addVertex(pose.last(), p[i] / 16, p[i + 1] / 16, p[i + 2] / 16).setColor(r, g, b, 255).setUv(t.getU(u), t.getV(v))
                        .setOverlay(overlay).setLight(haut).setNormal(pose.last(), d.getStepX(), d.getStepY(), d.getStepZ());
            }
        }
    }

    @Override
    public void render(TrappeBlockEntity be, float partiel, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (be.getLevel() == null) return;
        float o = be.ouverture(partiel), angle = -88 * o;
        Dessin d = new Dessin(pose, buffers.getBuffer(RenderType.cutout()), be, overlay, o < 0.02F);
        d.monde.set(pose.last().normal()).invert();
        pose.pushPose();
        pose.translate(0.5F, 0, 0.5F);
        pose.mulPose(Axis.YP.rotationDegrees(-90F * ((be.getBlockState().getValue(TrappeBlock.FACING).get2DDataValue() + 2) % 4)));
        pose.translate(-0.5F, 0, -0.5F);
        d.piece("cadre", false);
        d.sol(be, SUR_CADRE, false);
        verins(d, angle);

        pose.pushPose();
        pose.translate(0, CH_Y / 16, CH_Z / 16);
        pose.mulPose(Axis.XP.rotationDegrees(angle));
        pose.translate(0, -CH_Y / 16, -CH_Z / 16);
        d.piece("couvercle", true);
        d.sol(be, SUR_COUVERCLE, true);
        float v = be.verrous(partiel) * VERROU / 16;
        pose.pushPose();
        pose.translate(v, 0, 0);
        d.piece("verrou_o", false);
        pose.translate(-2 * v, 0, 0);
        d.piece("verrou_e", false);
        pose.popPose();
        pose.pushPose();
        pose.translate(VO_X / 16, 0, VO_Z / 16);
        pose.mulPose(Axis.YP.rotationDegrees(be.volant(partiel)));
        pose.translate(-VO_X / 16, 0, -VO_Z / 16);
        d.piece("volant", true);
        pose.popPose();
        pose.popPose();
        pose.popPose();
    }

    /** Deux vérins, du cadre au couvercle : ils visent leur attache et leur tige sort. */
    private static void verins(Dessin d, float angle) {
        float a = angle * Mth.DEG_TO_RAD, y = ATT_Y - CH_Y, z = ATT_Z - CH_Z;
        float by = CH_Y + y * Mth.cos(a) - z * Mth.sin(a), bz = CH_Z + y * Mth.sin(a) + z * Mth.cos(a);
        float dy = by - PIED_Y, dz = bz - PIED_Z, sort = Mth.sqrt(dy * dy + dz * dz) - TIGE;
        for (int i = 0; i < 2; i++) {
            d.pose.pushPose();
            if (i == 1) d.pose.translate(24.5F / 16 - 0.5F / 16, 0, 0);
            d.pose.translate(0, PIED_Y / 16, PIED_Z / 16);
            d.pose.mulPose(Axis.XP.rotation((float) Mth.atan2(dz, dy)));
            d.pose.translate(0, -PIED_Y / 16, -PIED_Z / 16);
            d.piece("verin_corps", false);
            d.pose.translate(0, sort / 16, 0);
            d.piece("verin_tige", false);
            d.pose.popPose();
        }
    }

    @Override
    public AABB getRenderBoundingBox(TrappeBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(1, 0, 1).expandTowards(0, 2, 0);
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
