package fr.pandoramc.station.client;

import java.util.ArrayDeque;
import java.util.Deque;

import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.station.SkinLibrary;
import fr.pandoramc.station.SkinPng;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Prototype d'éditeur de skin, affiché par-dessus le menu de configuration d'un PNJ.
 * On peint directement sur l'image du skin (64×64 ou HD 128×128, agrandie), avec un aperçu de face et de dos.
 * « Enregistrer » envoie l'image au serveur, qui la garde et la met sur le PNJ.
 */
public final class SkinEditor {
    static final int W = 380;
    static final int H = 240;
    private static final int SCALE = 3;
    private static final int CANVAS_X = 8;
    private static final int CANVAS_Y = 22;
    private static final int SIDE_X = 212;
    private static final int[] PALETTE = {
            0xFFFFFFFF, 0xFFC6C6C6, 0xFF7A7A7A, 0xFF3A3A3A, 0xFF101010, 0xFFF2D3B3, 0xFFD9A27A, 0xFFA0673F, 0xFF5C3A21,
            0xFFE53935, 0xFFFF9800, 0xFFFFEB3B, 0xFF7CB342, 0xFF2E7D32, 0xFF29B6F6, 0xFF1E3A8A, 0xFF8E24AA, 0xFFEC407A};
    /** Zones du skin (x, y, largeur, hauteur en pixels de l'image), entourées pour s'y retrouver. */
    private static final int[][] ZONES = {
            {0, 0, 32, 16}, {32, 0, 32, 16}, {0, 16, 16, 16}, {16, 16, 24, 16}, {40, 16, 16, 16},
            {0, 32, 16, 16}, {16, 32, 24, 16}, {40, 32, 16, 16},
            {0, 48, 16, 16}, {16, 48, 16, 16}, {32, 48, 16, 16}, {48, 48, 16, 16}};

    public interface Listener {
        void closed();
    }

    /** Ce qu'on fait du skin enregistré (le mettre sur un PNJ…). */
    public interface Saver {
        void save(byte[] png, NativeImage copy, boolean slim);
    }

    private final NativeImage image;
    /** Taille de l'image en pixels (64, ou 128 pour un skin HD). */
    private final int res;
    private final DynamicTexture texture;
    private final ResourceLocation textureId;
    private final Listener listener;
    private final Saver saver;
    private final Deque<int[]> undo = new ArrayDeque<>();
    private final long openedAt = Util.getMillis();
    boolean slim;
    private int color = 0xFFD9A27A;
    private boolean eraser = false;
    private boolean painting = false;
    private String message = "";
    private long messageAt = 0;
    private int x;
    private int y;

    public SkinEditor(NativeImage start, boolean slim, Listener listener, Saver saver) {
        this.image = start != null ? start : template();
        this.res = image.getWidth();
        this.slim = slim;
        this.listener = listener;
        this.saver = saver;
        this.texture = new DynamicTexture(image);
        this.textureId = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "skin_editor");
        Minecraft.getInstance().getTextureManager().register(textureId, texture);
    }

    /** Skin de départ très simple : peau, t-shirt, pantalon, chaussures. */
    private static NativeImage template() {
        NativeImage img = new NativeImage(64, 64, true);
        int skin = abgr(0xFFD9A27A);
        int shirt = abgr(0xFF29B6F6);
        int pants = abgr(0xFF1E3A8A);
        int shoes = abgr(0xFF3A3A3A);
        int hair = abgr(0xFF5C3A21);
        fill(img, 0, 0, 32, 16, skin);       // tête
        fill(img, 8, 0, 8, 8, hair);         // dessus de la tête
        fill(img, 0, 8, 32, 2, hair);        // cheveux autour
        fill(img, 16, 16, 24, 16, shirt);    // corps
        fill(img, 40, 16, 16, 16, skin);     // bras droit
        fill(img, 40, 20, 16, 4, shirt);     // manche
        fill(img, 32, 48, 16, 16, skin);     // bras gauche
        fill(img, 32, 52, 16, 4, shirt);
        fill(img, 0, 16, 16, 16, pants);     // jambes
        fill(img, 16, 48, 16, 16, pants);
        fill(img, 0, 28, 16, 4, shoes);
        fill(img, 16, 60, 16, 4, shoes);
        img.setPixelRGBA(10, 12, abgr(0xFFFFFFFF)); // yeux
        img.setPixelRGBA(11, 12, abgr(0xFF3A3A3A));
        img.setPixelRGBA(13, 12, abgr(0xFFFFFFFF));
        img.setPixelRGBA(12, 12, abgr(0xFF3A3A3A));
        return img;
    }

    private static void fill(NativeImage img, int x, int y, int w, int h, int abgr) {
        for (int i = x; i < x + w; i++) for (int j = y; j < y + h; j++) img.setPixelRGBA(i, j, abgr);
    }

    /** L'image utilise l'ordre ABGR, l'interface ARGB. */
    private static int abgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >> 16) & 0xFF);
    }

    private static int argb(int abgr) {
        return abgr(abgr); // l'échange rouge ↔ bleu est sa propre inverse
    }

    // --- Dessin ---------------------------------------------------------------------------

    public void render(GuiGraphics g, Font font, int mouseX, int mouseY, int screenW, int screenH) {
        x = (screenW - W) / 2;
        y = (screenH - H) / 2;
        g.fill(0, 0, screenW, screenH, 0xB0000000);
        Ui.panel(g, x, y, W, H);
        g.fill(x, y, x + W, y + H, 0x60101214);
        g.drawString(font, "Créer un skin", x + 8, y + 7, Ui.TEXT, false);
        Ui.accent(g, x + 8, y + 17, font.width("Créer un skin"), openedAt);
        g.drawString(font, "prototype", x + W - 8 - font.width("prototype"), y + 7, Ui.MUTED, false);

        // Toile : damier (transparent), image, zones, pixel survolé.
        int cx = x + CANVAS_X;
        int cy = y + CANVAS_Y;
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                int c = (i + j) % 2 == 0 ? 0xFF2A2C30 : 0xFF222428;
                g.fill(cx + i * 12, cy + j * 12, cx + i * 12 + 12, cy + j * 12 + 12, c);
            }
        }
        g.blit(textureId, cx, cy, 64 * SCALE, 64 * SCALE, 0F, 0F, 64, 64, 64, 64);
        for (int[] z : ZONES) {
            Ui.outline(g, cx + z[0] * SCALE, cy + z[1] * SCALE, z[2] * SCALE, z[3] * SCALE, 0x28FFFFFF);
        }
        int[] px = pixelAt(mouseX, mouseY);
        if (px != null) {
            int canvas = 64 * SCALE;
            int x0 = cx + px[0] * canvas / res;
            int y0 = cy + px[1] * canvas / res;
            int x1 = cx + (px[0] + 1) * canvas / res;
            int y1 = cy + (px[1] + 1) * canvas / res;
            Ui.outline(g, x0 - 1, y0 - 1, x1 - x0 + 2, y1 - y0 + 2, 0xC0FFFFFF);
        }
        g.drawString(font, "Clic : peindre · Clic droit : pipette · Ctrl+Z", cx, cy + 64 * SCALE + 6, Ui.MUTED, false);

        // Aperçus.
        int sx = x + SIDE_X;
        drawFigure(g, sx + 8, y + 24, false);
        drawFigure(g, sx + 84, y + 24, true);
        g.drawCenteredString(font, "Face", sx + 32, y + 124, Ui.MUTED);
        g.drawCenteredString(font, "Dos", sx + 108, y + 124, Ui.MUTED);

        // Palette.
        for (int i = 0; i < PALETTE.length; i++) {
            int bx = sx + (i % 9) * 17;
            int by = y + 138 + (i / 9) * 17;
            g.fill(bx, by, bx + 16, by + 16, PALETTE[i]);
            if (!eraser && PALETTE[i] == color) Ui.outline(g, bx - 1, by - 1, 18, 18, 0xFFFFFFFF);
        }
        int cy2 = y + 176;
        g.fill(sx, cy2, sx + 16, cy2 + 16, eraser ? 0x00000000 : color);
        Ui.outline(g, sx, cy2, 16, 16, 0x60FFFFFF);
        if (eraser) g.drawCenteredString(font, "×", sx + 8, cy2 + 4, Ui.MUTED);
        button(g, font, sx + 20, cy2 + 1, 18, "−", mouseX, mouseY, false);
        button(g, font, sx + 40, cy2 + 1, 18, "+", mouseX, mouseY, false);
        button(g, font, sx + 62, cy2 + 1, 46, "Gomme", mouseX, mouseY, eraser);
        button(g, font, sx + 110, cy2 + 1, 46, slim ? "Fins" : "Larges", mouseX, mouseY, false);
        button(g, font, sx, y + 214, 64, "Annuler", mouseX, mouseY, false);
        button(g, font, sx + 68, y + 214, 88, "Enregistrer", mouseX, mouseY, true);
        if (Util.getMillis() - messageAt < 2500) {
            g.drawString(font, message, sx, y + 202, Ui.BAD, false);
        }
    }

    private static boolean over(int mx, int my, int bx, int by, int w, int h) {
        return mx >= bx && mx < bx + w && my >= by && my < by + h;
    }

    private static void button(GuiGraphics g, Font font, int bx, int by, int w, String label, int mx, int my,
                               boolean highlighted) {
        boolean hovered = over(mx, my, bx, by, w, 14);
        float opacity = highlighted ? (hovered ? 0.5F : 0.36F) : (hovered ? 0.38F : 0.16F);
        g.fill(bx, by, bx + w, by + 14, Ui.alpha(0xFFFFFF, opacity));
        g.drawCenteredString(font, label, bx + w / 2, by + 3, Ui.TEXT);
    }

    /** Personnage de face ou de dos (16 × 32 pixels du skin, agrandis 3 fois). */
    private void drawFigure(GuiGraphics g, int fx, int fy, boolean back) {
        int a = slim ? 3 : 4;
        int s = 3;
        g.fill(fx - 6, fy - 4, fx + 54, fy + 100, 0x22000000);
        int ox = fx + (4 - a) * s / 2 + (4 - a) * s / 2;
        int bodyX = ox + a * s;
        if (!back) {
            part(g, bodyX, fy, 8, 8, 8, 8, 40, 8, s);                    // tête
            part(g, bodyX, fy + 8 * s, 20, 20, 8, 12, 20, 36, s);        // corps
            part(g, ox, fy + 8 * s, 44, 20, a, 12, 44, 36, s);           // bras droit
            part(g, bodyX + 8 * s, fy + 8 * s, 36, 52, a, 12, 52, 52, s); // bras gauche
            part(g, bodyX, fy + 20 * s, 4, 20, 4, 12, 4, 36, s);         // jambe droite
            part(g, bodyX + 4 * s, fy + 20 * s, 20, 52, 4, 12, 4, 52, s); // jambe gauche
        } else {
            int armBack = slim ? 51 : 52;
            int leftBack = slim ? 43 : 44;
            int leftSleeveBack = slim ? 59 : 60;
            part(g, bodyX, fy, 24, 8, 8, 8, 56, 8, s);
            part(g, bodyX, fy + 8 * s, 32, 20, 8, 12, 32, 36, s);
            part(g, ox, fy + 8 * s, leftBack, 52, a, 12, leftSleeveBack, 52, s);   // bras gauche (vu de dos)
            part(g, bodyX + 8 * s, fy + 8 * s, armBack, 20, a, 12, armBack, 36, s); // bras droit
            part(g, bodyX, fy + 20 * s, 28, 52, 4, 12, 12, 52, s);       // jambe gauche
            part(g, bodyX + 4 * s, fy + 20 * s, 12, 20, 4, 12, 12, 36, s); // jambe droite
        }
    }

    private void part(GuiGraphics g, int px, int py, int u, int v, int w, int h, int ou, int ov, int s) {
        g.blit(textureId, px, py, w * s, h * s, (float) u, (float) v, w, h, 64, 64);
        g.blit(textureId, px, py, w * s, h * s, (float) ou, (float) ov, w, h, 64, 64);
    }

    // --- Entrées --------------------------------------------------------------------------

    private int[] pixelAt(double mouseX, double mouseY) {
        int px = (int) Math.floor((mouseX - x - CANVAS_X) * res / (64.0 * SCALE));
        int py = (int) Math.floor((mouseY - y - CANVAS_Y) * res / (64.0 * SCALE));
        return px >= 0 && px < res && py >= 0 && py < res ? new int[] {px, py} : null;
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int mx = (int) mouseX;
        int my = (int) mouseY;
        int[] px = pixelAt(mouseX, mouseY);
        if (px != null) {
            if (button == 1) { // pipette
                int picked = argb(image.getPixelRGBA(px[0], px[1]));
                if ((picked >>> 24) != 0) {
                    color = picked | 0xFF000000;
                    eraser = false;
                }
            } else if (button == 0) {
                pushUndo();
                painting = true;
                paint(px);
            }
            return true;
        }
        int sx = x + SIDE_X;
        for (int i = 0; i < PALETTE.length; i++) {
            if (over(mx, my, sx + (i % 9) * 17, y + 138 + (i / 9) * 17, 16, 16)) {
                color = PALETTE[i];
                eraser = false;
                return true;
            }
        }
        int cy2 = y + 177;
        if (over(mx, my, sx + 20, cy2, 18, 14)) color = shade(color, 0.82F);
        else if (over(mx, my, sx + 40, cy2, 18, 14)) color = shade(color, 1.18F);
        else if (over(mx, my, sx + 62, cy2, 46, 14)) eraser = !eraser;
        else if (over(mx, my, sx + 110, cy2, 46, 14)) slim = !slim;
        else if (over(mx, my, sx, y + 214, 64, 14)) close();
        else if (over(mx, my, sx + 68, y + 214, 88, 14)) save();
        return true;
    }

    public boolean mouseDragged(double mouseX, double mouseY, int button) {
        if (painting && button == 0) {
            int[] px = pixelAt(mouseX, mouseY);
            if (px != null) paint(px);
        }
        return true;
    }

    public void mouseReleased() {
        painting = false;
    }

    public boolean keyPressed(int keyCode) {
        if (keyCode == 256) { // Échap
            close();
        } else if (keyCode == 90 && Screen.hasControlDown() && !undo.isEmpty()) { // Ctrl+Z (W en AZERTY)
            restore(undo.pop());
        } else if (keyCode == 87 && Screen.hasControlDown() && !undo.isEmpty()) {
            restore(undo.pop());
        }
        return true;
    }

    private static int shade(int argb, float factor) {
        int r = Math.clamp((int) (((argb >> 16) & 0xFF) * factor + (factor > 1 ? 8 : 0)), 0, 255);
        int g = Math.clamp((int) (((argb >> 8) & 0xFF) * factor + (factor > 1 ? 8 : 0)), 0, 255);
        int b = Math.clamp((int) ((argb & 0xFF) * factor + (factor > 1 ? 8 : 0)), 0, 255);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void paint(int[] px) {
        int value = eraser ? 0 : abgr(color);
        if (image.getPixelRGBA(px[0], px[1]) == value) return;
        image.setPixelRGBA(px[0], px[1], value);
        texture.upload();
    }

    private void pushUndo() {
        int[] copy = new int[res * res];
        for (int i = 0; i < copy.length; i++) copy[i] = image.getPixelRGBA(i % res, i / res);
        undo.push(copy);
        while (undo.size() > 40) undo.removeLast();
    }

    private void restore(int[] pixels) {
        for (int i = 0; i < pixels.length; i++) image.setPixelRGBA(i % res, i / res, pixels[i]);
        texture.upload();
    }

    private void save() {
        try {
            int[] argb = new int[res * res];
            for (int i = 0; i < argb.length; i++) argb[i] = argb(image.getPixelRGBA(i % res, i / res));
            byte[] png = SkinPng.encode(argb, res, res);
            if (png.length > SkinLibrary.MAX_BYTES) {
                message = "Image trop lourde.";
                messageAt = Util.getMillis();
                return;
            }
            NativeImage copy = new NativeImage(res, res, true);
            copy.copyFrom(image);
            saver.save(png, copy, slim);
            close();
        } catch (Exception e) {
            message = "Impossible d'enregistrer.";
            messageAt = Util.getMillis();
            PandoraMC.LOGGER.warn("PandoraMC : skin non enregistré : {}", e.toString());
        }
    }

    /** Ferme l'éditeur et libère sa texture. */
    public void close() {
        Minecraft.getInstance().getTextureManager().release(textureId);
        listener.closed();
    }
}
