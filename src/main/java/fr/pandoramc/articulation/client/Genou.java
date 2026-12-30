package fr.pandoramc.articulation.client;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/**
 * Un genou au milieu des jambes, que Minecraft dessine d'un seul bloc. Chaque face est coupée au genou, et le tibia
 * tourne : la peau, l'armure et les vêtements suivent. {@link #plier} se règle à chaque image, dans la pose du modèle.
 * Le coude des bras marche pareil, un peu plus près de l'épaule ({@link #coude}).
 */
public final class Genou {
    /** Hauteur du genou sous la hanche, et zone qui se déforme autour, en pixels. */
    public static final float HAUT = 6;
    /** Hauteur du coude sous l'épaule. */
    public static final float COUDE = 4;
    private static final float PLI = 2;

    /** Posé sur toutes les parties de modèle par un mixin. */
    public interface Articule {
        float pandoramc$genou();

        void pandoramc$genou(float angle);

        float pandoramc$haut();

        void pandoramc$haut(float haut);
    }

    private Genou() {}

    /** Plie le genou de cette jambe, le tibia vers l'arrière ; 0 le remet droit. */
    public static void plier(ModelPart jambe, float angle) {
        Articule a = (Articule) (Object) jambe;
        a.pandoramc$genou(angle);
        a.pandoramc$haut(HAUT);
    }

    /** Plie le coude de ce bras, l'avant-bras vers l'avant ; 0 le remet droit. */
    public static void coude(ModelPart bras, float angle) {
        Articule a = (Articule) (Object) bras;
        a.pandoramc$genou(-angle);
        a.pandoramc$haut(COUDE);
    }

    /** Hauteur de l'articulation de cette partie. */
    public static float haut(ModelPart partie) {
        return ((Articule) (Object) partie).pandoramc$haut();
    }

    public static float angle(ModelPart partie) {
        return ((Articule) (Object) partie).pandoramc$genou();
    }

    /** Un point de la jambe droite, en pixels sous la hanche, une fois le genou plié. */
    private static Vector3f point(float x, float y, float z, float haut, float angle, float biais, boolean tibia) {
        if (!tibia) return new Vector3f(x, y - Mth.clamp((y - haut + PLI) / PLI, 0, 1) * z * biais, z);
        float d = y - haut + Mth.clamp((haut + PLI - y) / PLI, 0, 1) * z * biais, c = Mth.cos(angle), s = Mth.sin(angle);
        return new Vector3f(x, haut + d * c - z * s, d * s + z * c);
    }

    /**
     * Dessine une face d'une jambe pliée.
     * @param f     4 sommets à la suite : x, y, z en pixels, puis u, v
     * @param pixel taille d'un pixel dans cette pose
     */
    public static void face(PoseStack.Pose pose, VertexConsumer vc, float[] f, float nx, float ny, float nz, float haut, float angle, float pixel, int couleur, int lumiere, int overlay) {
        float biais = (float) Math.tan(angle / 2), c = Mth.cos(angle), s = Mth.sin(angle);
        float[] coupes = {-1000, haut - PLI, haut, haut + PLI, 1000};
        for (int k = 0; k < 4; k++) {
            boolean tibia = k >= 2;
            float[] a = new float[40], b = new float[40];
            int n = couper(f, 4, a, coupes[k], 1);
            n = couper(a, n, b, coupes[k + 1], -1);
            if (n < 3) continue;
            float my = tibia ? ny * c - nz * s : ny, mz = tibia ? ny * s + nz * c : nz;
            for (int i = 1; i + 1 < n; i += 2) {
                for (int j : new int[] {0, i, i + 1, Math.min(i + 2, n - 1)}) {
                    int o = j * 5;
                    Vector3f p = point(b[o], b[o + 1], b[o + 2], haut, angle, biais, tibia).mul(pixel);
                    vc.addVertex(pose, p.x, p.y, p.z).setColor(couleur).setUv(b[o + 3], b[o + 4]).setOverlay(overlay).setLight(lumiere).setNormal(pose, nx, my, mz);
                }
            }
        }
    }

    /** Garde la partie d'un polygone au-dessous (sens 1) ou au-dessus (-1) d'une hauteur. Rend le nombre de sommets. */
    private static int couper(float[] de, int n, float[] vers, float y, int sens) {
        int m = 0;
        for (int i = 0; i < n; i++) {
            int a = i * 5, b = (i + 1) % n * 5;
            float da = (de[a + 1] - y) * sens, db = (de[b + 1] - y) * sens;
            if (da >= 0) System.arraycopy(de, a, vers, 5 * m++, 5);
            if (da > 0 && db < 0 || da < 0 && db > 0) {
                float t = da / (da - db);
                for (int c = 0; c < 5; c++) vers[5 * m + c] = de[a + c] + (de[b + c] - de[a + c]) * t;
                m++;
            }
        }
        // Une face posée juste sur la coupe n'est gardée que d'un côté.
        if (sens < 0 && m > 0) {
            boolean plate = true;
            for (int i = 0; i < m; i++) plate &= Math.abs(vers[5 * i + 1] - y) < 1.0E-4F;
            if (plate) return 0;
        }
        return m;
    }

    /** Reçoit les faces d'un cube, sans pose, et les redessine pliées. */
    public static final class Plieur implements VertexConsumer {
        private final PoseStack.Pose pose;
        private final VertexConsumer vc;
        private final float haut, angle;
        private final float[] f = new float[20];
        private int i;

        public Plieur(PoseStack.Pose pose, VertexConsumer vc, float haut, float angle) {
            this.pose = pose;
            this.vc = vc;
            this.haut = haut;
            this.angle = angle;
        }

        @Override
        public void addVertex(float x, float y, float z, int couleur, float u, float v, int overlay, int lumiere, float nx, float ny, float nz) {
            f[i++] = x * 16;
            f[i++] = y * 16;
            f[i++] = z * 16;
            f[i++] = u;
            f[i++] = v;
            if (i < 20) return;
            i = 0;
            face(pose, vc, f, nx, ny, nz, haut, angle, 1 / 16F, couleur, lumiere, overlay);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            throw new UnsupportedOperationException();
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
