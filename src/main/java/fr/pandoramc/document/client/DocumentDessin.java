package fr.pandoramc.document.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.document.Documents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/**
 * Mise en page d'un document imprimé (quête / annonce), la même à l'écran de lecture et sur un tableau :
 * feuille, en-tête, titre, texte, pied de page et sceau de cire de la couleur choisie dans l'appli.
 */
public final class DocumentDessin {
    /** Taille de la feuille (unités de l'écran avant zoom). */
    public static final int PW = 190, PH = 250;
    static final int PAPER = 0xFFF1EDE2, PAPER_EDGE = 0xFFD9D3C3, INK = 0xFF26231F, MUTED = 0xFF6B655B, FAINT = 0x22000000;
    /** Sceau : centre et rayon (en haut, au milieu, à cheval sur le bord). */
    static final int SEAL_X = PW / 2, SEAL_Y = 9, SEAL_R = 11;

    private DocumentDessin() {}

    /** Ce sur quoi on dessine : l'écran ou l'image d'une feuille punaisée. */
    public interface Painter {
        void fill(int x0, int y0, int x1, int y1, int argb);

        void text(FormattedCharSequence s, float x, float y, int color, float scale);
    }

    /** Dessine le document entier (papier compris) dans le repère 0..PW × 0..PH. */
    public static void layout(Documents.Doc doc, Font font, Painter g) {
        g.fill(0, 0, PW, PH, PAPER_EDGE);
        g.fill(1, 1, PW - 1, PH - 1, PAPER);
        // Traces de l'imprimante : fines bandes plus pâles, quelques points d'encre.
        long seed = doc.title().hashCode() * 31L + doc.body().hashCode();
        for (int y = 6; y < PH - 4; y += 7 + (int) Math.floorMod(seed >> (y % 13), 9)) g.fill(2, y, PW - 2, y + 1, 0x09000000);
        for (int k = 0; k < 26; k++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            int px = 4 + (int) Math.floorMod(seed >> 17, PW - 8), py = 4 + (int) Math.floorMod(seed >> 37, PH - 8);
            g.fill(px, py, px + 1, py + 1, FAINT);
        }

        int x = 14, w = PW - 28, y = 12;
        boolean seal = doc.seal() != 0;
        // En-tête : faction (à gauche du sceau).
        if (!doc.faction().isEmpty()) {
            String head = doc.emblem() + "  " + doc.faction().toUpperCase();
            int max = (int) ((seal ? SEAL_X - SEAL_R - 4 - x : w) / 0.75F);
            if (font.width(head) > max) head = font.plainSubstrByWidth(head, max - font.width("…")) + "…";
            text(g, font, head, x, y, 0xFF000000 | doc.color(), 0.75F);
            y += 9;
        }
        if (seal) y = Math.max(y, SEAL_Y + SEAL_R + 3);
        g.fill(x, y, x + w, y + 1, INK);
        y += 6;
        String kind = doc.expulsion() ? "AVIS D'EXPULSION" : doc.quest() ? "AVIS DE QUÊTE" : "ANNONCE";
        text(g, font, kind, x + (w - (int) (font.width(kind) * 1.1F)) / 2, y, INK, 1.1F);
        y += 14;
        // Titre (deux lignes au plus).
        List<FormattedCharSequence> title = font.split(Component.literal(doc.title()), (int) (w / 1.15F));
        for (int k = 0; k < Math.min(2, title.size()); k++) {
            int tw = (int) (font.width(title.get(k)) * 1.15F);
            g.text(title.get(k), x + (w - tw) / 2F, y, INK, 1.15F);
            y += 12;
        }
        y += 2;
        dashed(g, x, y, w);
        y += 7;
        // Texte.
        int bottom = PH - 44;
        for (FormattedCharSequence line : font.split(Component.literal(doc.body()), (int) (w / 0.8F))) {
            if (y > bottom - 8) break;
            g.text(line, x, y, INK, 0.8F);
            y += 8;
        }
        // Récompense / contact, lieu.
        int fy = PH - 40;
        dashed(g, x, fy - 4, w);
        if (!doc.reward().isEmpty()) {
            text(g, font, (doc.expulsion() ? "Départ : " : doc.quest() ? "Récompense : " : "Contact : ") + doc.reward(), x, fy, INK, 0.75F);
            fy += 9;
        }
        if (!doc.place().isEmpty()) text(g, font, "Lieu : " + doc.place(), x, fy, INK, 0.75F);
        if (!doc.author().isEmpty()) {
            String by = "Rédigé par " + doc.author();
            text(g, font, by, x + w - (int) (font.width(by) * 0.65F), PH - 12, MUTED, 0.65F);
        }
        if (seal) seal(g, doc.seal());
    }

    /** Sceau de cire : disque un peu irrégulier, bourrelet, creux au centre avec une étoile en relief, reflet en haut à gauche. */
    static void seal(Painter g, int rgb) {
        int r = SEAL_R;
        // Ombre portée.
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dy * dy <= r * r) g.fill(SEAL_X + dx + 1, SEAL_Y + dy + 2, SEAL_X + dx + 2, SEAL_Y + dy + 3, 0x30000000);
            }
        }
        for (int dy = -r - 1; dy <= r + 1; dy++) {
            for (int dx = -r - 1; dx <= r + 1; dx++) {
                double a = Math.atan2(dy, dx);
                // Bord de cire écrasée : rayon qui ondule.
                double edge = r - 0.6 + 0.9 * Math.sin(a * 5 + 1.3) * 0.5 + 0.5 * Math.sin(a * 9 + 0.4) * 0.5;
                double d = Math.sqrt(dx * dx + dy * dy);
                if (d > edge) continue;
                float shade;
                if (d > edge - 1.2) shade = 0.72F;                       // contour
                else if (d > r * 0.62) shade = 1.0F + (float) (-(dx + dy) / (2.0 * r)) * 0.25F;   // bourrelet éclairé en haut à gauche
                else if (d > r * 0.62 - 1.2) shade = 0.7F;                  // creux de l'empreinte
                else shade = 0.86F;
                if (star(dx, dy, r * 0.46)) shade = 1.08F;
                if (dx == -r / 2 && dy == -r / 2 || dx == -r / 2 + 1 && dy == -r / 2) shade = 1.45F;  // reflet
                g.fill(SEAL_X + dx, SEAL_Y + dy, SEAL_X + dx + 1, SEAL_Y + dy + 1, 0xFF000000 | shadeRgb(rgb, shade));
            }
        }
    }

    /** Étoile à cinq branches de rayon {@code rr}. */
    private static boolean star(int dx, int dy, double rr) {
        double d = Math.sqrt(dx * dx + dy * dy);
        if (d < 0.5) return true;
        double a = Math.atan2(dx, -dy);
        double t = Math.abs(((a / (2 * Math.PI / 5)) % 1 + 1) % 1 - 0.5) * 2; // 0 sur une branche, 1 entre deux
        double lim = rr * (1 - 0.55 * t);
        return d <= lim;
    }

    static int shadeRgb(int rgb, float f) {
        int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * f)), gg = Math.min(255, (int) (((rgb >> 8) & 0xFF) * f)),
                b = Math.min(255, (int) ((rgb & 0xFF) * f));
        if (f > 1.3F) { r = (r + 255) / 2; gg = (gg + 255) / 2; b = (b + 255) / 2; }
        return r << 16 | gg << 8 | b;
    }

    private static void text(Painter g, Font font, String s, float x, float y, int color, float scale) {
        g.text(Component.literal(s).getVisualOrderText(), x, y, color, scale);
    }

    private static void dashed(Painter g, int x, int y, int w) {
        for (int k = 0; k < w; k += 4) g.fill(x + k, y, x + Math.min(w, k + 2), y + 1, 0x88000000);
    }

    // ---- documents punaisés sur un tableau ----------------------------------------------------

    private record Text(FormattedCharSequence s, float x, float y, int color, float scale) {}

    private record Entry(ResourceLocation id, DynamicTexture texture, List<Text> texts) {}

    private static int next;
    private static final Map<Documents.Doc, Entry> CACHE = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Documents.Doc, Entry> eldest) {
            if (size() <= 64) return false;
            Minecraft.getInstance().getTextureManager().release(eldest.getValue().id());
            return true;
        }
    };

    private static Entry entry(Documents.Doc doc) {
        return CACHE.computeIfAbsent(doc, d -> {
            NativeImage img = new NativeImage(PW, PH, true);
            List<Text> texts = new ArrayList<>();
            layout(d, Minecraft.getInstance().font, new Painter() {
                @Override
                public void fill(int x0, int y0, int x1, int y1, int argb) {
                    int a = argb >>> 24;
                    for (int y = Math.max(0, y0); y < Math.min(PH, y1); y++) {
                        for (int x = Math.max(0, x0); x < Math.min(PW, x1); x++) {
                            int old = img.getPixelRGBA(x, y);   // ABGR
                            int or = old & 0xFF, og = (old >> 8) & 0xFF, ob = (old >> 16) & 0xFF, oa = old >>> 24;
                            int r = (argb >> 16) & 0xFF, gg = (argb >> 8) & 0xFF, b = argb & 0xFF;
                            int nr = (r * a + or * (255 - a)) / 255, ng = (gg * a + og * (255 - a)) / 255, nb = (b * a + ob * (255 - a)) / 255;
                            int na = Math.max(a, oa);
                            img.setPixelRGBA(x, y, na << 24 | nb << 16 | ng << 8 | nr);
                        }
                    }
                }

                @Override
                public void text(FormattedCharSequence s, float x, float y, int color, float scale) {
                    texts.add(new Text(s, x, y, color, scale));
                }
            });
            DynamicTexture tex = new DynamicTexture(img);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "document_tableau/" + next++);
            Minecraft.getInstance().getTextureManager().register(id, tex);
            return new Entry(id, tex, texts);
        });
    }

    /**
     * Document posé à plat : la feuille va de -halfW..halfW en x et -halfH..halfH en z (haut de la page vers -z),
     * sa surface en y = top, vue du dessus (même repère que les feuilles écrites).
     */
    public static void renderFlat(Documents.Doc doc, PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                                  float halfW, float halfH, float top) {
        Entry e = entry(doc);
        float u = Math.min(halfW * 2 / PW, halfH * 2 / PH);
        float hw = PW * u / 2, hh = PH * u / 2;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(e.id()));
        PoseStack.Pose last = pose.last();
        vertex(vc, last, -hw, top, -hh, 0, 0, light, overlay);
        vertex(vc, last, -hw, top, hh, 0, 1, light, overlay);
        vertex(vc, last, hw, top, hh, 1, 1, light, overlay);
        vertex(vc, last, hw, top, -hh, 1, 0, light, overlay);
        Font font = Minecraft.getInstance().font;
        for (Text t : e.texts()) {
            pose.pushPose();
            pose.translate(-hw + t.x() * u, top + 0.0005F, -hh + t.y() * u);
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            float s = u * t.scale();
            pose.scale(s, -s, s);
            font.drawInBatch(t.s(), 0, 0, t.color(), false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light);
            pose.popPose();
        }
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float u, float v, int light, int overlay) {
        vc.addVertex(pose, x, y, z).setColor(0xFFFFFFFF).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, 0, 1, 0);
    }
}
