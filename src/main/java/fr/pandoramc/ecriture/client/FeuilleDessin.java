package fr.pandoramc.ecriture.client;

import java.util.LinkedHashMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.ecriture.Feuille;
import fr.pandoramc.ecriture.Usure;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Dessin d'une feuille : couleurs des encres, police manuscrite, images en cache pour les feuilles punaisées. */
public final class FeuilleDessin {
    public static final ResourceLocation FONT = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "crayon");
    /** Taille du texte : 1 unité de police = TEXT points de l'image ; LINE = hauteur d'une ligne en points. */
    public static final float TEXT = 0.55F;
    public static final int LINE = 6;
    /** Couleurs (ARGB) : crayon gris graphite, stylo encre bleue. */
    public static final int GRAPHITE = 0xFF505158, ENCRE = 0xFF1F3A8F;

    private FeuilleDessin() {}

    public static int color(int ink) {
        return ink == Feuille.STYLO ? ENCRE : GRAPHITE;
    }

    public static Component styled(String text) {
        return Component.literal(text).withStyle(s -> s.withFont(FONT));
    }

    /** Largeur d'un texte, en points de l'image. */
    public static float width(Font font, String text) {
        return font.width(styled(text)) * TEXT;
    }

    static int abgr(int argb) {
        int a = argb >>> 24, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        return a << 24 | b << 16 | g << 8 | r;
    }

    /** Feuille usée (papier + encre) dans l'image : alpha 0 là où c'est déchiré. */
    static void fillSheet(NativeImage img, int[] paper, byte[] px, int seed, int usure) {
        int[] argb = Usure.compose(paper, px, seed, usure);
        for (int y = 0; y < Feuille.H; y++) {
            for (int x = 0; x < Feuille.W; x++) img.setPixelRGBA(x, y, abgr(argb[y * Feuille.W + x]));
        }
    }

    static void fill(NativeImage img, byte[] px) {
        for (int y = 0; y < Feuille.H; y++) {
            for (int x = 0; x < Feuille.W; x++) {
                byte v = px[y * Feuille.W + x];
                img.setPixelRGBA(x, y, v == Feuille.VIDE ? 0 : abgr(color(v)));
            }
        }
    }

    // ---- feuilles dans le monde (tableaux) ----

    private record Entry(ResourceLocation id, DynamicTexture texture) {}

    private static int next;
    private static final Map<Feuille, Entry> CACHE = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Feuille, Entry> eldest) {
            if (size() <= 96) return false;
            Minecraft.getInstance().getTextureManager().release(eldest.getValue().id());
            return true;
        }
    };

    private static ResourceLocation texture(Feuille f) {
        return CACHE.computeIfAbsent(f, k -> {
            NativeImage img = new NativeImage(Feuille.W, Feuille.H, true);
            // Vue de loin, la feuille fait quelques pixels à l'écran : traits épaissis pour qu'on voie encore ce qu'il y a dessus.
            byte[] bold = thicken(k.pixels());
            if (k.seed() != 0) fillSheet(img, Usure.paper(k.seed(), k.usure()), bold, k.seed(), k.usure());
            else {
                // Feuille neuve : papier uni (même teinte que le modèle de la feuille) sous l'écrit.
                fill(img, bold);
                for (int y = 0; y < Feuille.H; y++) {
                    for (int x = 0; x < Feuille.W; x++) {
                        if (img.getPixelRGBA(x, y) == 0) img.setPixelRGBA(x, y, abgr(0xFFE3D5AC));
                    }
                }
            }
            DynamicTexture tex = new DynamicTexture(img);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "feuille_dessin/" + next++);
            Minecraft.getInstance().getTextureManager().register(id, tex);
            return new Entry(id, tex);
        }).id();
    }

    /** Chaque trait déborde d'un point à droite et en bas (l'encre garde la priorité sur le crayon). */
    static byte[] thicken(byte[] px) {
        byte[] out = px.clone();
        for (int y = 0; y < Feuille.H; y++) {
            for (int x = 0; x < Feuille.W; x++) {
                byte v = px[y * Feuille.W + x];
                if (v == Feuille.VIDE) continue;
                for (int[] d : new int[][] {{1, 0}, {0, 1}, {1, 1}}) {
                    int nx = x + d[0], ny = y + d[1];
                    if (nx >= Feuille.W || ny >= Feuille.H) continue;
                    int i = ny * Feuille.W + nx;
                    if (out[i] == Feuille.VIDE || v == Feuille.STYLO) out[i] = v;
                }
            }
        }
        return out;
    }

    /**
     * Dessine le contenu sur une feuille posée à plat : repère où la feuille va de -halfW..halfW en x,
     * -halfH..halfH en z (haut de la page vers -z), sa surface en y = top, vue du dessus.
     */
    public static void renderFlat(Feuille f, PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                                  float halfW, float halfH, float top) {
        {
            VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(texture(f)));
            PoseStack.Pose last = pose.last();
            float y = top;
            vertex(vc, last, -halfW, y, -halfH, 0, 0, light, overlay);
            vertex(vc, last, -halfW, y, halfH, 0, 1, light, overlay);
            vertex(vc, last, halfW, y, halfH, 1, 1, light, overlay);
            vertex(vc, last, halfW, y, -halfH, 1, 0, light, overlay);
        }
        if (f.notes().isEmpty()) return;
        Font font = Minecraft.getInstance().font;
        float unit = halfW * 2 / Feuille.W;       // taille d'un point de l'image
        for (Feuille.Note n : f.notes()) {
            pose.pushPose();
            pose.translate(-halfW + n.x() * unit, top + 0.0005F, -halfH + n.y() * unit);
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            float s = unit * TEXT;
            pose.scale(s, -s, s);
            font.drawInBatch(styled(n.text()), 0, 0, color(n.ink()), false, pose.last().pose(), buffers,
                    Font.DisplayMode.POLYGON_OFFSET, 0, light);
            pose.popPose();
        }
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float u, float v, int light, int overlay) {
        vc.addVertex(pose, x, y, z).setColor(0xFFFFFFFF).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, 0, 1, 0);
    }
}
