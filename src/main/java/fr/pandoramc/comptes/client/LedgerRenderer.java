package fr.pandoramc.comptes.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.comptes.LedgerBlockEntity;
import fr.pandoramc.comptes.Ledgers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Encre du livre de comptes : l'en-tête et les lignes écrites sur la double page, la dernière ligne qui apparaît au rythme
 * du crayon, et la feuille qui tourne quand la double page est pleine. Texture : textures/block/livre_comptes_encre.png
 * (fabriquée par encre.py, voir son en-tête pour la disposition).
 */
public class LedgerRenderer implements BlockEntityRenderer<LedgerBlockEntity> {
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/block/livre_comptes_encre.png");
    private static final float T = 256F, COL = 78F, HEAD_H = 19F, LINE_PX = 7F, PAGE_Y = 112F;
    /** L'encre est posée juste au-dessus du papier (pixels du modèle). */
    private static final float LIFT = 0.012F;

    public LedgerRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(LedgerBlockEntity ledger, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (ledger.getLevel() == null) return;
        float now = ledger.getLevel().getGameTime() + partialTick;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(TEX));
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-Ledgers.yRot(ledger.getBlockState())));
        pose.translate(-0.5, 0, -0.5);
        pose.scale(1 / 16F, 1 / 16F, 1 / 16F);

        float flip = (now - ledger.flipStart()) / Ledgers.FLIP;
        if (flip >= 0 && flip < 1) {
            // La page tourne : la page de gauche est encore pleine, la nouvelle page de droite est vierge.
            page(pose, vc, 0, Ledgers.LINES, Ledgers.W, light, overlay);
            sheet(pose, vc, flip, light, overlay);
        } else {
            int lines = Math.min(ledger.lines(), 2 * Ledgers.LINES);
            float prog = Mth.clamp((now - ledger.writeStart()) / Ledgers.WRITE, 0F, 1F);
            float last = prog >= 1 ? Ledgers.W : 0.1F + prog * 4.7F;
            for (int p = 0; p < 2; p++) {
                int n = Mth.clamp(lines - p * Ledgers.LINES, 0, Ledgers.LINES);
                boolean writing = lines > p * Ledgers.LINES && lines <= (p + 1) * Ledgers.LINES;
                page(pose, vc, p, n, writing ? last : Ledgers.W, light, overlay);
            }
        }
        pose.popPose();
    }

    /** En-tête + n lignes de la page p ; la dernière s'arrête à u = lastU. */
    private static void page(PoseStack pose, VertexConsumer vc, int p, int n, float lastU, int light, int overlay) {
        if (n <= 0) return;
        strip(pose, vc, p, 0, Ledgers.LINE0, 0, HEAD_H, Ledgers.W, light, overlay);
        for (int i = 0; i < n; i++) {
            float v0 = Ledgers.LINE0 + i * Ledgers.LINE_H;
            strip(pose, vc, p, v0, v0 + Ledgers.LINE_H, HEAD_H + i * LINE_PX, HEAD_H + (i + 1) * LINE_PX,
                    i == n - 1 ? lastU : Ledgers.W, light, overlay);
        }
    }

    /** Une bande de la page (v0..v1) posée sur les marches de la page bombée, texture ay0..ay1 de la colonne p. */
    private static void strip(PoseStack pose, VertexConsumer vc, int p, float v0, float v1, float ay0, float ay1, float uMax,
                              int light, int overlay) {
        float x0 = p * COL;
        for (int s = 0; s < Ledgers.STEP_D.length; s++) {
            float d0 = Ledgers.STEP_D[s], d1 = s + 1 < Ledgers.STEP_D.length ? Ledgers.STEP_D[s + 1] : Ledgers.W;
            float ua = p == 0 ? Ledgers.W - d1 : d0, ub = p == 0 ? Ledgers.W - d0 : d1;
            ub = Math.min(ub, uMax);
            if (ub <= ua) continue;
            float y = Ledgers.STEP_Y[s] + LIFT;
            float xa = Ledgers.pageX(p, ua), xb = Ledgers.pageX(p, ub), za = Ledgers.Z1 - v0, zb = Ledgers.Z1 - v1;
            float tua = (x0 + ua * 16) / T, tub = (x0 + ub * 16) / T, tva = ay0 / T, tvb = ay1 / T;
            quad(pose, vc, xa, y, za, tua, tva, xb, y, za, tub, tva, xb, y, zb, tub, tvb, xa, y, zb, tua, tvb, light, overlay);
        }
    }

    /** La feuille qui tourne autour du pli : recto = page de droite pleine, verso = nouvelle page de gauche vierge. */
    private static void sheet(PoseStack pose, VertexConsumer vc, float k, int light, int overlay) {
        float a = k * k * (3 - 2 * k) * 180F;
        pose.pushPose();
        pose.translate(Ledgers.GX, 1F, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(-a));
        pose.translate(-Ledgers.GX, -1F, 0);
        float xa = Ledgers.GX - 0.15F, xb = xa - Ledgers.W, za = Ledgers.Z1, zb = Ledgers.Z1 - Ledgers.H;
        float top = 1F + LIFT, bottom = 1F - 0.04F;
        // recto : colonne de droite (x 78), u = 0 au pli
        quad(pose, vc, xa, top, za, COL / T, PAGE_Y / T, xb, top, za, (COL + Ledgers.W * 16) / T, PAGE_Y / T,
                xb, top, zb, (COL + Ledgers.W * 16) / T, (PAGE_Y + 112) / T, xa, top, zb, COL / T, (PAGE_Y + 112) / T, light, overlay);
        // verso : page de gauche vierge (colonne x 0), u = W au pli une fois la feuille retournée
        quad(pose, vc, xa, bottom, za, Ledgers.W * 16 / T, PAGE_Y / T, xb, bottom, za, 0, PAGE_Y / T,
                xb, bottom, zb, 0, (PAGE_Y + 112) / T, xa, bottom, zb, Ledgers.W * 16 / T, (PAGE_Y + 112) / T, light, overlay);
        pose.popPose();
    }

    private static void quad(PoseStack pose, VertexConsumer vc,
                             float x1, float y1, float z1, float u1, float v1, float x2, float y2, float z2, float u2, float v2,
                             float x3, float y3, float z3, float u3, float v3, float x4, float y4, float z4, float u4, float v4,
                             int light, int overlay) {
        PoseStack.Pose last = pose.last();
        vc.addVertex(last, x1, y1, z1).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(overlay).setLight(light).setNormal(last, 0, 1, 0);
        vc.addVertex(last, x2, y2, z2).setColor(255, 255, 255, 255).setUv(u2, v2).setOverlay(overlay).setLight(light).setNormal(last, 0, 1, 0);
        vc.addVertex(last, x3, y3, z3).setColor(255, 255, 255, 255).setUv(u3, v3).setOverlay(overlay).setLight(light).setNormal(last, 0, 1, 0);
        vc.addVertex(last, x4, y4, z4).setColor(255, 255, 255, 255).setUv(u4, v4).setOverlay(overlay).setLight(light).setNormal(last, 0, 1, 0);
    }
}
