package fr.pandoramc.atelier.client;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Le métal qu'on forge : un lingot fait de petits cubes qui s'étire, coup après coup, jusqu'à la silhouette de l'objet. Chaque endroit
 * avance à son rythme : là où le marteau frappe d'abord.
 */
final class Metal {
    private static final float PAS = 0.5F, LONG = 5.6F, LARGE = 2.3F, HAUT = 2.75F, EBAUCHE = 1.25F, FINI = 0.75F;

    private final Maille maille = new Maille(Chantier.image("calamine"), false, true);
    private final int nx, nz;
    private final float x0, z0;
    /** Distances au bord, négatives dehors : du lingot, de l'objet. Puis l'avancée de chaque case, de 0 à 2. */
    private final float[] lingot, objet, avance, haut;
    private final float[] bosse;
    private boolean change = true;

    Metal(Piece3D piece) {
        float[] r = piece.plaque;
        float w = Math.max(r[2], LONG + 1), d = Math.max(r[3], LARGE + 1);
        nx = 2 * Mth.ceil(w / PAS);
        nz = 2 * Mth.ceil(d / PAS);
        x0 = -nx * PAS / 2;
        z0 = -nz * PAS / 2;
        lingot = new float[nx * nz];
        objet = new float[nx * nz];
        avance = new float[nx * nz];
        haut = new float[nx * nz];
        bosse = new float[nx * nz];
        boolean[] dedans = new boolean[nx * nz];
        java.util.Random h = new java.util.Random(7);
        for (int i = 0; i < nx * nz; i++) {
            dedans[i] = piece.dedans(x(i), z(i));
            float dx = Math.abs(x(i)) - LONG, dz = Math.abs(z(i)) - LARGE;
            lingot[i] = -(float) Math.hypot(Math.max(0, dx), Math.max(0, dz)) - Math.min(0, Math.max(dx, dz));
            bosse[i] = h.nextFloat() - 0.5F;
        }
        for (int i = 0; i < nx * nz; i++) {
            float m = 1e9F;
            for (int j = 0; j < nx * nz; j++) if (dedans[i] != dedans[j]) m = Math.min(m, (x(i) - x(j)) * (x(i) - x(j)) + (z(i) - z(j)) * (z(i) - z(j)));
            objet[i] = ((float) Math.sqrt(m) - PAS / 2) * (dedans[i] ? 1 : -1);
        }
    }

    private float x(int i) {
        return x0 + (i % nx + 0.5F) * PAS;
    }

    private float z(int i) {
        return z0 + (i / nx + 0.5F) * PAS;
    }

    /** Un coup en (x, z) ; {@code partout} : l'avancée générale (0 : lingot, 1 : ébauche, 2 : forme finie). */
    void frapper(float x, float z, float partout) {
        for (int i = 0; i < avance.length; i++) {
            float d = ((x(i) - x) * (x(i) - x) + (z(i) - z) * (z(i) - z)) / 22;
            avance[i] = Math.max(avance[i], Math.min(Mth.ceil(partout - 1e-3F), partout + 0.22F * (float) Math.exp(-d)));
        }
        change = true;
    }

    float hauteur(float x, float z) {
        construire();
        int i = Mth.floor((x - x0) / PAS), j = Mth.floor((z - z0) / PAS);
        return i < 0 || j < 0 || i >= nx || j >= nz ? 0 : haut[j * nx + i];
    }

    /** Le point de métal le plus proche sur la ligne qui va vers le milieu. */
    float[] sur(float x, float z) {
        for (int k = 0; k < 24; k++) if (hauteur(x * (1 - k / 24F), z * (1 - k / 24F)) > 0) return new float[] {x * (1 - k / 24F), z * (1 - k / 24F)};
        return new float[] {0, 0};
    }

    /** Où le métal s'arrête à droite, pour les tenailles : x, z. */
    float[] bout() {
        construire();
        for (int i = nx - 1; i >= 0; i--) {
            float s = 0, n = 0;
            for (int j = 0; j < nz; j++) if (haut[j * nx + i] > 0) {
                s += z0 + (j + 0.5F) * PAS;
                n++;
            }
            if (n > 0) return new float[] {x0 + (i + 1) * PAS, s / n};
        }
        return new float[] {0, 0};
    }

    private void construire() {
        if (!change) return;
        change = false;
        for (int i = 0; i < haut.length; i++) {
            float a = avance[i], p = Math.min(1, a), q = Math.max(0, a - 1), d = Mth.lerp(p, lingot[i], objet[i]);
            // l'ébauche est cabossée, puis les coups légers l'aplanissent et amincissent le bord
            float h = Mth.lerp(q, Mth.lerp(p, HAUT, EBAUCHE), FINI) + bosse[i] * (0.10F + 0.75F * p * (1 - q));
            h = Math.min(h, 0.45F + d * Mth.lerp(q, 1.4F, 0.5F));
            haut[i] = d <= 0 ? 0 : Math.max(0.25F, Math.round(h * 6) / 6F);
        }
        maille.vider();
        for (int j = 0; j < nz; j++) for (int i = 0; i < nx; i++) {
            float h = haut[j * nx + i];
            if (h == 0) continue;
            float a = x0 + i * PAS, b = z0 + j * PAS, c = a + PAS, d = b + PAS, u = a / 16, v = b / 16, e = PAS / 16;
            maille.face(new Vector3f(a, h, b), new Vector3f(c, h, b), new Vector3f(c, h, d), new Vector3f(a, h, d), new Vector3f(0, 1, 0), new float[] {u, v, u + e, v + e});
            cote(i - 1, j, h, a, b, a, d, -1, 0, v);
            cote(i + 1, j, h, c, b, c, d, 1, 0, v);
            cote(i, j - 1, h, a, b, c, b, 0, -1, u);
            cote(i, j + 1, h, a, d, c, d, 0, 1, u);
        }
    }

    private void cote(int i, int j, float h, float ax, float az, float bx, float bz, int nX, int nZ, float u) {
        float bas = i < 0 || j < 0 || i >= nx || j >= nz ? 0 : haut[j * nx + i];
        if (bas < h) maille.face(new Vector3f(ax, h, az), new Vector3f(bx, h, bz), new Vector3f(bx, bas, bz), new Vector3f(ax, bas, az), new Vector3f(nX, 0, nZ), new float[] {u, -h / 16, u + PAS / 16, -bas / 16});
    }

    Scene3D.Pose poser(Scene3D s, Matrix4f ou, float chaleur) {
        construire();
        return chauffe(s.pose(maille, ou).matiere(0.25F * (1 - chaleur), 0.3F * (1 - chaleur)), chaleur);
    }

    /** La couleur du fer chaud, du noir (0) au blanc (1). */
    static float[] couleur(float t) {
        float[][] c = {{0, 0, 0}, {0.10F, 0.005F, 0}, {0.6F, 0.05F, 0.01F}, {1.3F, 0.22F, 0.02F}, {1.7F, 0.52F, 0.06F}, {2.2F, 1.3F, 0.5F}};
        float k = Mth.clamp(t, 0, 1) * (c.length - 1);
        int i = Math.min((int) k, c.length - 2);
        return new float[] {Mth.lerp(k - i, c[i][0], c[i + 1][0]), Mth.lerp(k - i, c[i][1], c[i + 1][1]), Mth.lerp(k - i, c[i][2], c[i + 1][2])};
    }

    static Scene3D.Pose chauffe(Scene3D.Pose p, float t) {
        float[] c = couleur(t);
        return p.lueur(c[0], c[1], c[2], 1);
    }

    void liberer() {
        maille.close();
    }
}
