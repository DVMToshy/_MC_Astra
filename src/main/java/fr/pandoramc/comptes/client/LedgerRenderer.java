package fr.pandoramc.comptes.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.comptes.LedgerBlockEntity;
import fr.pandoramc.comptes.Ledgers;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Ce qui est écrit dans le livre de comptes : une ligne par vente (jour, libellé, montant), la dernière qui apparaît au
 * rythme du crayon, et la feuille qui tourne quand la double page est pleine. Texture de la feuille :
 * textures/block/livre_comptes_encre.png (deux pages vierges, fabriquée par encre.py : x 0 = page de gauche, x 78 = page de droite).
 */
public class LedgerRenderer implements BlockEntityRenderer<LedgerBlockEntity> {
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/block/livre_comptes_encre.png");
    private static final float T = 256F, COL = 78F, PAGE_H = 112F;
    /** Taille du texte : un pixel de la police = S pixel du modèle. */
    private static final float S = 0.035F;
    private static final int INK = 0xFF26304A;
    private final Font font;

    public LedgerRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
    }

    @Override
    public void render(LedgerBlockEntity ledger, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (ledger.getLevel() == null) return;
        float now = ledger.getLevel().getGameTime() + partialTick;
        pose.pushPose();
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-Ledgers.yRot(ledger.getBlockState())));
        pose.translate(-0.5, 0, -0.5);
        pose.scale(1 / 16F, 1 / 16F, 1 / 16F);

        float flip = (now - ledger.flipStart()) / Ledgers.FLIP;
        if (flip >= 0 && flip < 1) {
            // La page tourne : la page de gauche d'avant est encore écrite, la nouvelle page de droite est vierge.
            List<Ledgers.Entry> before = ledger.previous();
            page(pose, buffers, before, 0, before.size(), 1F, light, 0F);
            sheet(pose, buffers, flip, before, light, overlay);
        } else {
            List<Ledgers.Entry> entries = ledger.entries();
            float prog = Mth.clamp((now - ledger.writeStart()) / Ledgers.WRITE, 0F, 1F);
            for (int p = 0; p < 2; p++) page(pose, buffers, entries, p, entries.size(), prog, light, 0F);
        }
        pose.popPose();
    }

    /**
     * Lignes de la page p (entrées n° p*12 à p*12+11) parmi les n premières ; la dernière (n-1) est écrite à {@code prog}.
     * @param lift hauteur imposée (feuille qui tourne), 0 = suivre la page bombée
     */
    private void page(PoseStack pose, MultiBufferSource buffers, List<Ledgers.Entry> entries, int p, int n, float prog, int light, float lift) {
        int first = p * Ledgers.LINES, last = Math.min(n, Math.min(entries.size(), first + Ledgers.LINES));
        if (last <= first) return;
        text(pose, buffers, p, p == 0 ? "Comptes" : "suite", 0.3F, 0.4F, false, light, lift, 1F);
        for (int k = first; k < last; k++) {
            Ledgers.Entry e = entries.get(k);
            float v = Ledgers.LINE0 + (k - first) * Ledgers.LINE_H + 0.1F;
            String date = e.date();
            // Noms longs : écrits plus petit pour tenir dans leur colonne, puis coupés (on lit tout en grand au clic droit).
            float roomA = Ledgers.COL_RECU - 0.98F, roomB = Ledgers.W - Ledgers.COL_RECU - 0.15F;
            float fitA = Mth.clamp(roomA / (font.width(e.text()) * S), 0.5F, 1F);
            float fitB = Mth.clamp(roomB / (font.width(e.received()) * S), 0.5F, 1F);
            String label = font.plainSubstrByWidth(e.text(), (int) (roomA / (S * fitA)));
            String got = font.plainSubstrByWidth(e.received(), (int) (roomB / (S * fitB)));
            if (k == n - 1 && prog < 1) {
                // La ligne en cours : les lettres apparaissent dans l'ordre, au rythme du crayon.
                int shown = (int) (prog * (date.length() + label.length() + got.length()));
                date = date.substring(0, Math.min(date.length(), shown));
                shown -= date.length();
                label = label.substring(0, Mth.clamp(shown, 0, label.length()));
                shown -= label.length();
                got = got.substring(0, Mth.clamp(shown, 0, got.length()));
            }
            float fitD = Mth.clamp((Ledgers.COL_DATE - 0.1F) / (Math.max(1, font.width(e.date())) * S), 0.5F, 1F);
            text(pose, buffers, p, date, 0.06F, v + (1 - fitD) * 0.12F, false, light, lift, fitD);
            text(pose, buffers, p, label, 0.9F, v + (1 - fitA) * 0.12F, false, light, lift, fitA);
            text(pose, buffers, p, got, Ledgers.COL_RECU + 0.08F, v + (1 - fitB) * 0.12F, false, light, lift, fitB);
        }
    }

    /** Texte posé à plat sur la page p, son coin haut-gauche en (u, v) (ou aligné à droite sur u), lisible depuis l'avant du livre. */
    private void text(PoseStack pose, MultiBufferSource buffers, int p, String s, float u, float v, boolean right, int light, float lift, float k) {
        if (s.isEmpty()) return;
        float w = font.width(s) * S * k, u0 = right ? u - w : u, u1 = u0 + w;
        // Hauteur : la plus haute marche de la page bombée sous le texte, un peu au-dessus du papier.
        float y = lift;
        if (y <= 0) {
            for (float uu = u0; uu <= u1 + 0.01F; uu += 0.2F) {
                y = Math.max(y, Ledgers.topAt(p == 0 ? Ledgers.W - Math.min(uu, u1) : Math.min(uu, u1)));
            }
            y += 0.02F;
        }
        pose.pushPose();
        pose.translate(Ledgers.pageX(p, u0), y, Ledgers.Z1 - v);
        // Le texte court vers la droite du lecteur (-x) et descend vers lui (-z), face vers le haut.
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.scale(-S * k, S * k, S * k);
        font.drawInBatch(s, 0, 0, INK, false, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, light);
        pose.popPose();
    }

    /** La feuille qui tourne autour du pli : recto = page de droite d'avant (écrite), verso = nouvelle page de gauche vierge. */
    private void sheet(PoseStack pose, MultiBufferSource buffers, float k, List<Ledgers.Entry> before, int light, int overlay) {
        float a = k * k * (3 - 2 * k) * 180F;
        pose.pushPose();
        pose.translate(Ledgers.GX, 1F, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(-a));
        pose.translate(-Ledgers.GX, -1F, 0);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(TEX));
        float xa = Ledgers.GX - 0.15F, xb = xa - Ledgers.W, za = Ledgers.Z1, zb = Ledgers.Z1 - Ledgers.H;
        float top = 1.012F, bottom = 0.96F, uw = Ledgers.W * 16;
        // recto : page de droite vierge (colonne x 78), u = 0 au pli
        quad(pose, vc, xa, top, za, COL / T, 0, xb, top, za, (COL + uw) / T, 0,
                xb, top, zb, (COL + uw) / T, PAGE_H / T, xa, top, zb, COL / T, PAGE_H / T, light, overlay);
        // verso : page de gauche vierge (colonne x 0), u = W au pli une fois la feuille retournée
        quad(pose, vc, xa, bottom, za, uw / T, 0, xb, bottom, za, 0, 0,
                xb, bottom, zb, 0, PAGE_H / T, xa, bottom, zb, uw / T, PAGE_H / T, light, overlay);
        // ce qui était écrit sur la page de droite
        page(pose, buffers, before, 1, before.size(), 1F, light, top + 0.01F);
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
