package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.util.Mth;

/**
 * Dessine la peau souple d'un animal ({@link MobGeo.Peau}) : chaque point suit plusieurs os à la fois, donc le corps se plie
 * au lieu de se couper aux articulations.
 */
final class PeauSouple {
    private final MobGeo geo;
    /** Hauteur des pattes avant au repos, à la taille 1 : règle le passage de la marche au trot et au galop. */
    final float jambe;
    final int bassin;
    final boolean luit;
    /** Os dans le monde, puis « du repos à la pose » (3 lignes de 4 nombres par os). */
    private final float[] monde, passe;
    private final float[] places, normales;

    PeauSouple(MobGeo geo) {
        this.geo = geo;
        int n = geo.bones(), points = 0;
        monde = new float[n * 12];
        passe = new float[n * 12];
        boolean l = false;
        for (MobGeo.Peau[] finesse : geo.peau) for (MobGeo.Peau p : finesse) {
            points = Math.max(points, p.points());
            for (boolean b : p.lueur()) l |= b;
        }
        luit = l;
        places = new float[points * 3];
        normales = new float[points * 3];
        bassin = geo.bone("corps");
        float h = 0.5F;
        for (int i = 0; i < n; i++) if (geo.names[i].startsWith("patte") || geo.names[i].startsWith("av.")) {
            h = -geo.rest[i * 3 + 1];
            break;
        }
        jambe = h;
    }

    /** {@code pose} : 7 nombres par os ; {@code montre} : dit si un morceau accroché à cet os se voit ; {@code lueurs} : seulement les faces qui brillent. */
    void dessine(int finesse, float[] pose, int tete, float grosseTete, IntPredicate montre, PoseStack.Pose stack, VertexConsumer buffer,
                 int light, int overlay, int color, boolean lueurs) {
        os(pose, tete, grosseTete, stack);
        for (MobGeo.Peau p : geo.peau[Math.min(finesse, geo.peau.length - 1)]) {
            if (p.points() == 0 || p.os() >= 0 && !montre.test(p.os())) continue;
            plie(p);
            int[] f = p.faces();
            float[] uv = p.uv();
            for (int q = 0; q < p.lueur().length; q++) {
                if (lueurs && !p.lueur()[q]) continue;
                for (int c = q * 4; c < q * 4 + 4; c++) {
                    int i = f[c] * 3;
                    buffer.addVertex(places[i], places[i + 1], places[i + 2], color, uv[c * 2], uv[c * 2 + 1], overlay, light,
                            normales[i], normales[i + 1], normales[i + 2]);
                }
            }
        }
    }

    /** Matrice de chaque os, de la position de repos à l'écran. */
    private void os(float[] pose, int tete, float grosseTete, PoseStack.Pose stack) {
        Matrix4f m = stack.pose();
        float[] base = {m.m00(), m.m10(), m.m20(), m.m30(), m.m01(), m.m11(), m.m21(), m.m31(), m.m02(), m.m12(), m.m22(), m.m32()};
        for (int b = 0; b < geo.bones(); b++) {
            int o = b * 7, w = b * 12, r = b * 3;
            float x = pose[o + 3], y = pose[o + 4], z = pose[o + 5], q = pose[o + 6], k = b == tete ? grosseTete : 1F;
            float a00 = (1 - 2 * (y * y + z * z)) * k, a01 = 2 * (x * y - z * q) * k, a02 = 2 * (x * z + y * q) * k;
            float a10 = 2 * (x * y + z * q) * k, a11 = (1 - 2 * (x * x + z * z)) * k, a12 = 2 * (y * z - x * q) * k;
            float a20 = 2 * (x * z - y * q) * k, a21 = 2 * (y * z + x * q) * k, a22 = (1 - 2 * (x * x + y * y)) * k;
            int parent = geo.parent[b];
            float[] p = parent < 0 ? base : monde;
            int s = parent < 0 ? 0 : parent * 12;
            for (int l = 0; l < 12; l += 4) {
                float p0 = p[s + l], p1 = p[s + l + 1], p2 = p[s + l + 2];
                float c0 = p0 * a00 + p1 * a10 + p2 * a20, c1 = p0 * a01 + p1 * a11 + p2 * a21, c2 = p0 * a02 + p1 * a12 + p2 * a22;
                float t = p0 * pose[o] + p1 * pose[o + 1] + p2 * pose[o + 2] + p[s + l + 3];
                monde[w + l] = c0;
                monde[w + l + 1] = c1;
                monde[w + l + 2] = c2;
                monde[w + l + 3] = t;
                passe[w + l] = c0;
                passe[w + l + 1] = c1;
                passe[w + l + 2] = c2;
                passe[w + l + 3] = t - c0 * geo.rest[r] - c1 * geo.rest[r + 1] - c2 * geo.rest[r + 2];
            }
        }
    }

    // ---- mort : il s'affaisse ----

    /** Pattes (hanche, bout), et de combien le corps mort flotte au-dessus du sol. */
    private int[][] pattes;
    private float flotte, epais;
    /** Hauteur du sol dans ce repère (y vers le bas). */
    private static final float SOL = 1.5F;

    /**
     * Les animations de mort laissent les pattes raides, à l'horizontale, et le tronc un peu en l'air. Ici le poids agit : le corps
     * se pose par terre et chaque patte retombe jusqu'au sol, ou sur celle du dessous. {@code k} de 0 à 1.
     */
    void affaisse(float[] pose, float[] morte, float k) {
        if (bassin < 0) return;
        if (pattes == null) prepare(morte);
        int racine = bassin;
        while (geo.parent[racine] >= 0) racine = geo.parent[racine];
        pose[racine * 7 + 1] += flotte * k;
        PoseStack.Pose debout = new PoseStack().last();
        for (int[] p : pattes) {
            os(pose, -1, 1F, debout);
            int h = p[0] * 12, b = p[1] * 12;
            float hx = monde[h + 3], hy = monde[h + 7], hz = monde[h + 11], dx = monde[b + 3] - hx, dy = monde[b + 7] - hy, dz = monde[b + 11] - hz;
            float plat = Mth.sqrt(dx * dx + dz * dz), l = Mth.sqrt(plat * plat + dy * dy);
            if (l < 0.02F || plat < l * 0.4F) continue;
            // Le bout de la patte arrive au sol (y vers le bas), celle du dessus un peu plus haut.
            float vise = SOL - (hy < SOL - epais * 0.5F ? 0.13F : 0.04F) * Math.min(1F, l * 2F);
            float a = (float) Math.asin(Mth.clamp(dy / l, -1F, 1F)), c = (float) Math.asin(Mth.clamp((vise - hy) / l, -0.3F, 0.8F));
            float tourne = (c - a) * k;
            // Autour de l'horizontale en travers de la patte, ramené dans le repère du parent.
            Vector3f axe = new Vector3f(-dz / plat, 0, dx / plat).negate();
            int pa = geo.parent[p[0]] * 12;
            Matrix3f parent = new Matrix3f(monde[pa], monde[pa + 4], monde[pa + 8], monde[pa + 1], monde[pa + 5], monde[pa + 9], monde[pa + 2], monde[pa + 6], monde[pa + 10]);
            parent.transpose().transform(axe).normalize();
            tourne(pose, p[0], axe, -tourne);
            // Les articulations se relâchent, chacune un peu différemment.
            int milieu = geo.parent[p[1]];
            if (milieu != p[0] && milieu >= 0) tourne(pose, milieu, new Vector3f(1, 0, 0), k * (p[2] % 2 == 0 ? 0.3F : 0.12F) * (p[3] == 0 ? 1 : -1));
        }
    }

    private static void tourne(float[] pose, int os, Vector3f axe, float angle) {
        int o = os * 7 + 3;
        Quaternionf q = new Quaternionf().rotationAxis(angle, axe).mul(new Quaternionf(pose[o], pose[o + 1], pose[o + 2], pose[o + 3]));
        pose[o] = q.x;
        pose[o + 1] = q.y;
        pose[o + 2] = q.z;
        pose[o + 3] = q.w;
    }

    private void prepare(float[] morte) {
        os(morte, -1, 1F, new PoseStack().last());
        List<int[]> l = new ArrayList<>();
        for (int i = 0; i < geo.bones(); i++) {
            String n = geo.names[i];
            if (geo.parent[i] < 0 || !n.matches("(av|ar|patte_av|patte_ar)\\.[GD]")) continue;
            int bout = i;
            while (true) {
                int suite = -1;
                for (int c : geo.children[bout]) if (!geo.names[c].endsWith("_l") && !geo.names[c].endsWith("_m") && !geo.names[c].endsWith("_f")) suite = c;
                if (suite < 0) break;
                bout = suite;
            }
            if (bout != i) l.add(new int[]{i, bout, l.size(), n.contains("av") ? 0 : 1});
        }
        pattes = l.toArray(new int[0][]);
        // Le point le plus bas du tronc.
        float bas = -9, haut = 9;
        int poitrine = geo.bone("poitrine");
        for (MobGeo.Peau p : geo.peau[0]) {
            if (p.points() == 0 || p.os() >= 0) continue;
            plie(p);
            for (int i = 0; i < p.points(); i++) {
                int b = p.bones()[i * 4];
                if (b != bassin && b != poitrine) continue;
                bas = Math.max(bas, places[i * 3 + 1]);
                haut = Math.min(haut, places[i * 3 + 1]);
            }
        }
        flotte = bas > -9 ? Mth.clamp(SOL - bas, -0.1F, 0.2F) : 0;
        epais = Math.max(0.05F, bas - haut);
    }

    private void plie(MobGeo.Peau p) {
        float[] v = p.places(), n = p.normales(), poids = p.poids();
        int[] bones = p.bones();
        for (int i = 0, j = 0; i < v.length; i += 3, j += 4) {
            float x = v[i], y = v[i + 1], z = v[i + 2], nx = n[i], ny = n[i + 1], nz = n[i + 2];
            float px = 0, py = 0, pz = 0, qx = 0, qy = 0, qz = 0;
            for (int k = j; k < j + 4; k++) {
                float w = poids[k];
                if (w == 0F) break; // les poids sont rangés du plus grand au plus petit
                int b = bones[k] * 12;
                px += w * (passe[b] * x + passe[b + 1] * y + passe[b + 2] * z + passe[b + 3]);
                py += w * (passe[b + 4] * x + passe[b + 5] * y + passe[b + 6] * z + passe[b + 7]);
                pz += w * (passe[b + 8] * x + passe[b + 9] * y + passe[b + 10] * z + passe[b + 11]);
                qx += w * (passe[b] * nx + passe[b + 1] * ny + passe[b + 2] * nz);
                qy += w * (passe[b + 4] * nx + passe[b + 5] * ny + passe[b + 6] * nz);
                qz += w * (passe[b + 8] * nx + passe[b + 9] * ny + passe[b + 10] * nz);
            }
            float len = Mth.invSqrt(Math.max(1.0e-8F, qx * qx + qy * qy + qz * qz));
            places[i] = px;
            places[i + 1] = py;
            places[i + 2] = pz;
            normales[i] = qx * len;
            normales[i + 1] = qy * len;
            normales[i + 2] = qz * len;
        }
    }
}
