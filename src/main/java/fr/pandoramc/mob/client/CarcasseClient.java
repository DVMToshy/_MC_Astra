package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Intersectionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/**
 * La carcasse qu'on découpe à la hache de boucher : les tranches enlevées ne sont plus dessinées, on voit la viande en coupe
 * de chaque côté du trou, et l'échine avec les côtes au milieu. Comme la peau ({@link PeauClient}), tout vient des vraies
 * faces du corps : on le redessine une fois sans l'afficher, puis on les garde sans les morceaux partis.
 */
public final class CarcasseClient {
    private static final RenderType TRANCHE = PeauClient.rendu("tranche"), OS = PeauClient.rendu("os");
    private static final int RAYONS = 28;

    /** Des faces d'un même rendu : 8 nombres par point (place, normale, texture), et 3 entiers (couleur, voile, lumière). */
    record Morceau(RenderType type, float[] f, int[] i) {}

    /** Des faces du corps tombé, les mêmes sur le corps debout, et pour chacune son numéro dans l'ordre du dessin (-1 : la viande, les os). */
    record Double(Morceau m, float[] debout, int[] face) {}

    /** Ce qu'il reste d'un corps, pour un nombre de tranches donné. */
    static final class Reste {
        private List<Morceau> entier;
        /** Pour chaque liste, le numéro de ses faces dans l'ordre du dessin. */
        private final List<int[]> numeros = new ArrayList<>(), numerosGarde = new ArrayList<>();
        /** Pour un corps porté : le même, debout ; et les mêmes faces gardées, debout. */
        @Nullable Silhouette.Faces debout;
        private final List<float[]> gardeDebout = new ArrayList<>();
        private final List<Morceau> garde = new ArrayList<>();
        private float[] tranche = new float[0], os = new float[0];
        private int pour = 0;
        private float chute = 0;
        private boolean sans0, sans1;
    }

    private CarcasseClient() {}

    /** Un corps entamé n'est plus dessiné par le jeu : c'est nous qui dessinons ce qu'il en reste. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRendu(RenderLivingEvent.Pre<?, ?> event) {
        if (!Silhouette.enCours && PeauClient.entame(event.getEntity().getId())) event.setCanceled(true);
    }

    static void dessine(PoseStack ps, MultiBufferSource buffers, LivingEntity corps, Reste r, PeauClient.Tronc t, float depart, float limite, int tranches, Vector3f o, int lum) {
        prepare(corps, r, t, depart, limite, tranches);
        dessine(ps, buffers, r.garde, o, lum);
        points(ps, buffers.getBuffer(OS), r.os, o, lum);
        points(ps, buffers.getBuffer(TRANCHE), r.tranche, o, lum);
    }

    private static void prepare(LivingEntity corps, Reste r, PeauClient.Tronc t, float depart, float limite, int tranches) {
        if (r.entier == null) r.entier = releve(corps, r.numeros);
        if (r.pour == tranches) return;
        r.pour = tranches;
        r.chute = 0;
        coupe(r, t, Math.min(depart, limite), Math.max(depart, limite));
    }

    /** Le corps avant qu'on l'entame. */
    static List<Morceau> entier(LivingEntity corps, Reste r) {
        if (r.entier == null) r.entier = releve(corps, r.numeros);
        return r.entier;
    }

    /** Tout ce qu'on voit de ce corps, tombé et debout. */
    static List<Double> faces(LivingEntity corps, Reste r, PeauClient.Tronc t, Silhouette.Faces debout, float depart, float limite, int tranches) {
        r.debout = debout;
        prepare(corps, r, t, depart, limite, tranches);
        List<Double> out = new ArrayList<>();
        if (tranches > 0) for (int k = 0; k < r.garde.size(); k++) out.add(new Double(r.garde.get(k), r.gardeDebout.get(k), r.numerosGarde.get(k)));
        else for (int k = 0; k < r.entier.size(); k++) {
            float[] f = r.entier.get(k).f.clone();
            int[] face = r.numeros.get(k);
            for (int i = 0; i < f.length / 8; i++) debout(f, i * 8, debout, face[i / 4] * 4 + i % 4);
            out.add(new Double(r.entier.get(k), f, face));
        }
        for (int k = 0; k < 2; k++) {
            float[] f = k == 0 ? r.os : r.tranche;
            if (f.length == 0) continue;
            int[] face = new int[f.length / 32];
            Arrays.fill(face, -1);
            out.add(new Double(simple(k == 0 ? OS : TRANCHE, f), f, face));
        }
        return out;
    }

    /** Remplace la place et la normale de ce point par celles du corps debout. */
    private static void debout(float[] f, int i, Silhouette.Faces debout, int point) {
        for (int a = 0; a < 3; a++) {
            f[i + a] = debout.points[point * 3 + a];
            f[i + 3 + a] = debout.normales[point * 3 + a];
        }
    }

    /** Le morceau de corps entre {@code a} et {@code b}, avec ses deux faces de viande : la tranche qui se détache. */
    static List<Morceau> morceau(LivingEntity corps, Reste r, PeauClient.Tronc t, float a, float b) {
        if (r.entier == null) r.entier = releve(corps, r.numeros);
        List<Morceau> out = new ArrayList<>();
        for (Morceau m : r.entier) {
            Trace p = new Trace();
            List<int[]> teintes = new ArrayList<>();
            for (int q = 0; q + 4 <= m.f.length / 8; q += 4) {
                List<float[]> poly = new ArrayList<>();
                for (int k = q; k < q + 4; k++) poly.add(Arrays.copyOfRange(m.f, k * 8, k * 8 + 8));
                poly = garde(garde(poly, t, a, 1), t, b, -1);
                for (int k = 1; k + 1 < poly.size(); k += 2) for (int c = 0; c < 4; c++) {
                    float[] v = poly.get(c == 0 ? 0 : Math.min(k + c - 1, poly.size() - 1));
                    p.point(new Vector3f(v[0], v[1], v[2]), new Vector3f(v[3], v[4], v[5]), v[6], v[7]);
                    teintes.add(Arrays.copyOfRange(m.i, q * 3, q * 3 + 3));
                }
            }
            if (teintes.isEmpty()) continue;
            int[] i = new int[teintes.size() * 3];
            for (int k = 0; k < teintes.size(); k++) System.arraycopy(teintes.get(k), 0, i, k * 3, 3);
            out.add(new Morceau(m.type, p.fini(), i));
        }
        Trace viande = new Trace();
        tranche(viande, t, a, -1);
        tranche(viande, t, b, 1);
        out.add(simple(TRANCHE, viande.fini()));
        return out;
    }

    /** Il ne reste plus de viande : l'échine s'affaisse et les côtes s'étalent au sol ; {@code chute} de 0 à 1. */
    static void affaisse(Reste r, PeauClient.Tronc t, float a, float b, float chute) {
        if (r.chute == chute) return;
        r.chute = chute;
        Trace os = new Trace();
        squelette(os, t, Math.min(a, b), Math.max(a, b), chute, !r.sans0, !r.sans1);
        r.os = os.fini();
    }

    static Morceau simple(RenderType type, float[] f) {
        int[] i = new int[f.length / 8 * 3];
        for (int k = 0; k < i.length; k += 3) {
            i[k] = 0xFFFFFFFF;
            i[k + 1] = OverlayTexture.NO_OVERLAY;
        }
        return new Morceau(type, f.clone(), i);
    }

    static void dessine(PoseStack ps, MultiBufferSource buffers, List<Morceau> morceaux, Vector3f o, int lum) {
        for (Morceau m : morceaux) {
            VertexConsumer vc = buffers.getBuffer(m.type);
            for (int k = 0, n = m.f.length / 8; k < n; k++) {
                int a = k * 8, b = k * 3;
                vc.addVertex(ps.last(), o.x + m.f[a], o.y + m.f[a + 1], o.z + m.f[a + 2]).setColor(m.i[b]).setUv(m.f[a + 6], m.f[a + 7]).setOverlay(m.i[b + 1])
                        .setLight(m.i[b + 2] == 0 ? lum : m.i[b + 2]).setNormal(ps.last(), m.f[a + 3], m.f[a + 4], m.f[a + 5]);
            }
        }
    }

    private static void points(PoseStack ps, VertexConsumer vc, float[] p, Vector3f o, int lum) {
        for (int a = 0; a + 8 <= p.length; a += 8) vc.addVertex(ps.last(), o.x + p[a], o.y + p[a + 1], o.z + p[a + 2]).setColor(0xFFFFFFFF).setUv(p[a + 6], p[a + 7])
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lum).setNormal(ps.last(), p[a + 3], p[a + 4], p[a + 5]);
    }

    /** Le corps couché, face par face, avec ses textures. */
    private static List<Morceau> releve(LivingEntity corps, List<int[]> numeros) {
        int[] compte = {0};
        Map<RenderType, Plume> plumes = new LinkedHashMap<>();
        int depuis = corps.deathTime, choc = corps.hurtTime;
        corps.deathTime = Math.max(depuis, 100);
        corps.hurtTime = 0;
        try {
            Silhouette.redessine(corps, Vec3.ZERO, 1F, type -> plumes.computeIfAbsent(type, k -> new Plume(compte)), 0);
        } catch (RuntimeException e) {
            // Rendu particulier : on ne garde que ce qu'on a.
        } finally {
            corps.deathTime = depuis;
            corps.hurtTime = choc;
        }
        List<Morceau> out = new ArrayList<>();
        plumes.forEach((type, p) -> {
            if (type.mode() == VertexFormat.Mode.QUADS && p.n >= 4) {
                out.add(new Morceau(type, Arrays.copyOf(p.f, p.n / 4 * 32), Arrays.copyOf(p.i, p.n / 4 * 12)));
                numeros.add(Arrays.copyOf(p.face, p.n / 4));
            }
        });
        return out;
    }

    /** Enlève ce qui est entre {@code a} et {@code b} le long du corps. */
    private static void coupe(Reste r, PeauClient.Tronc t, float a, float b) {
        r.garde.clear();
        r.gardeDebout.clear();
        r.numerosGarde.clear();
        // Un bout de croupe trop court part avec la première tranche ; la tête, elle, reste.
        float bout0 = Float.MAX_VALUE, bout1 = -Float.MAX_VALUE, court = (t.u1() - t.u0()) * 0.25F;
        for (int i = 0; i < t.n(); i += 3) {
            float u = t.u(t.faces()[i], t.faces()[i + 2]);
            bout0 = Math.min(bout0, u);
            bout1 = Math.max(bout1, u);
        }
        boolean sans0 = r.sans0 = a <= t.u0() + 1.0E-3F && a - bout0 < court, sans1 = r.sans1 = b >= t.u1() - 1.0E-3F && bout1 - b < court;
        float va = sans0 ? bout0 - 1 : a, vb = sans1 ? bout1 + 1 : b;
        for (int im = 0; im < r.entier.size(); im++) {
            Morceau m = r.entier.get(im);
            int[] num = r.numeros.get(im), face = new int[m.f.length / 32 + 8];
            float[] f = new float[m.f.length + 64], d = new float[r.debout == null ? 0 : f.length];
            int[] e = new int[m.i.length + 24];
            int n = 0;
            for (int q = 0; q + 4 <= m.f.length / 8; q += 4) {
                float bas = Float.MAX_VALUE, haut = -Float.MAX_VALUE;
                for (int k = q; k < q + 4; k++) {
                    float u = t.u(m.f[k * 8], m.f[k * 8 + 2]);
                    bas = Math.min(bas, u);
                    haut = Math.max(haut, u);
                }
                if (bas >= va && haut <= vb) continue;
                List<float[]> coins = new ArrayList<>();
                for (int k = q; k < q + 4; k++) {
                    float[] v = Arrays.copyOf(Arrays.copyOfRange(m.f, k * 8, k * 8 + 8), r.debout == null ? 8 : 16);
                    if (r.debout != null) {
                        System.arraycopy(v, 0, v, 8, 8);
                        debout(v, 8, r.debout, num[q / 4] * 4 + k - q);
                    }
                    coins.add(v);
                }
                boolean entiere = haut <= va || bas >= vb;
                for (int cote = 0; cote < (entiere ? 1 : 2); cote++) {
                    List<float[]> poly = entiere ? coins : cote == 0 ? garde(coins, t, va, -1) : garde(coins, t, vb, 1);
                    for (int k = 1; k + 1 < poly.size(); k += 2) for (int c = 0; c < 4; c++) {
                        if (n * 8 + 8 > f.length) {
                            f = Arrays.copyOf(f, f.length * 2);
                            e = Arrays.copyOf(e, f.length / 8 * 3);
                            face = Arrays.copyOf(face, f.length / 32 + 1);
                            if (r.debout != null) d = Arrays.copyOf(d, f.length);
                        }
                        float[] v = poly.get(c == 0 ? 0 : Math.min(k + c - 1, poly.size() - 1));
                        System.arraycopy(v, 0, f, n * 8, 8);
                        if (r.debout != null) System.arraycopy(v, 8, d, n * 8, 8);
                        face[n / 4] = num[q / 4];
                        System.arraycopy(m.i, q * 3, e, n * 3, 3);
                        n++;
                    }
                }
            }
            if (n == 0) continue;
            r.garde.add(new Morceau(m.type, Arrays.copyOf(f, n * 8), Arrays.copyOf(e, n * 3)));
            r.numerosGarde.add(Arrays.copyOf(face, n / 4));
            if (r.debout != null) r.gardeDebout.add(Arrays.copyOf(d, n * 8));
        }
        Trace viande = new Trace(), os = new Trace();
        if (!sans0) tranche(viande, t, a, 1);
        if (!sans1) tranche(viande, t, b, -1);
        squelette(os, t, a, b, 0, true, true);
        r.tranche = viande.fini();
        r.os = os.fini();
    }

    private static List<float[]> garde(List<float[]> poly, PeauClient.Tronc t, float limite, int signe) {
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < poly.size(); i++) {
            float[] p = poly.get(i), q = poly.get((i + 1) % poly.size());
            float a = (t.u(p[0], p[2]) - limite) * signe, b = (t.u(q[0], q[2]) - limite) * signe;
            if (a >= 0) out.add(p);
            if (a >= 0 != b >= 0) {
                float[] m = new float[p.length];
                for (int k = 0; k < m.length; k++) m[k] = Mth.lerp(a / (a - b), p[k], q[k]);
                out.add(m);
            }
        }
        return out;
    }

    /** Le milieu du corps en travers, et la hauteur de l'échine. */
    private static float milieu(PeauClient.Tronc t) {
        return (t.v0() + t.v1()) / 2;
    }

    private static float echine(PeauClient.Tronc t) {
        return t.haut() * 0.5F;
    }

    /** La viande en coupe : le contour du corps à cet endroit, tourné vers le trou ({@code sens}). */
    private static void tranche(Trace out, PeauClient.Tronc t, float u, int sens) {
        float vm = milieu(t), y0 = echine(t);
        // Un peu à l'intérieur du morceau qui reste, pour ne pas passer à côté des faces.
        float dedans = u - sens * 0.012F;
        Vector3f o = t.place(dedans, y0, vm), n = t.place(sens, 0, 0);
        Vector3f[] bord = new Vector3f[RAYONS];
        for (int k = 0; k < RAYONS; k++) {
            float a = Mth.TWO_PI * k / RAYONS;
            Vector3f d = t.place(0, Mth.sin(a), Mth.cos(a));
            float loin = 0;
            float[] p = t.faces();
            for (int q = 0; q + 12 <= t.n(); q += 12) for (int i = 1; i < 3; i++) {
                int b = q + i * 3, c = b + 3;
                loin = Math.max(loin, Intersectionf.intersectRayTriangle(o.x, o.y, o.z, d.x, d.y, d.z, p[q], p[q + 1], p[q + 2],
                        p[b], p[b + 1], p[b + 2], p[c], p[c + 1], p[c + 2], 1.0E-7F));
            }
            float large = (t.v1() - t.v0()) / 2, cos = Math.abs(Mth.cos(a));
            if (cos * loin > large) loin = large / cos;
            if (d.y < 0 && -d.y * loin > y0) loin = y0 / -d.y;
            bord[k] = d.mul(loin).add(o).add(n.x * 0.012F, 0, n.z * 0.012F);
        }
        Vector3f c = t.place(u, y0, vm);
        for (int k = 0; k < RAYONS; k++) {
            int l = (k + 1) % RAYONS;
            float a = Mth.TWO_PI * k / RAYONS, b = Mth.TWO_PI * (k + 1) / RAYONS;
            out.point(c, n, 0.5F, 0.5F);
            out.point(bord[k], n, 0.5F + 0.49F * Mth.cos(a), 0.5F - 0.49F * Mth.sin(a));
            out.point(bord[l], n, 0.5F + 0.49F * Mth.cos(b), 0.5F - 0.49F * Mth.sin(b));
            out.point(c, n, 0.5F, 0.5F);
        }
    }

    /** L'échine entre les deux bouts, et les côtes qui descendent jusqu'au sol. */
    private static void squelette(Trace out, PeauClient.Tronc t, float a, float b, float chute, boolean tient0, boolean tient1) {
        float vm = milieu(t), h = t.haut(), large = (t.v1() - t.v0()) / 2 * (0.72F + 0.2F * chute), os = Math.max(0.012F, h * 0.045F);
        // Elle reste accrochée à la tête ou à la croupe si elles sont encore là.
        int bouts = chute > 0 ? 8 : 1;
        for (int k = 0; k < bouts; k++) {
            float u0 = Mth.lerp(k / (float) bouts, a - 0.02F, b + 0.02F), u1 = Mth.lerp((k + 1F) / bouts, a - 0.02F, b + 0.02F);
            out.barre(t.place(u0, hauteur(t, u0, a, b, chute, tient0, tient1, os), vm), t.place(u1, hauteur(t, u1, a, b, chute, tient0, tient1, os), vm), os);
        }
        float pas = Math.max(0.06F, h * 0.2F);
        // Posées à des places fixes : elles apparaissent une par une, sans bouger.
        for (int k = 0; t.u0() + (k + 0.5F) * pas < t.u1(); k++) {
            float u = t.u0() + (k + 0.5F) * pas;
            if (u < a + os || u > b - os) continue;
            float y = hauteur(t, u, a, b, chute, tient0, tient1, os);
            // Une vertèbre, avec son épine.
            out.barre(t.place(u, y - os * 1.5F, vm), t.place(u, y + os * 2.8F, vm), os * 0.75F);
            float f = (u - t.u0()) / (t.u1() - t.u0());
            if (f < 0.3F) continue;
            for (int s = -1; s <= 1; s += 2) {
                Vector3f p = t.place(u, y, vm);
                for (int i = 1; i <= 4; i++) {
                    float g = i / 4F, v = Mth.sin(g * 2.3F) * large, yy = y * (1 - g * g) + 0.012F;
                    Vector3f q = t.place(u - 0.12F * h * g, yy, vm + s * v);
                    out.barre(p, q, os * 0.55F);
                    p = q;
                }
            }
        }
    }

    private static float hauteur(PeauClient.Tronc t, float u, float a, float b, float chute, boolean tient0, boolean tient1, float os) {
        float bord = (b - a) * 0.3F, k = 1;
        if (tient0) k = Math.min(k, (u - a) / bord);
        if (tient1) k = Math.min(k, (b - u) / bord);
        k = Mth.clamp(k, 0, 1);
        return Mth.lerp(chute * k * k * (3 - 2 * k), echine(t), os * 1.6F);
    }

    /** Des faces qu'on accumule. */
    private static final class Trace {
        private float[] p = new float[1024];
        private int n = 0;

        void point(Vector3f x, Vector3f nor, float u, float v) {
            if (n + 8 > p.length) p = Arrays.copyOf(p, p.length * 2);
            for (float f : new float[]{x.x, x.y, x.z, nor.x, nor.y, nor.z, u, v}) p[n++] = f;
        }

        /** Un os carré d'un point à un autre. */
        void barre(Vector3f a, Vector3f b, float demi) {
            Vector3f d = new Vector3f(b).sub(a);
            float l = d.length();
            if (l < 1.0E-4F) return;
            d.div(l);
            Vector3f x = new Vector3f(d).cross(Math.abs(d.y) > 0.9F ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0)).normalize(), z = new Vector3f(x).cross(d);
            Vector3f[] c = {new Vector3f(x).add(z), new Vector3f(x).sub(z), new Vector3f(x).negate().sub(z), new Vector3f(z).sub(x)};
            float u = Math.max(0.1F, demi * 2), v = l;
            for (int k = 0; k < 4; k++) {
                Vector3f e = c[k], f = c[(k + 1) % 4], nor = new Vector3f(e).add(f).normalize();
                float u0 = k * 0.25F;
                point(new Vector3f(e).mul(demi).add(a), nor, u0, 0);
                point(new Vector3f(f).mul(demi).add(a), nor, u0 + u, 0);
                point(new Vector3f(f).mul(demi).add(b), nor, u0 + u, v);
                point(new Vector3f(e).mul(demi).add(b), nor, u0, v);
            }
            for (int bout = 0; bout < 2; bout++) for (int k = 0; k < 4; k++)
                point(new Vector3f(c[k]).mul(demi).add(bout == 0 ? a : b), bout == 0 ? new Vector3f(d).negate() : d, k % 3 == 0 ? 0 : u, k < 2 ? 0 : u);
        }

        float[] fini() {
            return Arrays.copyOf(p, n);
        }
    }

    /** Note tout ce que le jeu dessine. */
    private static final class Plume implements VertexConsumer {
        float[] f = new float[4096];
        int[] i = new int[1536];
        int[] face = new int[128];
        int n = 0;
        final int[] compte;

        Plume(int[] compte) {
            this.compte = compte;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (n / 4 >= face.length) face = Arrays.copyOf(face, face.length * 2);
            face[n / 4] = compte[0]++ / 4;
            if (n * 8 + 8 > f.length) {
                f = Arrays.copyOf(f, f.length * 2);
                i = Arrays.copyOf(i, f.length / 8 * 3);
            }
            f[n * 8] = x;
            f[n * 8 + 1] = y;
            f[n * 8 + 2] = z;
            i[n * 3] = 0xFFFFFFFF;
            i[n * 3 + 1] = OverlayTexture.NO_OVERLAY;
            n++;
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            i[n * 3 - 3] = a << 24 | r << 16 | g << 8 | b;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            f[n * 8 - 2] = u;
            f[n * 8 - 1] = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            i[n * 3 - 2] = u & 0xFFFF | v << 16;
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            i[n * 3 - 1] = u & 0xFFFF | v << 16;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            f[n * 8 - 5] = x;
            f[n * 8 - 4] = y;
            f[n * 8 - 3] = z;
            return this;
        }
    }
}
