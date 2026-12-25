package fr.pandoramc.agriculture.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.agriculture.FuiteBlockEntity;
import fr.pandoramc.agriculture.Serrage;
import fr.pandoramc.agriculture.TuyauBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Un tuyau qui fuit : son collier avec la vis à resserrer, et la flaque, pixel par pixel : chaque pixel a un seuil (sa distance au centre, avec un bord irrégulier) et se
 * mouille quand la flaque l'atteint. Elle s'arrête au bord du sol et contre les murs.
 */
public class FlaqueRenderer implements BlockEntityRenderer<FuiteBlockEntity> {
    private static final ResourceLocation BLANC = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    /** Demi-largeur de la grille, en pixels : 3 blocs de large au plus. */
    private static final int R = 24, N = 2 * R;
    /** Jusqu'où l'eau tombe, en blocs. */
    private static final int CHUTE = 6;
    private static final int BORD = 0xC0A9DCF2, CLAIR = 0xA86FB9DE, FOND = 0xB04A97C4, REFLET = 0xD0E6F7FF;

    /** Une rangée de pixels de même couleur, de {@code x0} à {@code x1}. */
    private record Rang(int x0, int x1, int z, int couleur, int lumiere) {}

    private record Flaque(int pas, long heure, double sol, List<Rang> rangs) {}

    private final Map<FuiteBlockEntity, Flaque> flaques = new WeakHashMap<>();

    public FlaqueRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(FuiteBlockEntity be, float partiel, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        Level level = be.getLevel();
        if (level == null) return;
        vis(be, level, partiel, ps, buffer, light, overlay);
        // La forme n'est refaite que lorsqu'elle change, ou de temps en temps si le sol a changé.
        int pas = Math.round(be.taille(partiel) * 90);
        if (pas <= 0) return;
        Flaque f = flaques.get(be);
        if (f == null || f.pas != pas || Math.abs(level.getGameTime() - f.heure) > 40) flaques.put(be, f = tracer(be, level, pas));
        if (f.rangs.isEmpty()) return;
        TextureAtlasSprite s = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(BLANC);
        VertexConsumer vc = buffer.getBuffer(Sheets.translucentCullBlockSheet());
        ps.pushPose();
        ps.translate(0.5, f.sol - be.getBlockPos().getY() + 0.012, 0.5);
        ps.scale(1 / 16F, 1, 1 / 16F);
        for (Rang r : f.rangs) {
            point(ps, vc, s, r, r.x0, r.z);
            point(ps, vc, s, r, r.x0, r.z + 1);
            point(ps, vc, s, r, r.x1, r.z + 1);
            point(ps, vc, s, r, r.x1, r.z);
        }
        ps.popPose();
    }

    /** Le collier, sa vis plus ou moins sortie et, pour celui qui la resserre, la clé posée dessus. */
    private static void vis(FuiteBlockEntity be, Level level, float partiel, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof TuyauBlock)) return;
        boolean moi = SerrageClient.sur(be.getBlockPos());
        float cible = be.serre() / 100F;
        be.vue = moi ? SerrageClient.serre() : be.vue < 0 ? cible : be.vue + (cible - be.vue) * Math.min(1, Minecraft.getInstance().getTimer().getRealtimeDeltaTicks() * 0.4F);
        float s = be.vue, lache = (1 - s) * (moi ? 0 : 1), t = level.getGameTime() % 24000 + partiel;
        ps.pushPose();
        repere(ps, level, be.getBlockPos(), state);
        ps.pushPose();
        ps.translate(-0.5F, -0.5F, -0.5F);
        modele(ps, buffer, "tuyau_fuite", light, overlay);
        ps.popPose();
        ps.translate(0, (SerrageClient.BAS + SerrageClient.SORTIE * (1 - s)) / 16F, 0);
        // Desserrée, la vis penche et tremble sous la pression de l'eau.
        ps.mulPose(Axis.ZP.rotationDegrees(lache * (6 + 1.5F * Mth.sin(t * 1.3F))));
        ps.mulPose(Axis.XP.rotationDegrees(lache * 2.5F * Mth.sin(t * 0.9F)));
        ps.mulPose(Axis.YP.rotationDegrees(-s * 360 * Serrage.tours()));
        ps.pushPose();
        ps.translate(-0.5F, -0.5F, -0.5F);
        modele(ps, buffer, "boulon_tige", light, overlay);
        ps.popPose();
        for (int i = 0; i < 3; i++) {
            ps.pushPose();
            ps.mulPose(Axis.YP.rotationDegrees(60 * i));
            ps.scale(1, 1 + 0.004F * i, 1);
            ps.translate(-0.5F, -0.5F, -0.5F);
            modele(ps, buffer, "boulon_tranche", light, overlay);
            ps.popPose();
        }
        if (moi) SerrageClient.cle(ps, buffer, level, light, overlay);
        ps.popPose();
    }

    /** Au milieu du tuyau : x le long du tuyau, y vers la vis. */
    static void repere(PoseStack ps, Level level, BlockPos pos, BlockState state) {
        Vec3 n = TuyauBlock.noeud(state).scale(1 / 16.0);
        Direction[] c = TuyauBlock.collier(level, pos, state);
        Vector3f x = c[0].step(), y = c[1].step();
        ps.translate(n.x, n.y, n.z);
        ps.mulPose(new Quaternionf().setFromNormalized(new Matrix3f(x, y, x.cross(y, new Vector3f()))));
    }

    private static void modele(PoseStack ps, MultiBufferSource buffer, String nom, int light, int overlay) {
        BakedModel m = BacModel.modele(nom);
        if (m != null) Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffer.getBuffer(Sheets.cutoutBlockSheet()), null, m, 1, 1, 1, light, overlay);
    }

    private static void point(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Rang r, int x, int z) {
        vc.addVertex(ps.last(), x, 0, z).setColor(r.couleur).setUv(s.getU(0.5F), s.getV(0.5F)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(r.lumiere).setNormal(ps.last(), 0, 1, 0);
    }

    private static Flaque tracer(FuiteBlockEntity be, Level level, int pas) {
        BlockPos p = be.getBlockPos(), bas = p.below();
        for (int i = 0; i < CHUTE && level.getBlockState(bas).getCollisionShape(level, bas).isEmpty(); i++) bas = bas.below();
        VoxelShape forme = level.getBlockState(bas).getCollisionShape(level, bas);
        List<Rang> l = new ArrayList<>();
        if (forme.isEmpty()) return new Flaque(pas, level.getGameTime(), 0, l);
        double haut = forme.max(Direction.Axis.Y), sol = bas.getY() + haut;
        // Les cases voisines où l'eau peut s'étaler : un sol à la même hauteur, et rien de plein dessus.
        boolean[][] libre = new boolean[5][5];
        int[][] lum = new int[5][5];
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) {
            BlockPos q = bas.offset(x - 2, 0, z - 2), h = q.above();
            VoxelShape v = level.getBlockState(q).getCollisionShape(level, q);
            libre[x][z] = !v.isEmpty() && Math.abs(v.max(Direction.Axis.Y) - haut) < 0.01 && v.max(Direction.Axis.X) - v.min(Direction.Axis.X) > 0.98
                    && v.max(Direction.Axis.Z) - v.min(Direction.Axis.Z) > 0.98 && !level.getBlockState(h).isFaceSturdy(level, h, Direction.DOWN);
            lum[x][z] = LevelRenderer.getLightColor(level, h);
        }
        if (!libre[2][2]) return new Flaque(pas, level.getGameTime(), sol, l);
        float g = pas / 90F * 0.92F;
        long graine = p.asLong();
        boolean[][] eau = new boolean[N][N];
        for (int x = 0; x < N; x++) for (int z = 0; z < N; z++) {
            eau[x][z] = seuil(graine, x, z) < g && libre[caseDe(x)][caseDe(z)];
        }
        for (int z = 0; z < N; z++) {
            int de = 0, couleur = 0;
            for (int x = 0; x <= N; x++) {
                int c = x == N || !eau[x][z] ? 0 : teinte(eau, graine, x, z);
                if (c == couleur && (x == N || x == 0 || caseDe(x) == caseDe(x - 1))) continue;
                if (couleur != 0) l.add(new Rang(de - R, x - R, z - R, couleur, lum[caseDe(x - 1)][caseDe(z)]));
                de = x;
                couleur = c;
            }
        }
        return new Flaque(pas, level.getGameTime(), sol, l);
    }

    /** La case (0 à 4) de ce pixel : la grille est centrée sur le bloc du milieu. */
    private static int caseDe(int pixel) {
        return Math.floorDiv(pixel - R + 8, 16) + 2;
    }

    private static int teinte(boolean[][] eau, long graine, int x, int z) {
        if (x == 0 || z == 0 || x == N - 1 || z == N - 1 || !eau[x - 1][z] || !eau[x + 1][z] || !eau[x][z - 1] || !eau[x][z + 1]) return BORD;
        float b = bruit(graine + 7, x / 5F, z / 2.5F);
        return b > 0.8F ? REFLET : b > 0.52F ? CLAIR : FOND;
    }

    private static float seuil(long graine, int x, int z) {
        float dx = x + 0.5F - R, dz = z + 0.5F - R, d = Mth.sqrt(dx * dx + dz * dz) / R;
        return d * (0.8F + 0.55F * bruit(graine, x / 7F, z / 7F));
    }

    /** Bruit doux entre 0 et 1. */
    private static float bruit(long graine, float x, float z) {
        int i = Mth.floor(x), k = Mth.floor(z);
        float u = x - i, v = z - k;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        return Mth.lerp(v, Mth.lerp(u, hasard(graine, i, k), hasard(graine, i + 1, k)), Mth.lerp(u, hasard(graine, i, k + 1), hasard(graine, i + 1, k + 1)));
    }

    private static float hasard(long graine, int i, int k) {
        return (Mth.murmurHash3Mixer((int) (graine ^ graine >>> 32) + i * 7919 + k * 104729) & 0xFFFF) / 65535F;
    }

    @Override
    public AABB getRenderBoundingBox(FuiteBlockEntity be) {
        BlockPos p = be.getBlockPos();
        return new AABB(p).inflate(1.5, 0, 1.5).expandTowards(0, -CHUTE - 1, 0);
    }
}
