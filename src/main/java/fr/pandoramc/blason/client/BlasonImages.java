package fr.pandoramc.blason.client;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blason.Blason;
import fr.pandoramc.blason.Drapeaux.Fiche;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/** Fabrique les images des blasons : toile du drapeau, toile du mur, écu, carré à dessiner. Refaites seulement quand le blason change. */
public final class BlasonImages {
    public enum Forme {
        /** Endroit à gauche, envers à droite (motif retourné, emblème à l'endroit). */
        DRAPEAU(288, 96), MUR(96, 156), ECU(96, 112), CARRE(96, 96), MOTIF(48, 32);

        public final int l, h;

        Forme(int l, int h) {
            this.l = l;
            this.h = h;
        }
    }

    private record Cle(String id, Forme forme) {}

    private static final class Image {
        int couleur;
        Blason blason;
        DynamicTexture texture;
        ResourceLocation lieu;
    }

    private static final int COULEUR_VIERGE = 0xB9B2A0;
    private static final Map<Cle, Image> IMAGES = new HashMap<>();
    /** Opacité 0-255 des symboles, 64 x 64. */
    private static final Map<String, int[]> SYMBOLES = new HashMap<>();

    private BlasonImages() {}

    /** Image d'une faction connue, ou toile vierge. */
    public static ResourceLocation de(String faction, @Nullable Fiche f, Forme forme) {
        return f == null ? image("", COULEUR_VIERGE, Blason.DEFAUT, forme) : image(faction, f.couleur(), f.blason(), forme);
    }

    /** {@code id} : une place en mémoire ; l'image est refaite si le blason n'est plus le même. */
    public static ResourceLocation image(String id, int couleur, Blason blason, Forme forme) {
        Image i = IMAGES.computeIfAbsent(new Cle(id, forme), k -> new Image());
        if (i.texture != null && i.couleur == couleur && blason.equals(i.blason)) return i.lieu;
        if (i.texture == null) {
            i.texture = new DynamicTexture(new NativeImage(forme.l, forme.h, true));
            i.lieu = Minecraft.getInstance().getTextureManager().register("pandoramc_blason", i.texture);
        }
        i.couleur = couleur;
        i.blason = blason;
        peindre(i.texture.getPixels(), couleur, blason, forme);
        i.texture.upload();
        return i.lieu;
    }

    public static ResourceLocation symbole(String s) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/blason/" + s + ".png");
    }

    // ---------------------------------------------------------------- peinture

    private static void peindre(NativeImage img, int couleur, Blason b, Forme forme) {
        int l = forme == Forme.DRAPEAU ? forme.l / 2 : forme.l, h = forme.h;
        for (int y = 0; y < h; y++) for (int x = 0; x < forme.l; x++) {
            boolean envers = x >= l;
            // Envers : on voit la même toile par derrière, seul l'emblème est cousu dans le bon sens.
            int mx = envers ? 2 * l - 1 - x : x, ex = envers ? x - l : x;
            int c = motif(b.motif(), mx + 0.5F, y + 0.5F, l, h) ? b.couleur2() : couleur;
            c = embleme(c, b, ex, y, l, h);
            int alpha = 255;
            switch (forme) {
                case DRAPEAU -> {
                    c = toile(c, mx, y, l, h, true);
                    if (mx > l - 1 - dechirure(y, 1) || trou(mx, y)) alpha = 0;
                }
                case MUR -> {
                    c = toile(c, mx, y, l, h, false);
                    if (y > h - 1 - dechirure(x, 2) || trou(mx, y)) alpha = 0;
                }
                case ECU -> {
                    float d = ecu(x + 0.5F, y + 0.5F, l, h);
                    if (d < 0) alpha = 0;
                    else if (d < 4) c = d < 1.2F ? 0x0C0D0F : 0xB9BEC4;
                }
                default -> {}
            }
            img.setPixelRGBA(x, y, alpha << 24 | (c & 0xFF) << 16 | c & 0xFF00 | c >> 16 & 0xFF);
        }
    }

    /** Vrai si le motif met la 2e couleur à ce point. */
    static boolean motif(String m, float x, float y, float l, float h) {
        float u = x / l, v = y / h, c = Math.min(l, h), dx = Math.abs(x - l / 2), dy = Math.abs(y - h / 2);
        return switch (m) {
            case "moitie_v" -> u > 0.5F;
            case "moitie_h" -> v > 0.5F;
            case "coupe" -> u + v > 1;
            case "bande_v" -> dx < l * 0.18F;
            case "bande_h" -> dy < h * 0.18F;
            case "bande_d" -> Math.abs(u - (1 - v)) < 0.2F;
            case "croix" -> dx < c * 0.12F || dy < c * 0.12F;
            case "sautoir" -> Math.abs(u - v) < 0.13F || Math.abs(u + v - 1) < 0.13F;
            case "quartiers" -> u > 0.5F != v > 0.5F;
            case "triangle" -> l >= h ? u < 0.5F * (1 - Math.abs(2 * v - 1)) : v < 0.4F * (1 - Math.abs(2 * u - 1));
            case "chevron" -> {
                float p = l >= h ? u - 0.5F * (1 - Math.abs(2 * v - 1)) : v - 0.4F * (1 - Math.abs(2 * u - 1));
                yield p > 0 && p < 0.22F;
            }
            case "bordure" -> dx > l / 2 - c * 0.1F || dy > h / 2 - c * 0.1F;
            case "losange" -> dx / l + dy / h < 0.46F;
            case "damier" -> ((int) (x / (c / 4)) + (int) (y / (c / 4))) % 2 == 1;
            case "rayures" -> (int) (v * (h > l ? 9 : 6)) % 2 == 1;
            default -> false;
        };
    }

    /** Le symbole puis le dessin, dans le plus grand carré au milieu. */
    private static int embleme(int c, Blason b, int x, int y, int l, int h) {
        int cote = Math.min(l, h), cx = x - (l - cote) / 2, cy = y - (h - cote) / 2;
        if (cx < 0 || cy < 0 || cx >= cote || cy >= cote) return c;
        if (!b.symbole().isEmpty()) {
            float t = cote * (b.taille() == 1 ? 0.45F : b.taille() == 2 ? 0.66F : 0.88F), k = 64 / t;
            float sx = (cx + 0.5F - (cote - t) / 2) * k - 0.5F, sy = (cy + 0.5F - (cote - t) / 2) * k - 0.5F;
            c = melange(c, b.couleur3(), opacite(masque(b.symbole()), sx, sy, k));
        }
        if (!b.dessin().isEmpty()) {
            int d = Character.digit(b.dessin().charAt(cy * Blason.COTE / cote * Blason.COTE + cx * Blason.COTE / cote), 36);
            if (d > 0) c = Blason.PALETTE[d - 1];
        }
        return c;
    }

    /** Moyenne du masque autour de ce point, 0 à 1. */
    private static float opacite(int[] m, float x, float y, float k) {
        float somme = 0;
        for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) {
            int px = Math.round(x + (i - 1) * k / 3), py = Math.round(y + (j - 1) * k / 3);
            if (px >= 0 && py >= 0 && px < 64 && py < 64) somme += m[py * 64 + px];
        }
        return somme / (9 * 255);
    }

    private static int[] masque(String s) {
        return SYMBOLES.computeIfAbsent(s, n -> {
            int[] m = new int[64 * 64];
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(symbole(n)); NativeImage img = NativeImage.read(in)) {
                for (int i = 0; i < m.length; i++) m[i] = img.getPixelRGBA(i % 64, i / 64) >>> 24;
            } catch (Exception e) {
                PandoraMC.LOGGER.warn("PandoraMC : symbole de blason {} illisible", n, e);
            }
            return m;
        });
    }

    static int melange(int a, int b, float t) {
        int out = 0;
        for (int s = 0; s <= 16; s += 8) out |= Math.round(Mth.lerp(t, a >> s & 255, b >> s & 255)) << s;
        return out;
    }

    // ---------------------------------------------------------------- vieille toile

    /** Tissage, taches de crasse, coutures et bord usé. */
    private static int toile(int c, int x, int y, int l, int h, boolean mat) {
        float k = (x + y) % 2 == 0 ? 0.98F : 0.92F;
        k -= 0.2F * Math.max(0, bruit(x / 17F, y / 13F, 3) - 0.45F) + 0.08F * bruit(x / 4F, y / 4F, 5);
        int bord = Math.min(Math.min(x, y), Math.min(l - 1 - x, h - 1 - y));
        if (bord == 3 && (mat ? x + y : x + y + 1) % 5 < 3) k -= 0.16F;   // couture
        int usure = mat ? l - x : h - y;
        if (usure < 26) k -= 0.13F * (1 - usure / 26F);
        return melange(melange(c, 0x5B4A34, 0.1F), 0, 1 - Mth.clamp(k, 0, 1));
    }

    /** Longueur de toile manquante au bord libre. */
    private static int dechirure(int i, int graine) {
        float n = bruit(i / 7F, 0, graine);
        return (int) (n * n * 13 + bruit(i / 1.7F, 9, graine) * 3);
    }

    private static boolean trou(int x, int y) {
        return bruit(x / 3.4F, y / 3.4F, 11) > 0.93F && bruit(x / 21F, y / 21F, 12) > 0.6F;
    }

    private static float bruit(float x, float y, int graine) {
        int ix = Mth.floor(x), iy = Mth.floor(y);
        float fx = x - ix, fy = y - iy;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        return Mth.lerp(fy, Mth.lerp(fx, hasard(ix, iy, graine), hasard(ix + 1, iy, graine)), Mth.lerp(fx, hasard(ix, iy + 1, graine), hasard(ix + 1, iy + 1, graine)));
    }

    private static float hasard(int x, int y, int graine) {
        int n = x * 374761393 + y * 668265263 + graine * 1274126177;
        n = (n ^ n >>> 13) * 1274126177;
        return ((n ^ n >>> 16) & 0xFFFF) / 65535F;
    }

    /** Distance au bord de l'écu (négatif : dehors). */
    private static float ecu(float x, float y, float l, float h) {
        float dx = Math.abs(x - l / 2), droit = h * 0.45F;
        if (y < droit) return Math.min(l / 2 - 1 - dx, y - 1);
        // Les deux côtés sont des arcs qui se rejoignent en pointe.
        float bas = h - 2 - droit, demi = l / 2 - 1, r = (bas * bas + demi * demi) / (2 * demi);
        return r - (float) Math.hypot(dx + r - demi, y - droit);
    }
}
