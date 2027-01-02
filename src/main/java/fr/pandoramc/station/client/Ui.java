package fr.pandoramc.station.client;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

/** Style épuré des menus PandoraMC : fonds gris transparents, sans texture, petites animations. */
public final class Ui {
    public static final int TEXT = 0xFFEDEDED;
    public static final int MUTED = 0xFF8E8E8E;
    static final int GOOD = 0xFF7BD88F;
    static final int BAD = 0xFFE57373;

    /** Police moderne (Inter) pour les écrans épurés comme la boutique. */
    static final ResourceLocation MODERN = ResourceLocation.fromNamespaceAndPath("pandoramc", "ui_medium");
    static final ResourceLocation MODERN_BOLD = ResourceLocation.fromNamespaceAndPath("pandoramc", "ui_semibold");
    static final ResourceLocation MODERN_BIG = ResourceLocation.fromNamespaceAndPath("pandoramc", "ui_big");
    static final ResourceLocation MODERN_TITLE = ResourceLocation.fromNamespaceAndPath("pandoramc", "ui_title");

    private Ui() {}

    /**
     * Réglages provisoires pour les vieux PC de faction : {@link #tint} change chaque couleur des rectangles arrondis
     * (palette phosphore) et {@link #square} leur retire les coins arrondis. Toujours remis à zéro après usage.
     */
    public static java.util.function.IntUnaryOperator tint;
    public static boolean square;

    /** Texte dans la police moderne. */
    public static Component modern(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(MODERN));
    }

    /** Texte dans la police moderne, en demi-gras. */
    public static Component modernBold(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(MODERN_BOLD));
    }

    /** Texte moderne, demi-gras et plus grand (montants, sous-titres). */
    public static Component modernBig(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(MODERN_BIG));
    }

    /** Titre en police moderne. */
    public static Component modernTitle(String text) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(MODERN_TITLE));
    }

    private static final ResourceLocation ROUND = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/shop/round.png");
    static final ResourceLocation ICON_COIN = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/shop/coin.png");
    static final ResourceLocation ICON_WALLET = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/shop/wallet.png");
    static final ResourceLocation ICON_BANK = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/shop/bank.png");
    static final ResourceLocation ICON_SEARCH = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/shop/search.png");

    /** Contour en pointillés (bouton « Ajouter »). */
    static void dashed(GuiGraphics g, int x, int y, int w, int h, int color) {
        for (int i = 0; i < w; i += 4) {
            int e = Math.min(i + 2, w);
            g.fill(x + i, y, x + e, y + 1, color);
            g.fill(x + i, y + h - 1, x + e, y + h, color);
        }
        for (int i = 0; i < h; i += 4) {
            int e = Math.min(i + 2, h);
            g.fill(x, y + i, x + 1, y + e, color);
            g.fill(x + w - 1, y + i, x + w, y + e, color);
        }
    }

    /** Les images HD de l'interface sont lissées (sinon elles crénellent en réduction). */
    private static void smooth(ResourceLocation texture) {
        Minecraft.getInstance().getTextureManager().getTexture(texture).setFilter(true, false);
    }

    /**
     * Rectangle aux coins vraiment arrondis (image HD découpée en 9 morceaux),
     * de n'importe quelle couleur et transparence.
     */
    public static void smoothRound(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
        if (tint != null) argb = tint.applyAsInt(argb);
        if (square) r = 0;
        r = Math.min(r, Math.min(w, h) / 2);
        if (w <= 0 || h <= 0) return;
        smooth(ROUND);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(((argb >> 16) & 0xFF) / 255F, ((argb >> 8) & 0xFF) / 255F,
                (argb & 0xFF) / 255F, ((argb >>> 24) & 0xFF) / 255F);
        int t = 128;
        int c = 48;
        int m = t - 2 * c;
        if (r > 0) {
            g.blit(ROUND, x, y, r, r, 0, 0, c, c, t, t);
            g.blit(ROUND, x + w - r, y, r, r, t - c, 0, c, c, t, t);
            g.blit(ROUND, x, y + h - r, r, r, 0, t - c, c, c, t, t);
            g.blit(ROUND, x + w - r, y + h - r, r, r, t - c, t - c, c, c, t, t);
            if (w > 2 * r) {
                g.blit(ROUND, x + r, y, w - 2 * r, r, c, 0, m, c, t, t);
                g.blit(ROUND, x + r, y + h - r, w - 2 * r, r, c, t - c, m, c, t, t);
            }
            if (h > 2 * r) {
                g.blit(ROUND, x, y + r, r, h - 2 * r, 0, c, c, m, t, t);
                g.blit(ROUND, x + w - r, y + r, r, h - 2 * r, t - c, c, c, m, t, t);
            }
        }
        if (w > 2 * r && h > 2 * r) g.blit(ROUND, x + r, y + r, w - 2 * r, h - 2 * r, c, c, m, m, t, t);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        RenderSystem.disableBlend();
    }

    /** Icône HD (64×64) affichée en {@code size}×{@code size}. */
    public static void icon(GuiGraphics g, ResourceLocation texture, int x, int y, int size) {
        smooth(texture);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(texture, x, y, size, size, 0, 0, 64, 64, 64, 64);
        RenderSystem.disableBlend();
    }

    /** Rectangle aux coins arrondis (rayon {@code r} en pixels). */
    public static void round(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        g.fill(x + r, y, x + w - r, y + h, color);
        g.fill(x, y + r, x + r, y + h - r, color);
        g.fill(x + w - r, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double d = r - i - 0.5;
            int inset = r - (int) Math.round(Math.sqrt(r * r - d * d));
            g.fill(x + inset, y + i, x + r, y + i + 1, color);
            g.fill(x + w - r, y + i, x + w - inset, y + i + 1, color);
            g.fill(x + inset, y + h - 1 - i, x + r, y + h - i, color);
            g.fill(x + w - r, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }

    /** Fond principal : gris foncé transparent, liseré très discret. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xC0181A1D);
        outline(g, x, y, w, h, 0x26FFFFFF);
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** Emplacement 18×18 dont l'item est dessiné en (x, y). */
    static void slot(GuiGraphics g, int x, int y) {
        g.fill(x - 1, y - 1, x + 17, y + 17, 0x40000000);
        outline(g, x - 1, y - 1, 18, 18, 0x1CFFFFFF);
    }

    /** Fine ligne sous un titre, qui s'étire à l'ouverture du menu. */
    static void accent(GuiGraphics g, int x, int y, int width, long openedAt) {
        float t = Math.min(1F, (Util.getMillis() - openedAt) / 350F);
        float eased = 1F - (1F - t) * (1F - t) * (1F - t);
        g.fill(x, y, x + (int) (width * eased), y + 1, 0x50FFFFFF);
    }

    /**
     * Flèche → de 29 pixels de large, remplie selon {@code percent}.
     * Avec {@code running}, un reflet lumineux glisse le long de la flèche.
     */
    static void arrow(GuiGraphics g, int x, int y, int percent, boolean running) {
        int length = 22;
        int total = length + 7;
        int filled = total * Math.clamp(percent, 0, 100) / 100;
        int shine = -100;
        if (running) {
            shine = (int) ((Util.getMillis() % 900L) * (total + 12) / 900L) - 6;
        }
        for (int i = 0; i < total; i++) {
            int color = i < filled ? 0xFFFFFFFF : 0x40FFFFFF;
            int distance = Math.abs(i - shine);
            if (running && i >= filled && distance < 6) {
                int alpha = 0x40 + (6 - distance) * 0x1C;
                color = (alpha << 24) | 0xFFFFFF;
            }
            if (i < length) {
                g.fill(x + i, y + 7, x + i + 1, y + 9, color);
            } else {
                int k = i - length;
                g.fill(x + i, y + 1 + k, x + i + 1, y + 15 - k, color);
            }
        }
    }

    /** Couleur avec une opacité de 0 à 1. */
    public static int alpha(int rgb, float opacity) {
        int a = Math.clamp((int) (opacity * 255), 0, 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** Bouton plat et transparent, qui s'éclaire doucement au survol. */
    static class FlatButton extends Button {
        private float hover = 0F;

        FlatButton(int x, int y, int w, int h, Component message, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            float target = active && isHoveredOrFocused() ? 1F : 0F;
            hover += (target - hover) * 0.35F;
            float opacity = !active ? 0.08F : 0.16F + 0.22F * hover;
            g.fill(getX(), getY(), getX() + width, getY() + height, alpha(0xFFFFFF, opacity));
            var font = Minecraft.getInstance().font;
            g.drawCenteredString(font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2,
                    active ? TEXT : MUTED);
        }
    }
}
