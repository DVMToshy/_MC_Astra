package fr.pandoramc.eau.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.agriculture.client.BacModel;
import fr.pandoramc.agriculture.client.TuyauxRenderer;
import fr.pandoramc.eau.EauBlock;
import fr.pandoramc.eau.EauBlockEntity;
import fr.pandoramc.eau.Machine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;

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
        // La lumière du bloc du dessus : l'intérieur et le toit ne sont pas dans l'ombre de la cuve.
        int haut = Math.max(light, LevelRenderer.getLightColor(be.getLevel(), be.getBlockPos().above(2)));
        float ouvert = m.cuve() ? be.ouverture(partialTick) : 1;
        if (ouvert > 0) dessus(ps, buffer, m.dessus(), be.brute() / plein, haut);
        for (Machine.Piece p : m.pieces()) piece(ps, buffer, p, p.angle() == 0 ? tour(be, partialTick) : p.angle() * ouvert, haut, overlay);
        ps.popPose();
    }

    /** La roue tourne quand la machine marche. */
    private static float tour(EauBlockEntity be, float partialTick) {
        return be.etat() == EauBlockEntity.Etat.MARCHE ? (be.getLevel().getGameTime() % 120 + partialTick) * 3 : 0;
    }

    private static void piece(PoseStack ps, MultiBufferSource buffer, Machine.Piece p, float angle, int light, int overlay) {
        BakedModel modele = BacModel.modele(p.modele());
        if (modele == null) return;
        ps.pushPose();
        ps.translate(p.x(), p.y(), p.z());
        ps.mulPose((p.axe() == Direction.Axis.X ? Axis.XP : Axis.ZP).rotationDegrees(angle));
        ps.translate(-p.x(), -p.y(), -p.z());
        ps.scale(16, 16, 16);
        Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffer.getBuffer(Sheets.cutoutBlockSheet()), null, modele, 1, 1, 1, light, overlay, ModelData.EMPTY, null);
        ps.popPose();
    }

    /** La surface de l'eau, vue d'en haut. */
    private static void dessus(PoseStack ps, MultiBufferSource buffer, Machine.Zone z, float niveau, int light) {
        if (z == null || niveau <= 0.002F) return;
        float y = (float) (z.y0() + (z.y1() - z.y0()) * Math.min(1, niveau));
        TextureAtlasSprite s = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(EAU);
        VertexConsumer vc = buffer.getBuffer(Sheets.translucentCullBlockSheet());
        if (z.r() > 0) {
            // Un octogone en trois bandes.
            double r = z.r(), w = r * Math.tan(Math.PI / 8), x = z.x0(), c = z.z0();
            nappe(ps, vc, s, y, light, x - w, c - r, x + w, c - r, x + r, c - w, x - r, c - w);
            nappe(ps, vc, s, y, light, x - r, c - w, x + r, c - w, x + r, c + w, x - r, c + w);
            nappe(ps, vc, s, y, light, x - r, c + w, x + r, c + w, x + w, c + r, x - w, c + r);
            return;
        }
        // Une nappe par bloc de large : la texture ne s'étire pas.
        for (double x = z.x0(); x < z.x1() - 0.01; ) {
            double b = Math.min(z.x1(), Math.floor(x / 16) * 16 + 16);
            nappe(ps, vc, s, y, light, x, z.z0(), b, z.z0(), b, z.z1(), x, z.z1());
            x = b;
        }
    }

    /** Quatre coins (x, z), dans le sens des x puis des z. */
    private static void nappe(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, float y, int light, double... p) {
        double x0 = Math.floor((Math.min(p[0], p[6]) + 0.01) / 16) * 16;
        for (int i = 6; i >= 0; i -= 2) {
            vc.addVertex(ps.last(), (float) p[i], y, (float) p[i + 1]).setColor(BRUTE).setUv(s.getU((float) (p[i] - x0) / 16), s.getV((float) p[i + 1] / 16))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(ps.last(), 0, 1, 0);
        }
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

    /** Le toit d'une cuve se voit de loin, comme la cuve. */
    @Override
    public int getViewDistance() {
        return 160;
    }
}
