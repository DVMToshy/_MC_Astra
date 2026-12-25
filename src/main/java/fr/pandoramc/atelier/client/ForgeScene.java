package fr.pandoramc.atelier.client;

import java.io.IOException;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;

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
 * Tout ce qui se dessine à la forge et aux autres tables, sur le plan 448×252 de l'écran : décors, lueurs, flammes, outils en 3D,
 * jauges. Les images sont dans textures/gui/atelier/forge/ et metiers/. Les règles du jeu sont dans {@link Forgeage} et {@link Etabli}.
 */
final class ForgeScene {
    static final int W = 448, H = 252;
    /** Inclinaison du plan de travail : la caméra regarde de haut, l'objet est couché. */
    static final float COUCHE = -40;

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

        /** Une bande debout : deux côtés verticaux, une couleur en haut et une en bas. */
        Lot quad(float x0, float haut0, float bas0, float x1, float haut1, float bas1, int cHaut, int cBas, float u0, float v0, float u1, float v1) {
            b.addVertex(m, x0, haut0, 0).setUv(u0, v0).setColor(cHaut);
            b.addVertex(m, x0, bas0, 0).setUv(u0, v1).setColor(cBas);
            b.addVertex(m, x1, bas1, 0).setUv(u1, v1).setColor(cBas);
            b.addVertex(m, x1, haut1, 0).setUv(u1, v0).setColor(cHaut);
            return this;
        }

        /** Un morceau d'une image posée dans {@code cadre} (x, y, large, haut) : quatre coins, dans l'ordre, décalés de (dx, dy). */
        Lot morceau(float[] cadre, float[][] coins, float dx, float dy, int couleur) {
            for (float[] p : coins) b.addVertex(m, p[0] + dx, p[1] + dy, 0).setUv((p[0] - cadre[0]) / cadre[2], (p[1] - cadre[1]) / cadre[3]).setColor(couleur);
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

    static void decor(GuiGraphics g, String nom, float alpha) {
        if (alpha > 0.004F) image(g, nom, W / 2F, H / 2F, W, H, 0, voile(0xFFFFFF, alpha), false);
    }

    static void halo(GuiGraphics g, float x, float y, float large, float haut, int rgb, float force) {
        if (force > 0.004F) image(g, "halo", x, y, large, haut, 0, voile(rgb, force), true);
    }

    static void ombre(GuiGraphics g, float x, float y, float large, float haut, float force) {
        if (force > 0.004F) image(g, "halo", x, y, large, haut, 0, voile(0, force), false);
    }

    /**
     * Dessine seulement sur l'objet qu'on vient de rendre : l'image est placée derrière lui et devant le décor, et ne garde que les
     * points cachés par l'objet.
     */
    static void surLaPiece(GuiGraphics g, Runnable dessin) {
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0, 0, 40);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(516); // GL_GREATER
        dessin.run();
        RenderSystem.depthFunc(515); // GL_LEQUAL
        g.pose().popPose();
    }

    /** Lumière du métal, du froid (0) au blanc (1). */
    static float[] lueur(float chaleur) {
        return degrade(chaleur, new float[][] {{0, 0, 0}, {0.30F, 0.02F, 0}, {0.80F, 0.15F, 0.02F}, {1, 0.45F, 0.09F}, {1, 0.88F, 0.55F}});
    }

    static float[] degrade(float v, float[][] c) {
        float t = Mth.clamp(v, 0, 1) * (c.length - 1);
        int i = Math.min(c.length - 2, (int) t);
        float k = t - i;
        return new float[] {Mth.lerp(k, c[i][0], c[i + 1][0]), Mth.lerp(k, c[i][1], c[i + 1][1]), Mth.lerp(k, c[i][2], c[i + 1][2])};
    }

    // ---- feu ----

    /** Les flammes montent du lit de braises, se tordent et s'éteignent ; {@code devant} : celles qui passent devant la pièce. */
    static void flammes(GuiGraphics g, float force, double t, boolean devant) {
        if (force < 0.12F) return;
        int n = devant ? 7 : 15;
        for (int s = 0; s < 3; s++) {
            Lot lot = new Lot(g, "flamme" + s, true);
            for (int i = s; i < n; i += 3) {
                double c = t * (0.75 + i % 4 * 0.13) + i * 0.618;
                float p = (float) (c % 1), tour = (float) Math.floor(c) * 1.7F + i * 2.4F;
                float x = 224 + (devant ? 120 : 112) * Mth.sin(tour * 1.31F + i) + 5 * Mth.sin((float) (t * 4 % 6283) + i), bas = devant ? 156 : 104 + 26 * (0.5F + 0.5F * Mth.sin(tour * 2.1F));
                float h = (24 + 78 * force) * (devant ? 0.55F : 1) * (0.45F + 0.75F * Mth.sin(p * 2.4F)), w = h * (0.62F - 0.2F * p), a = Mth.sin(p * Mth.PI) * (0.2F + 0.6F * force) * (devant ? 0.6F : 1), angle = 0.12F * Mth.sin((float) (t * 3 % 6283) + i * 2);
                lot.pose(x, bas - h * (0.42F + 0.16F * p), w, h, angle, couleur(new float[] {1, 0.30F + 0.16F * force, 0.05F}, a));
                lot.pose(x, bas - h * (0.30F + 0.12F * p), w * 0.55F, h * 0.62F, angle, couleur(new float[] {1, 0.72F, 0.30F}, a * 0.85F));
            }
            lot.fin();
        }
    }

    /** Ne garde qu'une bande de l'écran, entre deux hauteurs du {@code plan} 448×252. */
    static void clip(GuiGraphics g, Matrix4f plan, float haut, float bas, Runnable r) {
        var a = plan.transformPosition(0, haut, 0, new org.joml.Vector3f());
        var b = plan.transformPosition(W, bas, 0, new org.joml.Vector3f());
        g.flush();
        g.enableScissor(Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
        r.run();
        g.flush();
        g.disableScissor();
    }

    // ---- outils en 3D ----

    interface Modele {
        void dessine(PoseStack ps);
    }

    /** Un modèle en (x, y), {@code taille} points par pixel de modèle, incliné comme le décor. */
    static void outil(GuiGraphics g, float x, float y, float z, float taille, float incline, float clair, Modele m) {
        PoseStack ps = g.pose();
        g.flush();
        ps.pushPose();
        ps.translate(x, y, z);
        ps.scale(16 * taille, -16 * taille, 16 * taille);
        ps.mulPose(Axis.XP.rotationDegrees(incline));
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        RenderSystem.setShaderColor(clair, clair, clair, 1);
        m.dessine(ps);
        g.flush();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        ps.popPose();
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
