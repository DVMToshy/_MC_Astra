package fr.pandoramc.mob.client;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Le déplacement d'un cube d'une place à une autre, sans jamais l'étirer : il tourne autour de {@code de}, qui arrive en {@code vers}. */
record Rigide(Quaternionf tour, Vector3f de, Vector3f vers) {
    Vector3f place(Vector3f p) {
        return tour.transform(p.sub(de)).add(vers);
    }

    /** Retrouvé à partir des mêmes points avant et après ({@code pa} et {@code pb} nombres par point, la place en premier). Null s'ils sont tous alignés. */
    static @Nullable Rigide entre(float[] a, int pa, float[] b, int pb, int[] points) {
        if (points.length < 3) return null;
        Vector3f ca = new Vector3f(), cb = new Vector3f();
        for (int k : points) {
            ca.add(a[k * pa], a[k * pa + 1], a[k * pa + 2]);
            cb.add(b[k * pb], b[k * pb + 1], b[k * pb + 2]);
        }
        ca.div(points.length);
        cb.div(points.length);
        // Trois points bien écartés donnent son orientation.
        int k0 = points[0], k1 = k0, k2 = k0;
        float loin = 0;
        Vector3f o = new Vector3f(a[k0 * pa], a[k0 * pa + 1], a[k0 * pa + 2]), v = new Vector3f(), e = new Vector3f();
        for (int k : points) if (v.set(a[k * pa], a[k * pa + 1], a[k * pa + 2]).sub(o).lengthSquared() > loin) {
            loin = v.lengthSquared();
            k1 = k;
            e.set(v);
        }
        if (loin < 1.0E-8F) return null;
        e.normalize();
        loin = 0;
        for (int k : points) {
            float d = v.set(a[k * pa], a[k * pa + 1], a[k * pa + 2]).sub(o).cross(e).lengthSquared();
            if (d <= loin) continue;
            loin = d;
            k2 = k;
        }
        if (loin < 1.0E-9F) return null;
        Matrix3f ra = repere(a, pa, k0, k1, k2), rb = repere(b, pb, k0, k1, k2);
        if (rb == null) return null;
        return new Rigide(new Quaternionf().setFromNormalized(rb.mul(ra.transpose())), ca, cb);
    }

    private static @Nullable Matrix3f repere(float[] f, int pas, int k0, int k1, int k2) {
        Vector3f o = new Vector3f(f[k0 * pas], f[k0 * pas + 1], f[k0 * pas + 2]);
        Vector3f x = new Vector3f(f[k1 * pas], f[k1 * pas + 1], f[k1 * pas + 2]).sub(o), y = new Vector3f(f[k2 * pas], f[k2 * pas + 1], f[k2 * pas + 2]).sub(o);
        Vector3f z = new Vector3f(x).cross(y);
        if (z.lengthSquared() < 1.0E-12F) return null;
        x.normalize();
        z.normalize();
        return new Matrix3f(x, new Vector3f(z).cross(x), z);
    }

    /** Une part {@code q} de cette rotation. */
    static Quaternionf part(Quaternionf tour, float q) {
        float w = Math.clamp(tour.w, -1, 1), angle = 2 * (float) Math.acos(w), s = (float) Math.sqrt(1 - w * w);
        if (s < 1.0E-4F) return w > 0 ? new Quaternionf() : new Quaternionf().rotationX(angle * q);
        return new Quaternionf().rotationAxis(angle * q, tour.x / s, tour.y / s, tour.z / s);
    }
}
