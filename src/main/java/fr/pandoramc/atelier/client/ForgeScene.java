package fr.pandoramc.atelier.client;

import java.io.IOException;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;

/**
 * Les images posées par-dessus la scène en 3D des tables et de la forge, sur le plan 448×252 de l'écran : lueurs, jauges, bandeau
 * des étapes (textures/gui/atelier/forge/ et metiers/).
 */
final class ForgeScene {
    static final int W = 448, H = 252;
    /** Le filtre des images normales efface tout ce qui est transparent à plus de 90 % : les halos auraient un bord net. */
    private static ShaderInstance LUEUR;

    private ForgeScene() {
    }

    static void filtre(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), ResourceLocation.fromNamespaceAndPath("pandoramc", "lueur"), DefaultVertexFormat.POSITION_TEX_COLOR), s -> LUEUR = s);
    }

    /** Une image de la forge, ou d'un autre dossier ("metiers/…"). */
    static ResourceLocation texture(String nom) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/atelier/" + (nom.indexOf('/') < 0 ? "forge/" : "") + nom + ".png");
    }

    static int couleur(float[] c, float alpha) {
        return Math.round(255 * Mth.clamp(alpha, 0, 1)) << 24 | Math.round(255 * Mth.clamp(c[0], 0, 1)) << 16 | Math.round(255 * Mth.clamp(c[1], 0, 1)) << 8 | Math.round(255 * Mth.clamp(c[2], 0, 1));
    }

    static int voile(int rgb, float alpha) {
        return Math.round(255 * Mth.clamp(alpha, 0, 1)) << 24 | rgb & 0xFFFFFF;
    }

    // ---- images ----

    /** Plusieurs images de la même texture, envoyées d'un coup ; {@code lumiere} : elles éclairent ce qu'il y a dessous. */
    static final class Lot {
        private final Matrix4f m;
        private final BufferBuilder b;
        private final boolean lumiere;
        private final ResourceLocation tex;

        Lot(GuiGraphics g, String nom, boolean lumiere) {
            this(g, texture(nom), lumiere);
        }

        Lot(GuiGraphics g, ResourceLocation tex, boolean lumiere) {
            g.flush();
            this.m = g.pose().last().pose();
            this.b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            this.lumiere = lumiere;
            this.tex = tex;
        }

        /** Centrée en (x, y), tournée de {@code angle} radians. */
        Lot pose(float x, float y, float w, float h, float angle, int couleur) {
            return pose(x, y, w, h, angle, couleur, 0, 0, 1, 1);
        }

        Lot pose(float x, float y, float w, float h, float angle, int couleur, float u0, float v0, float u1, float v1) {
            float c = Mth.cos(angle), s = Mth.sin(angle), a = w / 2, o = h / 2;
            coin(x, y, -a, -o, c, s, u0, v0, couleur);
            coin(x, y, -a, o, c, s, u0, v1, couleur);
            coin(x, y, a, o, c, s, u1, v1, couleur);
            coin(x, y, a, -o, c, s, u1, v0, couleur);
            return this;
        }

        private void coin(float x, float y, float dx, float dy, float c, float s, float u, float v, int couleur) {
            b.addVertex(m, x + dx * c - dy * s, y + dx * s + dy * c, 0).setUv(u, v).setColor(couleur);
        }

        void fin() {
            MeshData d = b.build();
            if (d == null) return;
            RenderSystem.setShader(() -> LUEUR);
            RenderSystem.setShaderTexture(0, tex);
            RenderSystem.enableBlend();
            if (lumiere) RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            BufferUploader.drawWithShader(d);
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
        }
    }

    static void image(GuiGraphics g, String nom, float x, float y, float w, float h, float angle, int couleur, boolean lumiere) {
        new Lot(g, nom, lumiere).pose(x, y, w, h, angle, couleur).fin();
    }

    static void halo(GuiGraphics g, float x, float y, float large, float haut, int rgb, float force) {
        if (force > 0.004F) image(g, "halo", x, y, large, haut, 0, voile(rgb, force), true);
    }

    static float[] degrade(float v, float[][] c) {
        float t = Mth.clamp(v, 0, 1) * (c.length - 1);
        int i = Math.min(c.length - 2, (int) t);
        float k = t - i;
        return new float[] {Mth.lerp(k, c[i][0], c[i + 1][0]), Mth.lerp(k, c[i][1], c[i + 1][1]), Mth.lerp(k, c[i][2], c[i + 1][2])};
    }

    // ---- jauges et repères ----

    private static final float[][] FEU = {{0.16F, 0.05F, 0.04F}, {0.55F, 0.08F, 0.04F}, {0.88F, 0.30F, 0.06F}, {1, 0.66F, 0.18F}, {1, 0.95F, 0.72F}};
    private static final float[][] VAPEUR = {{0.16F, 0.30F, 0.36F}, {0.36F, 0.58F, 0.66F}, {0.70F, 0.84F, 0.88F}, {0.95F, 0.90F, 0.84F}, {1, 0.32F, 0.20F}};

    /** Jauge en métal riveté à droite de l'écran, avec sa zone verte. */
    static void jauge(GuiGraphics g, float valeur, float de, float a, boolean vapeur, double t) {
        float x = 404, y0 = 45, h = 150, bas = y0 + 138, l = 126;
        valeur = Mth.clamp(valeur, 0, 1);
        boolean bon = valeur >= de && valeur <= a;
        g.fill(395, Math.round(bas - l), 414, Math.round(bas), 0xFF0C0A09);
        for (int i = 0; i < 42; i++) {
            float p = (i + 0.5F) / 42;
            float[] c = degrade(p, vapeur ? VAPEUR : FEU);
            float k = p <= valeur ? 1 : 0.24F;
            Dessin.ligne(g, x - 4.4F, bas - l * p, x + 4.4F, bas - l * p, l / 42 + 0.3F, couleur(new float[] {c[0] * k, c[1] * k, c[2] * k}, 1));
        }
        float bat = 0.5F + 0.5F * Mth.sin((float) (t * 7 % 6283));
        float hz = bas - l * a, bz = bas - l * de;
        Dessin.ligne(g, x, hz, x, bz, 8.8F, voile(Geste.VERT, bon ? 0.22F + 0.2F * bat : 0.16F));
        image(g, "jauge", x, y0 + h / 2, 24, h, 0, 0xFFFFFFFF, false);
        for (int s = -1; s <= 1; s += 2) {
            Dessin.ligne(g, x + s * 5.4F, hz, x + s * 5.4F, bz, 2, 0xFF1E3A16);
            Dessin.ligne(g, x + s * 5.4F, hz, x + s * 5.4F, bz, 1.2F, Geste.VERT);
        }
        Dessin.ligne(g, x - 6, hz, x + 6, hz, 1.2F, Geste.VERT);
        if (de > 0) Dessin.ligne(g, x - 6, bz, x + 6, bz, 1.2F, Geste.VERT);
        if (bon && de > 0) halo(g, x, (hz + bz) / 2, 46, bz - hz + 40, Geste.VERT, 0.35F + 0.15F * bat);
        // l'aiguille
        float y = bas - l * valeur;
        Dessin.ligne(g, x - 6, y, x + 6, y, 2.8F, 0xFF14100C);
        Dessin.ligne(g, x - 5.4F, y, x + 5.4F, y, 1.3F, 0xFFFFF4DC);
        for (int i = 0; i < 6; i++) Dessin.ligne(g, x - 8 - i, y - i * 0.7F, x - 8 - i, y + i * 0.7F + 0.5F, 1.2F, bon ? Geste.VERT : 0xFFFFD9A0);
    }

    /** Un cadran qui se remplit, en haut à droite : part du travail de l'étape déjà faite. */
    static void cadran(GuiGraphics g, float x, float y, String icone, float part, int couleur) {
        Dessin.disque(g, x, y, 14, 0xC00E0B09);
        Dessin.arc(g, x, y, 11, 3, 0, Math.PI * 2, 0xFF3A342E);
        Dessin.arc(g, x, y, 11, 3, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * Mth.clamp(part, 0, 1), Geste.VERT);
        g.flush();
        image(g, icone, x, y, 13, 13, 0, couleur, false);
    }

    /** Un cercle couché sur le plan de travail, avec sa lueur. */
    static void cercle(GuiGraphics g, float x, float y, float r, float trait, int rgb, float force) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, 0);
        ps.scale(1, 0.77F, 1);
        image(g, "onde", 0, 0, r / 0.41F, r / 0.41F, 0, voile(rgb, 0.75F * force), true);
        Dessin.anneau(g, 0, 0, r, trait + 1.6F, voile(0x140C06, 0.5F * force), 0);
        Dessin.anneau(g, 0, 0, r, trait, voile(rgb, force), 0);
        g.flush();
        ps.popPose();
    }

    /** Le bandeau du haut : une icône par étape, puis le nom de celle en cours. */
    static void etapes(GuiGraphics g, String[] icones, String nom, int etape, boolean fini, float neuf, double t) {
        image(g, "bandeau", 224, 17, 260, 26, 0, 0xFFFFFFFF, false);
        float pas = Math.min(34, 232F / icones.length);
        for (int i = 0; i < icones.length; i++) {
            float x = 224 + (i - (icones.length - 1) / 2F) * pas;
            boolean fait = fini || i < etape, ici = !fini && i == etape;
            if (i > 0) Dessin.ligne(g, x - pas + 10, 17, x - 10, 17, 1.4F, fait || ici ? 0xC08EE070 : 0x50FFFFFF);
            g.flush();
            if (ici) halo(g, x, 17, 44, 44, 0xFF8A20, 0.62F + 0.14F * Mth.sin((float) (t * 4 % 6283)));
            float l = 15 + (ici ? 3 + 9 * neuf : 0);
            image(g, icones[i], x + 0.6F, 17.9F, l, l, 0, 0xC00A0806, false);
            image(g, icones[i], x, 17, l, l, 0, fait ? Geste.VERT : ici ? 0xFFFFD48A : 0xFF8A857C, false);
        }
        Font font = Minecraft.getInstance().font;
        Component c = Ui.modernBold(fini ? "Pièce terminée" : "Étape " + (etape + 1) + " : " + nom);
        int w = font.width(c), x = Math.round(224 - w / 2F);
        g.fill(x - 7, 31, x + w + 7, 43, 0xB00C0A09);
        g.drawString(font, c, x, 33, 0xFFFFE0A8, false);
        g.flush();
    }
}
