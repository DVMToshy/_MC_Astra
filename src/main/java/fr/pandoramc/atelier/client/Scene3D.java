package fr.pandoramc.atelier.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * La scène en 3D d'un mini-jeu : on y pose des {@link Maille}, elle les dessine en perspective avec une lampe, des ombres douces et l'ombre
 * des creux, sur le plan 448×252 de l'écran. Le plan de travail est à y = 0 ; x va de -22 à 22 et z de -11 (fond) à 11 (joueur).
 */
final class Scene3D {
    private static final int OMBRE = 2048, HAUT = 1024;
    private static ShaderInstance LUMIERE;

    /** Les images de travail, partagées par toutes les scènes. */
    private static int large, haut, net, netCouleur, netProfondeur, lisse, lisseImage;
    private static int[] ombre, dessus;

    /** Un modèle posé et la façon de le dessiner. */
    static final class Pose {
        final Maille m;
        final Matrix4f ou;
        final Vector4f teinte = new Vector4f(1), matiere = new Vector4f(0.12F, 0, 0.35F, 0), chaleur = new Vector4f(0), cadre = new Vector4f(0, 0, 1, 1), coupe = new Vector4f(0, 0, 0.5F, 0.1F);
        int masque, brut;
        boolean ombre = true;

        private Pose(Maille m, Matrix4f ou) {
            this.m = m;
            this.ou = ou;
            matiere.w = m.codes ? 1 : 0;
        }

        Pose teinte(float r, float v, float b) {
            teinte.set(r, v, b, teinte.w);
            return this;
        }

        /** Du verre ou un liquide : {@code opaque} de 0 à 1. Dessiné après le reste, sans ombre, dans l'ordre où il est posé. */
        Pose verre(float opaque) {
            teinte.w = opaque;
            ombre = false;
            return this;
        }

        /** Brillance et part de métal, de 0 à 1. */
        Pose matiere(float brillance, float metal) {
            matiere.x = brillance;
            matiere.y = metal;
            return this;
        }

        Pose relief(float force) {
            matiere.z = force;
            return this;
        }

        /** Lueur propre : métal chaud, lampe allumée, survol. */
        Pose lueur(float r, float v, float b, float force) {
            chaleur.set(r, v, b, force);
            return this;
        }

        /** Cette matière recouvre ce qui n'est pas encore travaillé. */
        Pose brut(String image) {
            brut = Maille.image(image);
            coupe.y = 2;
            coupe.w = 1 / 16F;
            return this;
        }

        Pose sansOmbre() {
            ombre = false;
            return this;
        }
    }

    private final List<Pose> poses = new ArrayList<>();
    final Vector3f oeil = new Vector3f(0, 35, 33), cible = new Vector3f(0, -2.6F, -1.4F);
    float fov = 29;
    final Vector4f lampe = new Vector4f(-24, 32, -13, 38), lampeCouleur = new Vector4f(1, 0.66F, 0.38F, 2.5F), ciel = new Vector4f(0.46F, 0.55F, 0.66F, 0.42F);
    /** Un feu dans la scène : sa place et sa force, à redire à chaque image. */
    final Vector4f feu = new Vector4f();
    private final Matrix4f vue = new Matrix4f(), perspective = new Matrix4f(), tout = new Matrix4f(), inverse = new Matrix4f();

    static void filtre(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), ResourceLocation.fromNamespaceAndPath("pandoramc", "etabli"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL), s -> LUMIERE = s);
    }

    Pose pose(Maille m, Matrix4f ou) {
        Pose p = new Pose(m, ou);
        poses.add(p);
        return p;
    }

    Pose pose(String nom, Matrix4f ou) {
        return pose(Maille.de(nom), ou);
    }

    /** À appeler quand la caméra a bougé, avant de viser ou de projeter. */
    void cadrer() {
        vue.setLookAt(oeil, cible, new Vector3f(0, 1, 0));
        perspective.setPerspective((float) Math.toRadians(fov), ForgeScene.W / (float) ForgeScene.H, 1, 200);
        perspective.mul(vue, tout);
        tout.invert(inverse);
    }

    /** Le point de l'écran (448×252) où se voit ce lieu ; le troisième nombre : points d'écran par unité à cette distance. */
    float[] ecran(float x, float y, float z) {
        Vector4f p = tout.transform(new Vector4f(x, y, z, 1));
        float w = Math.max(0.01F, p.w);
        return new float[] {(p.x / w * 0.5F + 0.5F) * ForgeScene.W, (0.5F - p.y / w * 0.5F) * ForgeScene.H, ForgeScene.H / 2F / (float) Math.tan(Math.toRadians(fov / 2)) / w};
    }

    /** Le lieu montré par ce point de l'écran, à la hauteur {@code y}. */
    Vector3f sol(float px, float py, float y) {
        float nx = px / ForgeScene.W * 2 - 1, ny = 1 - py / ForgeScene.H * 2;
        Vector4f a = inverse.transform(new Vector4f(nx, ny, -1, 1)), b = inverse.transform(new Vector4f(nx, ny, 1, 1));
        a.div(a.w);
        b.div(b.w);
        float d = b.y - a.y, k = Math.abs(d) < 1e-5F ? 0 : (y - a.y) / d;
        if (k < 0) k = 1;
        return new Vector3f(Mth.lerp(k, a.x, b.x), y, Mth.lerp(k, a.z, b.z));
    }

    // ---- dessin ----

    private static int profondeur(int taille) {
        int t = TextureUtil.generateTextureId();
        GlStateManager._bindTexture(t);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT24, taille, taille, 0, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (java.nio.ByteBuffer) null);
        bords(GL11.GL_NEAREST);
        return t;
    }

    private static void bords(int filtre) {
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filtre);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filtre);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
    }

    /** Toile pour la profondeur seule : toile, texture. */
    private static int[] toile(int taille) {
        int f = GL30.glGenFramebuffers(), t = profondeur(taille);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, f);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, t, 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
        return new int[] {f, t};
    }

    private static void preparer(int w, int h) {
        if (ombre == null) {
            ombre = toile(OMBRE);
            dessus = toile(HAUT);
        }
        if (w == large && h == haut) return;
        if (net != 0) {
            GlStateManager._glDeleteFramebuffers(net);
            GlStateManager._glDeleteFramebuffers(lisse);
            GlStateManager._glDeleteRenderbuffers(netCouleur);
            GlStateManager._glDeleteRenderbuffers(netProfondeur);
            TextureUtil.releaseTextureId(lisseImage);
        }
        large = w;
        haut = h;
        int points = Math.min(4, GL11.glGetInteger(GL30.GL_MAX_SAMPLES));
        net = GL30.glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, net);
        netCouleur = GL30.glGenRenderbuffers();
        GlStateManager._glBindRenderbuffer(GL30.GL_RENDERBUFFER, netCouleur);
        GL30.glRenderbufferStorageMultisample(GL30.GL_RENDERBUFFER, points, GL11.GL_RGBA8, w, h);
        GlStateManager._glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, netCouleur);
        netProfondeur = GL30.glGenRenderbuffers();
        GlStateManager._glBindRenderbuffer(GL30.GL_RENDERBUFFER, netProfondeur);
        GL30.glRenderbufferStorageMultisample(GL30.GL_RENDERBUFFER, points, GL30.GL_DEPTH_COMPONENT24, w, h);
        GlStateManager._glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_RENDERBUFFER, netProfondeur);
        GlStateManager._glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
        lisse = GL30.glGenFramebuffers();
        lisseImage = TextureUtil.generateTextureId();
        GlStateManager._bindTexture(lisseImage);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
        bords(GL11.GL_LINEAR);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, lisse);
        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, lisseImage, 0);
    }

    /** Dessine tout ce qui a été posé, puis oublie. */
    void rendre(GuiGraphics g) {
        g.flush();
        Matrix4f plan = g.pose().last().pose();
        Vector3f a = plan.transformPosition(0, 0, 0, new Vector3f()), b = plan.transformPosition(ForgeScene.W, ForgeScene.H, 0, new Vector3f());
        double pixels = Minecraft.getInstance().getWindow().getGuiScale();
        int w = Mth.clamp((int) Math.round((b.x - a.x) * pixels), 64, 4096), h = Mth.clamp((int) Math.round((b.y - a.y) * pixels), 36, 2304);
        // graphismes « rapides » : quatre fois moins de points à éclairer
        if (Minecraft.getInstance().options.graphicsMode().get() == GraphicsStatus.FAST) {
            w /= 2;
            h /= 2;
        }
        cadrer();
        RenderSystem.disableScissor();
        preparer(w, h);
        Matrix4f deLampe = new Matrix4f().setPerspective((float) Math.toRadians(74), 1, 8, 110).mul(new Matrix4f().setLookAt(lampe.x, lampe.y, lampe.z, 0, 0, 0, 0, 1, 0));
        Matrix4f duHaut = new Matrix4f().setOrtho(-30, 30, -30, 30, 0, 60).mul(new Matrix4f().setLookAt(0, 45, 0, 0, 0, 0, 0, 0, -1));
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        passe(ombre[0], OMBRE, OMBRE, deLampe, new Matrix4f(), deLampe, duHaut, true);
        passe(dessus[0], HAUT, HAUT, duHaut, new Matrix4f(), deLampe, duHaut, true);
        RenderSystem.setShaderTexture(1, ombre[1]);
        RenderSystem.setShaderTexture(2, dessus[1]);
        passe(net, w, h, perspective, vue, deLampe, duHaut, false);
        VertexBuffer.unbind();
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, net);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, lisse);
        GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        for (int i = 1; i < 5; i++) RenderSystem.setShaderTexture(i, 0);
        RenderSystem.enableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, lisseImage);
        BufferBuilder q = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        q.addVertex(plan, 0, 0, 0).setUv(0, 1);
        q.addVertex(plan, 0, ForgeScene.H, 0).setUv(0, 0);
        q.addVertex(plan, ForgeScene.W, ForgeScene.H, 0).setUv(1, 0);
        q.addVertex(plan, ForgeScene.W, 0, 0).setUv(1, 1);
        BufferUploader.drawWithShader(q.buildOrThrow());
        RenderSystem.depthMask(true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        poses.clear();
        feu.set(0);
        lampeCouleur.w = 2.5F;
    }

    private void passe(int toile, int w, int h, Matrix4f projection, Matrix4f vue, Matrix4f deLampe, Matrix4f duHaut, boolean ombres) {
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, toile);
        GlStateManager._viewport(0, 0, w, h);
        GlStateManager._clearColor(0.012F, 0.010F, 0.009F, 1);
        GlStateManager._clearDepth(1);
        GlStateManager._clear(ombres ? GL11.GL_DEPTH_BUFFER_BIT : GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        ShaderInstance s = LUMIERE;
        if (ombres) {
            RenderSystem.setShaderTexture(1, 0);
            RenderSystem.setShaderTexture(2, 0);
        }
        s.safeGetUniform("LampeMat").set(deLampe);
        s.safeGetUniform("HautMat").set(duHaut);
        s.safeGetUniform("Passe").set(ombres ? 1F : 0F);
        s.safeGetUniform("Lampe").set(lampe);
        s.safeGetUniform("LampeCouleur").set(lampeCouleur);
        s.safeGetUniform("Ciel").set(ciel);
        s.safeGetUniform("Feu").set(feu);
        s.safeGetUniform("Oeil").set(oeil.x, oeil.y, oeil.z, 1F);
        for (Pose p : poses) if (p.teinte.w > 0.99F && (!ombres || p.ombre)) dessiner(p, vue, projection, s);
        if (ombres) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        for (Pose p : poses) if (p.teinte.w <= 0.99F) dessiner(p, vue, projection, s);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private static void dessiner(Pose p, Matrix4f vue, Matrix4f projection, ShaderInstance s) {
        VertexBuffer v = p.m.vbo();
        if (v == null) return;
        RenderSystem.setShaderTexture(0, p.m.image);
        RenderSystem.setShaderTexture(3, p.masque);
        RenderSystem.setShaderTexture(4, p.brut);
        s.safeGetUniform("ModeleMat").set(p.ou);
        s.safeGetUniform("Teinte").set(p.teinte);
        s.safeGetUniform("Matiere").set(p.matiere);
        s.safeGetUniform("Chaleur").set(p.chaleur);
        s.safeGetUniform("Cadre").set(p.cadre);
        s.safeGetUniform("Coupe").set(p.coupe);
        v.drawWithShader(vue, projection, s);
    }
}
