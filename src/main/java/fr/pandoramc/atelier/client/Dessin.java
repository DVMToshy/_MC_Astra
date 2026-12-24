package fr.pandoramc.atelier.client;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

/** Formes lisses pour les mini-jeux : traits épais, disques, arcs. Angles en radians, 0 = à droite, sens des aiguilles d'une montre. */
final class Dessin {
    private Dessin() {
    }

    private static void quad(GuiGraphics g, int c, float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4) {
        VertexConsumer v = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m = g.pose().last().pose();
        // toujours dans le sens attendu par le jeu, sinon la face est ignorée
        if ((x3 - x1) * (y4 - y2) - (y3 - y1) * (x4 - x2) > 0) {
            float x = x2, y = y2;
            x2 = x4;
            y2 = y4;
            x4 = x;
            y4 = y;
        }
        v.addVertex(m, x1, y1, 0).setColor(c);
        v.addVertex(m, x2, y2, 0).setColor(c);
        v.addVertex(m, x3, y3, 0).setColor(c);
        v.addVertex(m, x4, y4, 0).setColor(c);
    }

    static void ligne(GuiGraphics g, float x1, float y1, float x2, float y2, float epaisseur, int c) {
        float dx = x2 - x1, dy = y2 - y1, l = (float) Math.hypot(dx, dy);
        if (l < 0.01F) return;
        float nx = -dy / l * epaisseur / 2, ny = dx / l * epaisseur / 2;
        quad(g, c, x1 + nx, y1 + ny, x2 + nx, y2 + ny, x2 - nx, y2 - ny, x1 - nx, y1 - ny);
    }

    static void pointilles(GuiGraphics g, float x1, float y1, float x2, float y2, float epaisseur, int c) {
        float l = (float) Math.hypot(x2 - x1, y2 - y1);
        for (float a = 0; a < l; a += 6) {
            float b = Math.min(l, a + 3.5F);
            ligne(g, x1 + (x2 - x1) * a / l, y1 + (y2 - y1) * a / l, x1 + (x2 - x1) * b / l, y1 + (y2 - y1) * b / l, epaisseur, c);
        }
    }

    static void arc(GuiGraphics g, float cx, float cy, float r, float epaisseur, double de, double a, int c) {
        int n = Math.max(2, (int) Math.ceil(Math.abs(a - de) / 0.2));
        float r1 = Math.max(0, r - epaisseur / 2), r2 = r + epaisseur / 2;
        for (int i = 0; i < n; i++) {
            double p = de + (a - de) * i / n, q = de + (a - de) * (i + 1) / n;
            float cp = (float) Math.cos(p), sp = (float) Math.sin(p), cq = (float) Math.cos(q), sq = (float) Math.sin(q);
            quad(g, c, cx + cp * r1, cy + sp * r1, cx + cp * r2, cy + sp * r2, cx + cq * r2, cy + sq * r2, cx + cq * r1, cy + sq * r1);
        }
    }

    /** Cercle ; {@code tirets} &gt; 0 : en pointillés, comme à la craie. */
    static void anneau(GuiGraphics g, float cx, float cy, float r, float epaisseur, int c, int tirets) {
        if (tirets <= 0) arc(g, cx, cy, r, epaisseur, 0, Math.PI * 2, c);
        else for (int i = 0; i < tirets; i++) arc(g, cx, cy, r, epaisseur, Math.PI * 2 * i / tirets, Math.PI * 2 * (i + 0.62) / tirets, c);
    }

    static void disque(GuiGraphics g, float cx, float cy, float r, int c) {
        arc(g, cx, cy, r / 2, r, 0, Math.PI * 2, c);
    }
}
