package fr.pandoramc.eau.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.agriculture.client.TuyauxRenderer;
import fr.pandoramc.eau.EauBlock;
import fr.pandoramc.eau.EauBlockEntity;
import fr.pandoramc.eau.Machine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;

/** Le niveau d'eau, peint sur les parois transparentes de la cuve, et l'arrivée des tuyaux. */
public class EauRenderer implements BlockEntityRenderer<EauBlockEntity> {
    private static final ResourceLocation EAU = ResourceLocation.withDefaultNamespace("block/water_still");
    private static final int BRUTE = 0xD88E9A58, POTABLE = 0xD050B4F0;
    /** L'eau est peinte juste devant la paroi, en pixels. */
    private static final double DEVANT = 0.1;

    private final TuyauxRenderer.Raccords raccords = new TuyauxRenderer.Raccords();

    public EauRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(EauBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffer, int light, int overlay) {
        if (be.getLevel() == null) return;
        Machine m = be.machine();
        raccords.dessiner(be, m.prise(), ps, buffer);
        float plein = Math.max(1, be.capacite());
        ps.pushPose();
        ps.translate(0.5, 0, 0.5);
        ps.mulPose(Axis.YP.rotationDegrees(180 - be.getBlockState().getValue(EauBlock.FACING).toYRot()));
        ps.translate(-0.5, 0, -0.5);
        ps.scale(1 / 16F, 1 / 16F, 1 / 16F);
        zone(ps, buffer, m.brute(), be.brute() / plein, BRUTE, light);
        zone(ps, buffer, m.potable(), be.potable() / plein, POTABLE, light);
        ps.popPose();
    }

    private static void zone(PoseStack ps, MultiBufferSource buffer, Machine.Zone z, float niveau, int couleur, int light) {
        if (z == null || niveau <= 0.005F) return;
        double y0 = z.y0(), y1 = y0 + (z.y1() - y0) * Math.min(1, niveau);
        // Le tour de la cuve, dans le sens où chaque paroi se voit de l'extérieur.
        List<double[]> tour = new ArrayList<>();
        if (z.r() > 0) {
            double r = (z.r() + DEVANT) / Math.cos(Math.PI / 8);
            for (int i = 0; i < 8; i++) tour.add(new double[] {z.x0() + r * Math.cos(Math.PI / 8 + i * Math.PI / 4), z.z0() + r * Math.sin(Math.PI / 8 + i * Math.PI / 4)});
        } else {
            double a = z.x0() - DEVANT, b = z.z0() - DEVANT, c = z.x1() + DEVANT, d = z.z1() + DEVANT;
            tour.addAll(List.of(new double[] {a, b}, new double[] {c, b}, new double[] {c, d}, new double[] {a, d}));
        }
        TextureAtlasSprite s = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(EAU);
        VertexConsumer vc = buffer.getBuffer(Sheets.translucentCullBlockSheet());
        for (int i = 0; i < tour.size(); i++) {
            double[] p = tour.get(i), q = tour.get((i + 1) % tour.size());
            double l = Math.hypot(q[0] - p[0], q[1] - p[1]);
            float nx = (float) ((q[1] - p[1]) / l), nz = (float) ((p[0] - q[0]) / l), u = (float) Math.min(1, l / 16), v = (float) Math.min(1, (y1 - y0) / 16);
            point(ps, vc, s, p, y0, 0, v, nx, nz, couleur, light);
            point(ps, vc, s, p, y1, 0, 0, nx, nz, couleur, light);
            point(ps, vc, s, q, y1, u, 0, nx, nz, couleur, light);
            point(ps, vc, s, q, y0, u, v, nx, nz, couleur, light);
        }
    }

    private static void point(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, double[] p, double y, float u, float v, float nx, float nz, int couleur, int light) {
        vc.addVertex(ps.last(), (float) p[0], (float) y, (float) p[1]).setColor(couleur).setUv(s.getU(u), s.getV(v)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(ps.last(), nx, 0, nz);
    }

    @Override
    public AABB getRenderBoundingBox(EauBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(2);
    }
}
