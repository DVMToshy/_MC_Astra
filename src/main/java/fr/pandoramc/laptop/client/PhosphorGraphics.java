package fr.pandoramc.laptop.client;

import java.util.function.IntUnaryOperator;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FormattedCharSequence;

/**
 * Pinceau des PC de faction : quand {@link #remap} est réglé, chaque couleur (rectangles et textes) passe par lui.
 * Sert à afficher les applis (pensées pour un fond clair) en vert phosphore sur un vieil écran sombre,
 * sans toucher à leur code.
 */
final class PhosphorGraphics extends GuiGraphics {
    IntUnaryOperator remap;

    PhosphorGraphics(Minecraft mc, GuiGraphics from) {
        super(mc, mc.renderBuffers().bufferSource());
        pose().last().pose().set(from.pose().last().pose());
        pose().last().normal().set(from.pose().last().normal());
    }

    private int map(int color) {
        return remap == null ? color : remap.applyAsInt(color);
    }

    @Override
    public void fill(RenderType type, int minX, int minY, int maxX, int maxY, int z, int color) {
        super.fill(type, minX, minY, maxX, maxY, z, map(color));
    }

    @Override
    public int drawString(Font font, String text, float x, float y, int color, boolean shadow) {
        return super.drawString(font, text, x, y, map(color), shadow);
    }

    @Override
    public int drawString(Font font, FormattedCharSequence text, float x, float y, int color, boolean shadow) {
        return super.drawString(font, text, x, y, map(color), shadow);
    }
}
