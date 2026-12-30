package fr.pandoramc.mob.client;

import java.util.Arrays;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * La vraie forme d'un corps à l'écran. On le redessine sans l'afficher, on garde ses faces, et pour chaque
 * colonne on note où il commence et où il finit. Marche pour n'importe quel mob, quelle que soit sa pose.
 */
final class Silhouette {
    private static final int COLONNES = 64;
    /** Une colonne fait partie du tronc si elle a au moins cette part de l'épaisseur médiane (sans museau, queue ni bois). */
    private static final float TRONC = 0.7F;

    private final float gauche, pas;
    private final float[] haut = new float[COLONNES], bas = new float[COLONNES];
    private int tronc0, tronc1;

    private Silhouette(float gauche, float largeur) {
        this.gauche = gauche;
        this.pas = largeur / COLONNES;
    }

    /** {@code projection} : du repère de la caméra à l'écran. Null si le corps n'est pas (entièrement) devant la caméra. */
    static Silhouette de(LivingEntity corps, Vec3 place, Matrix4f projection, float partial, float ecranL, float ecranH) {
        Faces faces = new Faces();
        PoseStack stack = new PoseStack();
        stack.translate(place.x, place.y, place.z);
        Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(corps)
                .render(corps, corps.getViewYRot(partial), partial, stack, type -> faces, LightTexture.FULL_BRIGHT);
        int n = faces.n / 12 * 4;
        if (n == 0) return null;
        float[] x = new float[n], y = new float[n];
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        Vector4f v = new Vector4f();
        for (int i = 0; i < n; i++) {
            projection.transform(v.set(faces.points[i * 3], faces.points[i * 3 + 1], faces.points[i * 3 + 2], 1F));
            if (v.w <= 0.05F) return null;
            x[i] = (v.x / v.w + 1) / 2 * ecranL;
            y[i] = (1 - v.y / v.w) / 2 * ecranH;
            min = Math.min(min, x[i]);
            max = Math.max(max, x[i]);
        }
        if (max - min < 1F) return null;
        Silhouette s = new Silhouette(min, max - min);
        s.remplit(x, y);
        return s;
    }

    private void remplit(float[] x, float[] y) {
        int faces = x.length / 4;
        float[][] traits = new float[COLONNES][];
        int[] nb = new int[COLONNES];
        for (int f = 0; f < faces; f++) {
            float a = Float.MAX_VALUE, b = -Float.MAX_VALUE;
            for (int i = f * 4; i < f * 4 + 4; i++) {
                a = Math.min(a, x[i]);
                b = Math.max(b, x[i]);
            }
            int c1 = Math.min(COLONNES - 1, (int) ((b - gauche) / pas));
            for (int c = Math.max(0, (int) ((a - gauche) / pas)); c <= c1; c++) {
                float cx = gauche + (c + 0.5F) * pas, h = Float.MAX_VALUE, l = -Float.MAX_VALUE;
                for (int i = 0; i < 4; i++) {
                    int p = f * 4 + i, q = f * 4 + (i + 1) % 4;
                    if (x[p] > cx == x[q] > cx) continue;
                    float yy = y[p] + (cx - x[p]) / (x[q] - x[p]) * (y[q] - y[p]);
                    h = Math.min(h, yy);
                    l = Math.max(l, yy);
                }
                if (h > l) continue;
                if (traits[c] == null) traits[c] = new float[32];
                else if (nb[c] * 2 == traits[c].length) traits[c] = Arrays.copyOf(traits[c], nb[c] * 4);
                traits[c][nb[c] * 2] = h;
                traits[c][nb[c]++ * 2 + 1] = l;
            }
        }
        float[] epaisseurs = new float[COLONNES];
        for (int c = 0; c < COLONNES; c++) {
            if (nb[c] > 0) plusLong(c, traits[c], nb[c]);
            epaisseurs[c] = bas[c] - haut[c];
        }
        // La médiane plutôt que le maximum : une patte allongée ne doit pas compter pour l'épaisseur du corps.
        Arrays.sort(epaisseurs);
        float epais = Math.max(0.01F, epaisseurs[COLONNES / 2]);
        // Le tronc : la plus longue suite de colonnes épaisses.
        for (int c = 0, debut = -1; c <= COLONNES; c++) {
            boolean dedans = c < COLONNES && bas[c] - haut[c] >= epais * TRONC;
            if (dedans && debut < 0) debut = c;
            if (!dedans && debut >= 0) {
                if (c - 1 - debut >= tronc1 - tronc0) {
                    tronc0 = debut;
                    tronc1 = c - 1;
                }
                debut = -1;
            }
        }
    }

    /** Le plus long morceau plein d'une colonne (on ignore le vide entre deux pattes, par exemple). */
    private void plusLong(int c, float[] t, int n) {
        long[] ordre = new long[n];
        for (int i = 0; i < n; i++) ordre[i] = ((long) (t[i * 2] * 64) << 16) | i;
        Arrays.sort(ordre);
        float h = 0, b = -1;
        for (int k = 0; k < n; k++) {
            int i = (int) (ordre[k] & 0xFFFF);
            if (k == 0 || t[i * 2] > b + 0.5F) {
                h = t[i * 2];
                b = t[i * 2 + 1];
            } else b = Math.max(b, t[i * 2 + 1]);
            if (b - h > bas[c] - haut[c]) {
                haut[c] = h;
                bas[c] = b;
            }
        }
    }

    /** Un point du tronc : {@code f} de 0 (à gauche) à 1 (à droite). */
    float x(float f) {
        return gauche + (tronc0 + f * (tronc1 - tronc0 + 1)) * pas;
    }

    float haut(float x) {
        return haut[colonne(x)];
    }

    float bas(float x) {
        return bas[colonne(x)];
    }

    private int colonne(float x) {
        return Math.clamp((int) ((x - gauche) / pas), tronc0, tronc1);
    }

    interface Bande {
        void dessine(int x0, int y0, int x1, int y1);
    }

    /** Tout le corps, en fines bandes verticales. */
    void bandes(Bande bande) {
        for (int c = 0; c < COLONNES; c++) {
            if (bas[c] > haut[c]) bande.dessine(Math.round(gauche + c * pas), Math.round(haut[c]), Math.round(gauche + (c + 1) * pas), Math.round(bas[c]));
        }
    }

    /** Garde la place des points et oublie le reste. */
    private static final class Faces implements VertexConsumer {
        float[] points = new float[12_000];
        int n = 0;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (n + 3 > points.length) points = Arrays.copyOf(points, points.length * 2);
            points[n++] = x;
            points[n++] = y;
            points[n++] = z;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }
}
