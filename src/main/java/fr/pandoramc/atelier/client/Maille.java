package fr.pandoramc.atelier.client;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Un modèle en triangles des mini-jeux des tables (outil, établi, pièce, corde…), dessiné par {@link Scene3D}. Repère : x à droite, y en
 * haut, z vers le joueur ; une unité = un pixel de modèle. Les fichiers mailles/&lt;nom&gt;.bin et textures/mailles/&lt;nom&gt;.png sortent
 * des générateurs du projet : la transparence de leur image y donne la matière (voir le programme etabli.fsh).
 */
final class Maille implements AutoCloseable {
    private static final Map<String, Maille> FICHIERS = new HashMap<>();
    private static final Map<String, Integer> IMAGES = new HashMap<>();

    /** Sommets : x, y, z, u, v, couleur (bits), nx, ny, nz ; trois par triangle. */
    private static final int PAS = 9;
    private float[] s = new float[PAS * 96];
    private int n;
    private VertexBuffer vbo;
    private boolean change = true;
    private final boolean mobile;
    /** Texture (identifiant OpenGL) ; codes de matière dans sa transparence. */
    int image;
    boolean codes;
    private ResourceLocation texture;
    final Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);

    /** {@code mobile} : refaite à chaque image (corde, fil). */
    Maille(int image, boolean codes, boolean mobile) {
        this.image = image;
        this.codes = codes;
        this.mobile = mobile;
    }

    /** Un modèle du mod, gardé en mémoire. */
    static Maille de(String nom) {
        return FICHIERS.computeIfAbsent(nom, Maille::lire);
    }

    /** Une image de textures/mailles/, avec ses réductions : lisse de près comme de loin. */
    static int image(String nom) {
        return IMAGES.computeIfAbsent(nom, k -> {
            try (var in = Minecraft.getInstance().getResourceManager().open(ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/mailles/" + k + ".png")); NativeImage img = NativeImage.read(in)) {
                return envoyer(img, true);
            } catch (IOException e) {
                throw new IllegalStateException("Image de modèle illisible : " + k, e);
            }
        });
    }

    static int envoyer(NativeImage img, boolean repete) {
        int id = TextureUtil.generateTextureId(), niveaux = 5;
        TextureUtil.prepareImage(id, niveaux, img.getWidth(), img.getHeight());
        img.upload(0, 0, 0, 0, 0, img.getWidth(), img.getHeight(), true, false);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        int bord = repete ? GL11.GL_REPEAT : GL30.GL_CLAMP_TO_EDGE;
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, bord);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, bord);
        return id;
    }

    /** Les ressources ont changé : tout sera relu. */
    static void oublier() {
        RenderSystem.assertOnRenderThread();
        FICHIERS.values().forEach(Maille::close);
        FICHIERS.clear();
        IMAGES.values().forEach(TextureUtil::releaseTextureId);
        IMAGES.clear();
    }

    private static Maille lire(String nom) {
        try (var in = new DataInputStream(new java.io.BufferedInputStream(Minecraft.getInstance().getResourceManager().open(ResourceLocation.fromNamespaceAndPath("pandoramc", "mailles/" + nom + ".bin"))))) {
            in.readInt();
            int nv = in.readInt(), ni = in.readInt();
            float[] lo = {in.readFloat(), in.readFloat(), in.readFloat()}, hi = {in.readFloat(), in.readFloat(), in.readFloat()};
            float[] p = new float[nv * 3], q = new float[nv * 3], uv = new float[nv * 2];
            for (int i = 0; i < p.length; i++) p[i] = lo[i % 3] + in.readUnsignedShort() / 65535F * (hi[i % 3] - lo[i % 3]);
            for (int i = 0; i < q.length; i++) q[i] = in.readByte() / 127F;
            for (int i = 0; i < uv.length; i++) uv[i] = in.readUnsignedShort() / 65535F;
            Maille m = new Maille(image(nom), true, false);
            m.texture = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/mailles/" + nom + ".png");
            for (int i = 0; i < ni; i++) {
                int k = nv < 65536 ? in.readUnsignedShort() : in.readInt();
                m.sommet(p[k * 3], p[k * 3 + 1], p[k * 3 + 2], uv[k * 2], uv[k * 2 + 1], -1, q[k * 3], q[k * 3 + 1], q[k * 3 + 2]);
            }
            return m;
        } catch (IOException e) {
            throw new IllegalStateException("Modèle illisible : " + nom, e);
        }
    }

    // ---- construction ----

    void vider() {
        n = 0;
        change = true;
        min.set(Float.MAX_VALUE);
        max.set(-Float.MAX_VALUE);
    }

    boolean vide() {
        return n == 0;
    }

    int sommets() {
        return n;
    }

    void sommet(float x, float y, float z, float u, float v, int argb, float nx, float ny, float nz) {
        if ((n + 1) * PAS > s.length) s = java.util.Arrays.copyOf(s, s.length * 2);
        int i = n++ * PAS;
        s[i] = x;
        s[i + 1] = y;
        s[i + 2] = z;
        s[i + 3] = u;
        s[i + 4] = v;
        s[i + 5] = Float.intBitsToFloat(argb & 0xFEFFFFFF);
        s[i + 6] = nx;
        s[i + 7] = ny;
        s[i + 8] = nz;
        min.min(new Vector3f(x, y, z));
        max.max(new Vector3f(x, y, z));
        change = true;
    }

    /** Quatre coins dans l'ordre, une normale. {@code uv} : u0, v0, u1, v1. */
    void face(Vector3f a, Vector3f b, Vector3f c, Vector3f d, Vector3f no, float[] uv) {
        sommet(a.x, a.y, a.z, uv[0], uv[1], -1, no.x, no.y, no.z);
        sommet(b.x, b.y, b.z, uv[2], uv[1], -1, no.x, no.y, no.z);
        sommet(c.x, c.y, c.z, uv[2], uv[3], -1, no.x, no.y, no.z);
        sommet(a.x, a.y, a.z, uv[0], uv[1], -1, no.x, no.y, no.z);
        sommet(c.x, c.y, c.z, uv[2], uv[3], -1, no.x, no.y, no.z);
        sommet(d.x, d.y, d.z, uv[0], uv[3], -1, no.x, no.y, no.z);
    }

    /** Un pavé dont la texture suit les faces, {@code k} répétitions par unité. */
    Maille pave(float x0, float y0, float z0, float x1, float y1, float z1, float k) {
        Vector3f[] c = new Vector3f[8];
        for (int i = 0; i < 8; i++) c[i] = new Vector3f((i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1);
        float w = (x1 - x0) * k, h = (y1 - y0) * k, d = (z1 - z0) * k, u = x0 * k, v = z0 * k;
        face(c[2], c[3], c[7], c[6], new Vector3f(0, 1, 0), new float[] {u, v, u + w, v + d});
        face(c[0], c[1], c[5], c[4], new Vector3f(0, -1, 0), new float[] {u, v, u + w, v + d});
        face(c[4], c[5], c[7], c[6], new Vector3f(0, 0, 1), new float[] {u, 0, u + w, h});
        face(c[0], c[1], c[3], c[2], new Vector3f(0, 0, -1), new float[] {u, 0, u + w, h});
        face(c[0], c[4], c[6], c[2], new Vector3f(-1, 0, 0), new float[] {v, 0, v + d, h});
        face(c[1], c[5], c[7], c[3], new Vector3f(1, 0, 0), new float[] {v, 0, v + d, h});
        return this;
    }

    /** Un tube rond le long d'une ligne de points (corde, fil, câble), refait à chaque appel ; {@code k} : longueur de texture par unité. */
    Maille tube(List<Vector3f> pts, float r, int cotes, float k) {
        vider();
        int m = pts.size();
        if (m < 2) return this;
        List<Vector3f[]> ronds = new ArrayList<>();
        float[] l = new float[m];
        Vector3f u = null;
        for (int i = 0; i < m; i++) {
            Vector3f t = new Vector3f(pts.get(Math.min(m - 1, i + 1))).sub(pts.get(Math.max(0, i - 1)));
            if (t.lengthSquared() < 1e-9F) t.set(1, 0, 0);
            t.normalize();
            if (u == null) u = Math.abs(t.y) < 0.9F ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
            u = new Vector3f(u).sub(new Vector3f(t).mul(u.dot(t)));
            if (u.lengthSquared() < 1e-6F) u = new Vector3f(t.z, t.x, t.y).cross(t);
            u.normalize();
            Vector3f w = new Vector3f(t).cross(u);
            Vector3f[] c = new Vector3f[cotes + 1];
            for (int j = 0; j <= cotes; j++) {
                double a = Math.PI * 2 * j / cotes;
                c[j] = new Vector3f(u).mul((float) Math.cos(a)).add(new Vector3f(w).mul((float) Math.sin(a)));
            }
            ronds.add(c);
            if (i > 0) l[i] = l[i - 1] + pts.get(i).distance(pts.get(i - 1));
        }
        for (int i = 1; i < m; i++) for (int j = 0; j < cotes; j++) {
            Vector3f a = pts.get(i - 1), b = pts.get(i);
            Vector3f[] p = ronds.get(i - 1), q = ronds.get(i);
            float v0 = j / (float) cotes, v1 = (j + 1) / (float) cotes, u0 = l[i - 1] * k, u1 = l[i] * k;
            bord(a, p[j], r, u0, v0);
            bord(b, q[j], r, u1, v0);
            bord(b, q[j + 1], r, u1, v1);
            bord(a, p[j], r, u0, v0);
            bord(b, q[j + 1], r, u1, v1);
            bord(a, p[j + 1], r, u0, v1);
        }
        return this;
    }

    private void bord(Vector3f c, Vector3f d, float r, float u, float v) {
        sommet(c.x + d.x * r, c.y + d.y * r, c.z + d.z * r, u, v, -1, d.x, d.y, d.z);
    }

    /** Le point le plus haut du modèle à la verticale de (x, z), 0 s'il n'y a rien. */
    float hauteur(float x, float z) {
        float h = 0;
        for (int i = 0; i < n * PAS; i += PAS * 3) {
            float ax = s[i], az = s[i + 2], bx = s[i + PAS] - ax, bz = s[i + PAS + 2] - az, cx = s[i + 2 * PAS] - ax, cz = s[i + 2 * PAS + 2] - az, aire = bx * cz - bz * cx;
            if (Math.abs(aire) < 1e-5F) continue;
            float u = ((x - ax) * cz - (z - az) * cx) / aire, v = ((z - az) * bx - (x - ax) * bz) / aire;
            if (u >= 0 && v >= 0 && u + v <= 1) h = Math.max(h, s[i + 1] + u * (s[i + PAS + 1] - s[i + 1]) + v * (s[i + 2 * PAS + 1] - s[i + 1]));
        }
        return h;
    }

    /** Un ruban plat posé le long d'une ligne (trait de crayon, coulure). */
    Maille ruban(List<Vector3f> pts, float large) {
        int m = pts.size();
        for (int i = 1; i < m; i++) {
            Vector3f a = pts.get(i - 1), b = pts.get(i), d = new Vector3f(b).sub(a);
            float l = (float) Math.hypot(d.x, d.z);
            if (l < 1e-4F) continue;
            float nx = -d.z / l * large / 2, nz = d.x / l * large / 2;
            face(new Vector3f(a.x + nx, a.y, a.z + nz), new Vector3f(b.x + nx, b.y, b.z + nz), new Vector3f(b.x - nx, b.y, b.z - nz), new Vector3f(a.x - nx, a.y, a.z - nz), new Vector3f(0, 1, 0), new float[] {0, 0, 1, 1});
        }
        return this;
    }

    /** La même forme, habillée d'une matière qui suit ses faces. */
    Maille enMatiere(int image) {
        Maille m = new Maille(image, false, false);
        for (int i = 0; i < n * PAS; i += PAS) {
            float x = s[i], y = s[i + 1], z = s[i + 2], nx = Math.abs(s[i + 6]), ny = Math.abs(s[i + 7]), nz = Math.abs(s[i + 8]);
            boolean haut = ny >= nx && ny >= nz, cote = !haut && nx > nz;
            m.sommet(x, y, z, (cote ? z : x) / 16, (haut ? z : y) / 16, -1, s[i + 6], s[i + 7], s[i + 8]);
        }
        return m;
    }

    // ---- dessin ----

    /** Prête à dessiner ; {@code null} si elle est vide. */
    VertexBuffer vbo() {
        if (n == 0) return null;
        if (vbo == null) vbo = new VertexBuffer(mobile ? VertexBuffer.Usage.DYNAMIC : VertexBuffer.Usage.STATIC);
        vbo.bind();
        if (change) {
            change = false;
            try (ByteBufferBuilder memoire = new ByteBufferBuilder(n * DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL.getVertexSize() + 64)) {
                BufferBuilder b = new BufferBuilder(memoire, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
                for (int i = 0; i < n * PAS; i += PAS) b.addVertex(s[i], s[i + 1], s[i + 2]).setUv(s[i + 3], s[i + 4]).setColor(Float.floatToRawIntBits(s[i + 5]) | 0x01000000).setNormal(s[i + 6], s[i + 7], s[i + 8]);
                MeshData d = b.buildOrThrow();
                vbo.upload(d);
            }
        }
        return vbo;
    }

    /** Dans le monde, avec la lumière du jeu : l'outil dans la main d'un personnage. Une unité = un pixel de modèle. */
    void dessiner(PoseStack ps, MultiBufferSource buffers, int light) {
        VertexConsumer b = buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
        PoseStack.Pose p = ps.last();
        for (int i = 0; i < n; i++) {
            coin(b, p, i * PAS, light);
            // ce rendu veut des quadrilatères : le dernier coin du triangle compte deux fois
            if (i % 3 == 2) coin(b, p, i * PAS, light);
        }
    }

    private void coin(VertexConsumer b, PoseStack.Pose p, int i, int light) {
        b.addVertex(p, s[i] / 16, s[i + 1] / 16, s[i + 2] / 16).setColor(-1).setUv(s[i + 3], s[i + 4]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, s[i + 6], s[i + 7], s[i + 8]);
    }

    @Override
    public void close() {
        if (vbo != null) vbo.close();
        vbo = null;
        change = true;
    }
}
