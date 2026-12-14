package fr.pandoramc.station.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Dessine un personnage à plat (de face ou de dos) à partir d'une texture de skin 64×64. */
final class SkinFigure {
    private SkinFigure() {}

    /** Personnage de 16 × 32 pixels du skin, agrandis {@code s} fois, coin en haut à gauche en (x, y). */
    static void draw(GuiGraphics g, ResourceLocation texture, int x, int y, int s, boolean slim, boolean back) {
        int a = slim ? 3 : 4;
        int ox = x + (4 - a) * s;
        int bodyX = ox + a * s;
        if (!back) {
            part(g, texture, bodyX, y, 8, 8, 8, 8, 40, 8, s);
            part(g, texture, bodyX, y + 8 * s, 20, 20, 8, 12, 20, 36, s);
            part(g, texture, ox, y + 8 * s, 44, 20, a, 12, 44, 36, s);
            part(g, texture, bodyX + 8 * s, y + 8 * s, 36, 52, a, 12, 52, 52, s);
            part(g, texture, bodyX, y + 20 * s, 4, 20, 4, 12, 4, 36, s);
            part(g, texture, bodyX + 4 * s, y + 20 * s, 20, 52, 4, 12, 4, 52, s);
        } else {
            int arm = slim ? 51 : 52;
            int left = slim ? 43 : 44;
            int leftSleeve = slim ? 59 : 60;
            part(g, texture, bodyX, y, 24, 8, 8, 8, 56, 8, s);
            part(g, texture, bodyX, y + 8 * s, 32, 20, 8, 12, 32, 36, s);
            part(g, texture, ox, y + 8 * s, left, 52, a, 12, leftSleeve, 52, s);
            part(g, texture, bodyX + 8 * s, y + 8 * s, arm, 20, a, 12, arm, 36, s);
            part(g, texture, bodyX, y + 20 * s, 28, 52, 4, 12, 12, 52, s);
            part(g, texture, bodyX + 4 * s, y + 20 * s, 12, 20, 4, 12, 12, 36, s);
        }
    }

    /** Gros plan du visage (face avant de la tête + calque des cheveux), agrandi {@code s} fois. */
    static void head(GuiGraphics g, ResourceLocation texture, int x, int y, int s) {
        part(g, texture, x, y, 8, 8, 8, 8, 40, 8, s);
    }

    private static void part(GuiGraphics g, ResourceLocation texture, int x, int y, int u, int v, int w, int h,
                             int overlayU, int overlayV, int s) {
        g.blit(texture, x, y, w * s, h * s, (float) u, (float) v, w, h, 64, 64);
        g.blit(texture, x, y, w * s, h * s, (float) overlayU, (float) overlayV, w, h, 64, 64);
    }
}
