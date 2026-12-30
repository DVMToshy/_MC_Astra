package fr.pandoramc.mob.client;

import java.util.Arrays;

import org.joml.Intersectionf;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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
    private final Faces faces;
    private final Matrix4f retour;
    private final float ecranL, ecranH;

    private Silhouette(float gauche, float largeur, Faces faces, Matrix4f projection, float ecranL, float ecranH) {
        this.faces = faces;
        this.retour = new Matrix4f(projection).invert();
        this.ecranL = ecranL;
        this.ecranH = ecranH;
        this.gauche = gauche;
        this.pas = largeur / COLONNES;
    }

    /** {@code projection} : du repère de la caméra à l'écran. Null si on ne voit pas le corps. De tout près, on ne garde que ce qui est à l'écran. */
    static Silhouette de(LivingEntity corps, Vec3 place, Matrix4f projection, float partial, float ecranL, float ecranH) {
        Faces faces = faces(corps, place, partial);
        int n = faces.n / 12 * 4;
        if (n == 0) return null;
        float[] x = new float[n], y = new float[n];
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        Vector4f v = new Vector4f();
        for (int i = 0; i < n; i++) {
            projection.transform(v.set(faces.points[i * 3], faces.points[i * 3 + 1], faces.points[i * 3 + 2], 1F));
            if (v.w <= 0.05F) {
                x[i] = Float.NaN;
                continue;
            }
            x[i] = (v.x / v.w + 1) / 2 * ecranL;
            y[i] = (1 - v.y / v.w) / 2 * ecranH;
            min = Math.min(min, x[i]);
            max = Math.max(max, x[i]);
        }
        min = Math.max(min, 0);
        max = Math.min(max, ecranL);
        if (max - min < 1F) return null;
        Silhouette s = new Silhouette(min, max - min, faces, projection, ecranL, ecranH);
        s.remplit(x, y);
        return s;
    }

    static Faces faces(LivingEntity corps, Vec3 place, float partial) {
        Faces faces = new Faces();
        redessine(corps, place, partial, type -> faces, LightTexture.FULL_BRIGHT);
        return faces;
    }

    /** Vrai pendant qu'on redessine un corps sans l'afficher. */
    static boolean enCours = false;

    /** Redessine le corps debout, puis basculé sur le flanc à cette hauteur : ses pattes restent bien droites. NaN : tel qu'il est tombé. */
    static float flanc = Float.NaN;

    static void redessine(LivingEntity corps, Vec3 place, float partial, MultiBufferSource buffers, int lum) {
        PoseStack stack = new PoseStack();
        stack.translate(place.x, place.y, place.z);
        int mort = corps.deathTime;
        if (!Float.isNaN(flanc)) {
            stack.translate(0, flanc, 0);
            stack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90));
            corps.deathTime = 0;
        }
        enCours = true;
        try {
            Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(corps).render(corps, corps.getViewYRot(partial), partial, stack, buffers, lum);
        } finally {
            enCours = false;
            corps.deathTime = mort;
        }
    }

    /** Le milieu du corps couché, et le vide au sol entre sa peau et le joueur, en blocs (0 = il est dessus). */
    record Place(Vec3 milieu, double ecart) {}

    /** Mesuré sur la vraie peau : un corps couché sur le flanc dépasse beaucoup de sa boîte. Null si on ne sait pas. */
    static Place place(LivingEntity corps, Player joueur) {
        Faces faces;
        try {
            faces = faces(corps, corps.position().subtract(joueur.position()), 1F);
        } catch (RuntimeException e) {
            return null;
        }
        float[] p = faces.points;
        if (faces.n < 12) return null;
        float x0 = Float.MAX_VALUE, y0 = x0, z0 = x0, x1 = -x0, y1 = -x0, z1 = -x0;
        double pres = Double.MAX_VALUE;
        for (int q = 0; q + 12 <= faces.n; q += 12) {
            boolean gauche = false, droite = false;
            for (int i = 0; i < 4; i++) {
                int a = q + i * 3, b = q + (i + 1) % 4 * 3;
                x0 = Math.min(x0, p[a]);
                x1 = Math.max(x1, p[a]);
                y0 = Math.min(y0, p[a + 1]);
                y1 = Math.max(y1, p[a + 1]);
                z0 = Math.min(z0, p[a + 2]);
                z1 = Math.max(z1, p[a + 2]);
                double dx = p[b] - p[a], dz = p[b + 2] - p[a + 2], l = dx * dx + dz * dz;
                double t = l < 1.0E-9 ? 0 : Math.clamp(-(p[a] * dx + p[a + 2] * dz) / l, 0, 1);
                pres = Math.min(pres, Math.hypot(p[a] + dx * t, p[a + 2] + dz * t));
                double cote = p[a] * dz - p[a + 2] * dx;
                gauche |= cote > 1.0E-6;
                droite |= cote < -1.0E-6;
            }
            // Il a les pieds sous cette face.
            if (gauche != droite) pres = 0;
        }
        return new Place(joueur.position().add((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2), Math.max(0, pres - joueur.getBbWidth() / 2));
    }

    private void remplit(float[] x, float[] y) {
        int faces = x.length / 4;
        float[][] traits = new float[COLONNES][];
        int[] nb = new int[COLONNES];
        for (int f = 0; f < faces; f++) {
            float a = Float.MAX_VALUE, b = -Float.MAX_VALUE;
            boolean derriere = false;
            for (int i = f * 4; i < f * 4 + 4; i++) {
                derriere |= Float.isNaN(x[i]);
                a = Math.min(a, x[i]);
                b = Math.max(b, x[i]);
            }
            if (derriere || b < gauche) continue;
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
        // De tout près, la ligne de coupe doit rester à l'écran, au-dessus de la barre d'action.
        float marge = ecranL * 0.14F, plafond = ecranH * 0.08F, plancher = ecranH * 0.68F;
        // La médiane plutôt que le maximum : une patte allongée ne doit pas compter pour l'épaisseur du corps.
        Arrays.sort(epaisseurs);
        float epais = Math.max(0.01F, epaisseurs[COLONNES / 2]);
        // Le tronc : la plus longue suite de colonnes épaisses.
        for (int c = 0, debut = -1; c <= COLONNES; c++) {
            boolean dedans = c < COLONNES && bas[c] - haut[c] >= epais * TRONC
                    && gauche + c * pas >= marge && gauche + (c + 1) * pas <= ecranL - marge;
            if (dedans && debut < 0) debut = c;
            if (!dedans && debut >= 0) {
                if (c - 1 - debut >= tronc1 - tronc0) {
                    tronc0 = debut;
                    tronc1 = c - 1;
                }
                debut = -1;
            }
        }
        for (int c = 0; c < COLONNES; c++) {
            float h = Math.max(haut[c], plafond), b = Math.min(bas[c], plancher);
            if (b - h < 8) continue;
            haut[c] = h;
            bas[c] = b;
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

    /** Largeur du tronc à l'écran. */
    float largeur() {
        return (tronc1 - tronc0 + 1) * pas;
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

    /** Le point de la peau sous ce point de l'écran, par rapport à la caméra ; null s'il n'y a rien. */
    Vector3f touche(float sx, float sy) {
        float nx = sx / ecranL * 2 - 1, ny = 1 - sy / ecranH * 2;
        Vector3f o = retour.transformProject(new Vector3f(nx, ny, -1)), d = retour.transformProject(new Vector3f(nx, ny, 0.9F)).sub(o).normalize();
        float pres = Float.MAX_VALUE;
        float[] p = faces.points;
        for (int q = 0; q + 12 <= faces.n; q += 12) {
            for (int t = 0; t < 2; t++) {
                int b = q + (t + 1) * 3, c = q + (t + 2) * 3;
                float r = Intersectionf.intersectRayTriangle(o.x, o.y, o.z, d.x, d.y, d.z, p[q], p[q + 1], p[q + 2], p[b], p[b + 1], p[b + 2], p[c], p[c + 1], p[c + 2], 1.0E-7F);
                if (r >= 0 && r < pres) pres = r;
            }
        }
        return pres == Float.MAX_VALUE ? null : d.mul(pres).add(o);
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
    static final class Faces implements VertexConsumer {
        float[] points = new float[12_000], normales = new float[12_000];
        int n = 0;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (n + 3 > points.length) {
                points = Arrays.copyOf(points, points.length * 2);
                normales = Arrays.copyOf(normales, points.length);
            }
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
            normales[n - 3] = x;
            normales[n - 2] = y;
            normales[n - 1] = z;
            return this;
        }
    }
}
