package fr.pandoramc.atelier.client;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;

import fr.pandoramc.outfit.OutfitPieceItem;
import fr.pandoramc.outfit.client.OutfitModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * N'importe quel objet du jeu posé sur l'établi : son vrai modèle, couché s'il est plat et debout sinon, et le contour de sa silhouette,
 * qui sert à le tracer et à le découper dans une plaque de matière brute.
 */
final class Piece3D {
    private static final int GRILLE = 96, MASQUE = 128;
    private static final float LONG = 20, PROFOND = 10.5F, GRAND = 9, EPAIS = 7;

    final ItemStack stack;
    /** Le modèle à sa taille de travail, posé sur y = 0, le milieu en x = z = 0. */
    final Maille maille = new Maille(0, false, false);
    /** Un objet haut (meuble, bouteille) : il se travaille couché sur le dos, et se montre debout à la fin. */
    final boolean debout;
    private final Maille dressee;
    /** Le contour vu de dessus, dans le sens direct, objet couché : x, z. */
    final List<float[]> contour;
    /** Le même, pixel par pixel : c'est lui qui coupe la matière. */
    private final List<float[]> marches = new ArrayList<>();
    /** Plaque brute autour du contour : x0, z0, x1, z1. */
    final float[] plaque;

    /** Découpe (rouge) et travail fait (vert), regardés de dessus dans le cadre de la plaque. */
    private final NativeImage masque = new NativeImage(MASQUE, MASQUE, false);
    private final float[] fait = new float[MASQUE * MASQUE];
    private int image;
    private boolean change = true;
    private Maille enMatiere;

    private record Face(Vector3f[] p, float[][] uv, int couleur, Feuille feuille) {
    }

    /** L'image d'une face : ses pixels, où elle est dans la texture {@code id}. */
    private record Feuille(NativeImage pixels, float u0, float v0, float u1, float v1, int id) {
        static Feuille de(TextureAtlasSprite s) {
            return new Feuille(s.contents().getOriginalImage(), s.getU0(), s.getV0(), s.getU1(), s.getV1(), Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId());
        }

        int pixel(float u, float v) {
            return pixels.getPixelRGBA(Mth.clamp((int) ((u - u0) / (u1 - u0) * pixels.getWidth()), 0, pixels.getWidth() - 1), Mth.clamp((int) ((v - v0) / (v1 - v0) * pixels.getHeight()), 0, pixels.getHeight() - 1));
        }
    }

    /** L'objet à fabriquer. */
    Piece3D(ItemStack stack) {
        this(stack, LONG, true);
    }

    /** Un ingrédient, posé comme il tient tout seul. */
    Piece3D(ItemStack stack, float longueur) {
        this(stack, longueur, false);
    }

    private Piece3D(ItemStack stack, float longueur, boolean travail) {
        this.stack = stack;
        List<Face> faces = faces(stack);
        Vector3f[] b = bornes(faces, new Matrix3f());
        Vector3f d = new Vector3f(b[1]).sub(b[0]);
        float petit = Math.min(d.x, Math.min(d.y, d.z)), grand = Math.max(d.x, Math.max(d.y, d.z));
        float moyen = d.x + d.y + d.z - petit - grand;
        // plat, ou long et fin comme un manche : couché
        debout = petit > 0.55F * moyen && moyen > 0.45F * grand;
        Matrix3f plat = couche(d);
        contour = contour(faces, plat, longueur, marches);
        Matrix3f face = new Matrix3f().rotateY((float) Math.PI);
        poser(maille, faces, debout && !travail ? face : plat, debout && !travail, longueur);
        dressee = debout && travail ? new Maille(0, false, false) : maille;
        if (dressee != maille) poser(dressee, faces, face, true, longueur);
        float x = 0, z = 0;
        for (float[] p : contour) {
            x = Math.max(x, Math.abs(p[0]));
            z = Math.max(z, Math.abs(p[1]));
        }
        plaque = new float[] {-x - 1.3F, -z - 1.1F, x + 1.3F, z + 1.1F};
        decouper();
    }

    /** Hauteur de l'objet terminé, tel que {@link #fini} le montre. */
    float haut() {
        return dressee.max.y;
    }

    /** La couleur moyenne d'un objet : celle de sa poudre ou de son liquide. */
    static float[] couleur(ItemStack stack) {
        double[] c = new double[4];
        for (Face f : faces(stack)) {
            double aire = new Vector3f(f.p[1]).sub(f.p[0]).cross(new Vector3f(f.p[3]).sub(f.p[0])).length();
            for (int i = 0; i < 9; i++) {
                float a = (i % 3 + 0.5F) / 3, b = (i / 3 + 0.5F) / 3;
                float u = Mth.lerp(a, f.uv[0][0], f.uv[2][0]), v = Mth.lerp(b, f.uv[0][1], f.uv[2][1]);
                int p = f.feuille.pixel(u, v);
                int r = p & 255, g = p >> 8 & 255, bl = p >> 16 & 255;
                if ((p >>> 24) < 128) continue;
                // les couleurs vives comptent plus que le blanc de l'étiquette
                double k = aire * (0.08 + (Math.max(r, Math.max(g, bl)) - Math.min(r, Math.min(g, bl))) / 255.0);
                c[0] += r * k * (f.couleur >> 16 & 255) / 255;
                c[1] += g * k * (f.couleur >> 8 & 255) / 255;
                c[2] += bl * k * (f.couleur & 255) / 255;
                c[3] += k;
            }
        }
        return c[3] == 0 ? new float[] {0.8F, 0.8F, 0.75F} : new float[] {(float) (c[0] / c[3] / 255), (float) (c[1] / c[3] / 255), (float) (c[2] / c[3] / 255)};
    }

    // ---- modèle ----

    private static List<Face> faces(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        BakedModel modele = mc.getItemRenderer().getModel(stack, mc.level, null, 0);
        List<BakedQuad> quads = new ArrayList<>();
        RandomSource r = RandomSource.create(42);
        if (!modele.isCustomRenderer()) {
            for (Direction d : Direction.values()) quads.addAll(modele.getQuads(null, d, r));
            quads.addAll(modele.getQuads(null, null, r));
        }
        List<Face> out = new ArrayList<>();
        for (BakedQuad q : quads) {
            int[] v = q.getVertices();
            int pas = v.length / 4;
            Vector3f[] p = new Vector3f[4];
            float[][] uv = new float[4][];
            for (int i = 0; i < 4; i++) {
                p[i] = new Vector3f(Float.intBitsToFloat(v[i * pas]), Float.intBitsToFloat(v[i * pas + 1]), Float.intBitsToFloat(v[i * pas + 2])).mul(16);
                uv[i] = new float[] {Float.intBitsToFloat(v[i * pas + 4]), Float.intBitsToFloat(v[i * pas + 5])};
            }
            int c = q.isTinted() ? mc.getItemColors().getColor(stack, q.getTintIndex()) | 0xFF000000 : -1;
            out.add(new Face(p, uv, c, Feuille.de(q.getSprite())));
        }
        if (out.isEmpty() && stack.getItem() instanceof OutfitPieceItem item) tenue(item, out);
        // un objet dessiné par du code (rare) : un paquet à sa place
        if (out.isEmpty()) {
            TextureAtlasSprite s = mc.getItemRenderer().getItemModelShaper().getItemModel(net.minecraft.world.item.Items.BARREL).getParticleIcon();
            for (Direction d : Direction.values()) {
                Vector3f n = d.step(), u = Math.abs(n.y) > 0.5F ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0), w = new Vector3f(n).cross(u);
                Vector3f[] p = new Vector3f[4];
                for (int i = 0; i < 4; i++) p[i] = new Vector3f(n).mul(3).add(new Vector3f(u).mul(i < 2 ? 3 : -3)).add(new Vector3f(w).mul(i == 0 || i == 3 ? 5 : -5));
                out.add(new Face(p, new float[][] {{s.getU0(), s.getV0()}, {s.getU1(), s.getV0()}, {s.getU1(), s.getV1()}, {s.getU0(), s.getV1()}}, -1, Feuille.de(s)));
            }
        }
        return out;
    }

    /** Les images des vêtements vus récemment, toutes celles d'une pièce mises l'une sous l'autre. */
    private static final Map<OutfitPieceItem, Feuille> TENUES = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<OutfitPieceItem, Feuille> e) {
            if (size() <= 24) return false;
            e.getValue().pixels.close();
            TextureUtil.releaseTextureId(e.getValue().id);
            return true;
        }
    };

    /** Un vêtement ou un accessoire : son modèle porté, au repos, avec sa propre texture. */
    private static void tenue(OutfitPieceItem item, List<Face> out) {
        OutfitModels.Mesh mesh = OutfitModels.mesh(item.piece());
        if (mesh == null) return;
        int n = mesh.textures().size();
        Feuille feuille = TENUES.computeIfAbsent(item, i -> feuille(mesh.textures()));
        OutfitModels.parcourir(mesh, (t, p, uv, normale) -> {
            for (float[] c : uv) c[1] = (Mth.clamp(c[1], 0, 1) + t) / n;
            Vector3f tour = new Vector3f(p[1]).sub(p[0]).cross(new Vector3f(p[2]).sub(p[0]));
            boolean bon = tour.dot(normale) >= 0;
            out.add(bon ? new Face(p, uv, -1, feuille) : new Face(new Vector3f[] {p[3], p[2], p[1], p[0]}, new float[][] {uv[3], uv[2], uv[1], uv[0]}, -1, feuille));
        });
    }

    private static Feuille feuille(List<ResourceLocation> textures) {
        List<NativeImage> images = new ArrayList<>();
        int w = 1, h = 1;
        for (ResourceLocation t : textures) {
            NativeImage image;
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(t)) {
                image = NativeImage.read(in);
            } catch (IOException e) {
                image = new NativeImage(1, 1, true);
            }
            images.add(image);
            w = Math.max(w, image.getWidth());
            h = Math.max(h, image.getHeight());
        }
        NativeImage tout = new NativeImage(w, h * images.size(), false);
        for (int i = 0; i < images.size(); i++) {
            NativeImage a = images.get(i);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) tout.setPixelRGBA(x, i * h + y, a.getPixelRGBA(x * a.getWidth() / w, y * a.getHeight() / h));
            a.close();
        }
        int id = TextureUtil.generateTextureId();
        TextureUtil.prepareImage(id, w, tout.getHeight());
        tout.upload(0, 0, 0, false);
        return new Feuille(tout, 0, 0, 1, 1, id);
    }

    private static Vector3f[] bornes(List<Face> faces, Matrix3f r) {
        Vector3f a = new Vector3f(Float.MAX_VALUE), b = new Vector3f(-Float.MAX_VALUE), v = new Vector3f();
        for (Face f : faces) for (Vector3f p : f.p) {
            r.transform(p, v);
            a.min(v);
            b.max(v);
        }
        return new Vector3f[] {a, b};
    }

    /** Le côté le plus fin vers le haut, le plus long de gauche à droite. */
    private static Matrix3f couche(Vector3f d) {
        Vector3f haut, droite;
        if (d.z <= d.x && d.z <= d.y) {
            haut = new Vector3f(0, 0, 1);
            droite = d.y > d.x * 1.15F ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
        } else if (d.x <= d.y && d.x <= d.z) {
            haut = new Vector3f(1, 0, 0);
            droite = d.y >= d.z ? new Vector3f(0, 1, 0) : new Vector3f(0, 0, -1);
        } else {
            haut = new Vector3f(0, 1, 0);
            droite = d.z > d.x * 1.15F ? new Vector3f(0, 0, -1) : new Vector3f(1, 0, 0);
        }
        Vector3f devant = new Vector3f(droite).cross(haut);
        // lignes : où vont les axes du modèle
        return new Matrix3f(droite.x, haut.x, devant.x, droite.y, haut.y, devant.y, droite.z, haut.z, devant.z);
    }

    private static float echelle(Vector3f[] b, boolean debout, float longueur) {
        float k = Math.min(longueur / Math.max(0.01F, b[1].x - b[0].x), PROFOND * longueur / LONG / Math.max(0.01F, b[1].z - b[0].z));
        return Math.min(k, (debout ? GRAND : EPAIS) * longueur / LONG / Math.max(0.01F, b[1].y - b[0].y));
    }

    private static void poser(Maille maille, List<Face> faces, Matrix3f r, boolean debout, float longueur) {
        Vector3f[] b = bornes(faces, r);
        float k = echelle(b, debout, longueur), cx = (b[0].x + b[1].x) / 2, cz = (b[0].z + b[1].z) / 2;
        maille.image = faces.get(0).feuille.id;
        for (Face f : faces) {
            Vector3f[] p = new Vector3f[4];
            for (int i = 0; i < 4; i++) {
                p[i] = r.transform(f.p[i], new Vector3f());
                p[i].set((p[i].x - cx) * k, (p[i].y - b[0].y) * k, (p[i].z - cz) * k);
            }
            Vector3f n = new Vector3f(p[1]).sub(p[0]).cross(new Vector3f(p[2]).sub(p[0]));
            if (n.lengthSquared() < 1e-10F) n = new Vector3f(p[2]).sub(p[0]).cross(new Vector3f(p[3]).sub(p[0]));
            if (n.lengthSquared() < 1e-10F) continue;
            n.normalize();
            for (int i : new int[] {0, 1, 2, 0, 2, 3}) maille.sommet(p[i].x, p[i].y, p[i].z, f.uv[i][0], f.uv[i][1], f.couleur, n.x, n.y, n.z);
        }
    }

    /** Hauteur du dessus de l'objet à cet endroit (0 : rien). */
    float hauteur(float x, float z) {
        return maille.hauteur(x, z);
    }

    // ---- silhouette ----

    private static List<float[]> contour(List<Face> faces, Matrix3f r, float longueur, List<float[]> marches) {
        Vector3f[] b = bornes(faces, r);
        float k = echelle(b, false, longueur), cx = (b[0].x + b[1].x) / 2, cz = (b[0].z + b[1].z) / 2;
        float demi = longueur * 0.56F, pas = 2 * demi / GRILLE;
        boolean[] plein = new boolean[GRILLE * GRILLE];
        for (Face f : faces) for (int t = 0; t < 2; t++) {
            int[] q = t == 0 ? new int[] {0, 1, 2} : new int[] {0, 2, 3};
            float[][] p = new float[3][];
            for (int i = 0; i < 3; i++) {
                Vector3f v = r.transform(f.p[q[i]], new Vector3f());
                p[i] = new float[] {((v.x - cx) * k + demi) / pas, ((v.z - cz) * k + demi) / pas, f.uv[q[i]][0], f.uv[q[i]][1]};
            }
            remplir(plein, p, f.feuille);
        }
        // les petits vides se bouchent, puis on garde le plus gros morceau
        plein = gonfler(gonfler(plein, true), true);
        plein = gonfler(gonfler(plein, false), false);
        plein = principal(plein);
        List<float[]> bord = suivre(plein);
        int c = bord.size();
        for (int i = 0; i < c; i++) {
            float[] a = bord.get((i + c - 1) % c), p = bord.get(i), q = bord.get((i + 1) % c);
            // seulement les angles
            if (p[0] - a[0] != q[0] - p[0] || p[1] - a[1] != q[1] - p[1]) marches.add(new float[] {p[0] * pas - demi, p[1] * pas - demi});
        }
        List<float[]> out = new ArrayList<>();
        for (float[] p : lisser(bord)) out.add(new float[] {p[0] * pas - demi, p[1] * pas - demi});
        return out;
    }

    private static void remplir(boolean[] plein, float[][] p, Feuille s) {
        int x0 = Mth.clamp(Mth.floor(Math.min(p[0][0], Math.min(p[1][0], p[2][0]))), 0, GRILLE - 1), x1 = Mth.clamp(Mth.ceil(Math.max(p[0][0], Math.max(p[1][0], p[2][0]))), 0, GRILLE - 1);
        int y0 = Mth.clamp(Mth.floor(Math.min(p[0][1], Math.min(p[1][1], p[2][1]))), 0, GRILLE - 1), y1 = Mth.clamp(Mth.ceil(Math.max(p[0][1], Math.max(p[1][1], p[2][1]))), 0, GRILLE - 1);
        float aire = (p[1][0] - p[0][0]) * (p[2][1] - p[0][1]) - (p[2][0] - p[0][0]) * (p[1][1] - p[0][1]);
        if (Math.abs(aire) < 1e-4F) return;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            float px = x + 0.5F, py = y + 0.5F;
            float b = ((px - p[0][0]) * (p[2][1] - p[0][1]) - (p[2][0] - p[0][0]) * (py - p[0][1])) / aire, c = ((p[1][0] - p[0][0]) * (py - p[0][1]) - (px - p[0][0]) * (p[1][1] - p[0][1])) / aire, a = 1 - b - c;
            if (a < -0.02F || b < -0.02F || c < -0.02F) continue;
            if (s.pixel(a * p[0][2] + b * p[1][2] + c * p[2][2], a * p[0][3] + b * p[1][3] + c * p[2][3]) >>> 24 != 0) plein[y * GRILLE + x] = true;
        }
    }

    private static boolean[] gonfler(boolean[] a, boolean plus) {
        boolean[] b = new boolean[a.length];
        for (int y = 0; y < GRILLE; y++) for (int x = 0; x < GRILLE; x++) {
            boolean v = a[y * GRILLE + x];
            for (int k = 0; k < 4 && v != plus; k++) {
                int i = x + (k == 0 ? 1 : k == 1 ? -1 : 0), j = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                boolean w = i >= 0 && j >= 0 && i < GRILLE && j < GRILLE && a[j * GRILLE + i];
                if (w == plus) v = plus;
            }
            b[y * GRILLE + x] = v;
        }
        return b;
    }

    private static boolean[] principal(boolean[] a) {
        int[] zone = new int[a.length];
        int n = 0, mieux = 0, taille = 0;
        for (int d = 0; d < a.length; d++) {
            if (!a[d] || zone[d] != 0) continue;
            int t = 0;
            ArrayDeque<Integer> q = new ArrayDeque<>(List.of(d));
            zone[d] = ++n;
            while (!q.isEmpty()) {
                int i = q.poll(), x = i % GRILLE;
                t++;
                for (int j : new int[] {x > 0 ? i - 1 : -1, x < GRILLE - 1 ? i + 1 : -1, i - GRILLE, i + GRILLE}) if (j >= 0 && j < a.length && a[j] && zone[j] == 0) {
                    zone[j] = n;
                    q.add(j);
                }
            }
            if (t > taille) {
                taille = t;
                mieux = n;
            }
        }
        boolean[] b = new boolean[a.length];
        for (int i = 0; i < a.length; i++) b[i] = n > 0 && zone[i] == mieux;
        return b;
    }

    /** Fait le tour du morceau par les bords des cases. */
    private static List<float[]> suivre(boolean[] a) {
        int d = 0;
        while (d < a.length && !a[d]) d++;
        List<float[]> out = new ArrayList<>();
        if (d == a.length) return List.of(new float[] {30, 40}, new float[] {66, 40}, new float[] {66, 56}, new float[] {30, 56});
        int x = d % GRILLE, y = d / GRILLE, sens = 0, x0 = x, y0 = y;
        int[][] pas = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        do {
            out.add(new float[] {x, y});
            x += pas[sens][0];
            y += pas[sens][1];
            // la matière reste à droite
            for (int k = 3; k <= 6; k++) {
                int s = (sens + k) % 4;
                if (droite(a, x, y, s) && !gauche(a, x, y, s)) {
                    sens = s;
                    break;
                }
            }
        } while ((x != x0 || y != y0) && out.size() < 4000);
        return out;
    }

    private static boolean plein(boolean[] a, int x, int y) {
        return x >= 0 && y >= 0 && x < GRILLE && y < GRILLE && a[y * GRILLE + x];
    }

    private static boolean droite(boolean[] a, int x, int y, int s) {
        return s == 0 ? plein(a, x, y) : s == 1 ? plein(a, x - 1, y) : s == 2 ? plein(a, x - 1, y - 1) : plein(a, x, y - 1);
    }

    private static boolean gauche(boolean[] a, int x, int y, int s) {
        return s == 0 ? plein(a, x, y - 1) : s == 1 ? plein(a, x, y) : s == 2 ? plein(a, x - 1, y) : plein(a, x - 1, y - 1);
    }

    private static List<float[]> lisser(List<float[]> p) {
        for (int t = 0; t < 4; t++) {
            List<float[]> q = new ArrayList<>();
            int n = p.size();
            for (int i = 0; i < n; i++) {
                float[] a = p.get((i + n - 1) % n), b = p.get(i), c = p.get((i + 1) % n);
                q.add(new float[] {(a[0] + 2 * b[0] + c[0]) / 4, (a[1] + 2 * b[1] + c[1]) / 4});
            }
            p = q;
        }
        // un point tous les deux pas : assez pour les courbes
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < p.size(); i += p.size() > 40 ? 2 : 1) out.add(p.get(i));
        return out;
    }

    // ---- plaque et masque ----

    private void decouper() {
        float w = plaque[2] - plaque[0], h = plaque[3] - plaque[1];
        int n = marches.size();
        for (int j = 0; j < MASQUE; j++) for (int i = 0; i < MASQUE; i++) {
            float x = plaque[0] + (i + 0.5F) / MASQUE * w, z = plaque[1] + (j + 0.5F) / MASQUE * h, d2 = 1e9F;
            boolean dedans = false;
            for (int k = 0; k < n; k++) {
                float[] a = marches.get(k), b = marches.get((k + 1) % n);
                float dx = b[0] - a[0], dz = b[1] - a[1], t = Mth.clamp(((x - a[0]) * dx + (z - a[1]) * dz) / Math.max(1e-6F, dx * dx + dz * dz), 0, 1), ex = x - a[0] - t * dx, ez = z - a[1] - t * dz;
                d2 = Math.min(d2, ex * ex + ez * ez);
                if (a[1] > z != b[1] > z && x < (b[0] - a[0]) * (z - a[1]) / (b[1] - a[1]) + a[0]) dedans = !dedans;
            }
            float d = (float) Math.sqrt(d2) * (dedans ? 1 : -1);
            masque.setPixelRGBA(i, j, 0xFF000000 | Math.round(255 * Mth.clamp(0.5F + d / 0.4F, 0, 1)));
        }
    }

    boolean dedans(float x, float z) {
        int i = (int) ((x - plaque[0]) / (plaque[2] - plaque[0]) * MASQUE), j = (int) ((z - plaque[1]) / (plaque[3] - plaque[1]) * MASQUE);
        return i >= 0 && j >= 0 && i < MASQUE && j < MASQUE && (masque.getPixelRGBA(i, j) & 255) > 127;
    }

    void effacer() {
        java.util.Arrays.fill(fait, 0);
        change = true;
    }

    void toutFait() {
        java.util.Arrays.fill(fait, 1);
        change = true;
    }

    /** L'outil passe en (x, z) : le travail avance dans ce rayon. */
    void travailler(float x, float z, float rayon, float force) {
        float w = (plaque[2] - plaque[0]) / MASQUE, h = (plaque[3] - plaque[1]) / MASQUE;
        int i0 = Math.max(0, (int) ((x - rayon - plaque[0]) / w)), i1 = Math.min(MASQUE - 1, (int) ((x + rayon - plaque[0]) / w)), j0 = Math.max(0, (int) ((z - rayon - plaque[1]) / h)), j1 = Math.min(MASQUE - 1, (int) ((z + rayon - plaque[1]) / h));
        for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
            float d = (float) Math.hypot(plaque[0] + (i + 0.5F) * w - x, plaque[1] + (j + 0.5F) * h - z) / rayon;
            if (d < 1) fait[j * MASQUE + i] = Math.min(1, fait[j * MASQUE + i] + force * Math.min(1, 2.2F * (1 - d)));
        }
        change = true;
    }

    /** Part de l'objet déjà travaillée. */
    float avance() {
        float s = 0, n = 0;
        for (int j = 0; j < MASQUE; j += 2) for (int i = 0; i < MASQUE; i += 2) if ((masque.getPixelRGBA(i, j) & 255) > 150) {
            n++;
            s += fait[j * MASQUE + i] > 0.55F ? 1 : fait[j * MASQUE + i];
        }
        return n == 0 ? 1 : s / n;
    }

    /** Un endroit pas encore travaillé, pour l'indiquer au joueur, ou null. */
    float[] oubli() {
        float mieux = 0.5F;
        float[] ou = null;
        for (int j = 4; j < MASQUE; j += 6) for (int i = 4; i < MASQUE; i += 6) if ((masque.getPixelRGBA(i, j) & 255) > 200 && fait[j * MASQUE + i] < mieux) {
            mieux = fait[j * MASQUE + i];
            ou = new float[] {plaque[0] + (i + 0.5F) / MASQUE * (plaque[2] - plaque[0]), plaque[1] + (j + 0.5F) / MASQUE * (plaque[3] - plaque[1])};
        }
        return ou;
    }

    private int image() {
        if (image == 0) {
            image = TextureUtil.generateTextureId();
            TextureUtil.prepareImage(image, MASQUE, MASQUE);
        }
        if (change) {
            change = false;
            for (int j = 0; j < MASQUE; j++) for (int i = 0; i < MASQUE; i++) masque.setPixelRGBA(i, j, masque.getPixelRGBA(i, j) & 0xFFFF00FF | Math.round(255 * fait[j * MASQUE + i]) << 8);
            com.mojang.blaze3d.platform.GlStateManager._bindTexture(image);
            masque.upload(0, 0, 0, 0, 0, MASQUE, MASQUE, true, true, false, false);
        }
        return image;
    }

    /** Relie le masque à un modèle posé. */
    private Scene3D.Pose masquer(Scene3D.Pose p) {
        p.masque = image();
        p.cadre.set(plaque[0], plaque[1], 1 / (plaque[2] - plaque[0]), 1 / (plaque[3] - plaque[1]));
        return p;
    }

    /** L'objet lui-même : {@code matiere} recouvre ce qui n'est pas encore travaillé ; null, ses vraies couleurs. */
    Scene3D.Pose objet(Scene3D s, Matrix4f ou, String matiere) {
        Scene3D.Pose p = s.pose(maille, ou).matiere(0.18F, 0).relief(0.12F);
        if (matiere != null) {
            masquer(p).brut(matiere);
        }
        return p;
    }

    /** L'objet terminé, debout s'il est haut. */
    void fini(Scene3D s, Matrix4f ou) {
        s.pose(dressee, ou).matiere(0.18F, 0).relief(0.12F);
    }

    /** La forme de l'objet dans une seule matière, sous une autre qui s'en va avec le travail. */
    void objetBrut(Scene3D s, Matrix4f ou, String dessous, String dessus) {
        if (enMatiere == null) enMatiere = maille.enMatiere(Maille.image(dessous));
        masquer(s.pose(enMatiere, ou).matiere(0.05F, 0)).brut(dessus);
    }

    /** L'objet coupé en travers à cette abscisse : sa part gauche ou sa part droite. */
    void moitie(Scene3D s, Matrix4f ou, float x, boolean gauche) {
        Scene3D.Pose p = s.pose(maille, ou).matiere(0.3F, 0.3F).relief(0.12F);
        p.cadre.x = x;
        p.coupe.x = gauche ? 3 : 4;
    }

    /** Une plaque de matière coupée selon le contour : {@code dedans} garde la pièce, sinon les chutes. */
    Scene3D.Pose coupee(Scene3D s, Maille plaque, Maille tranche, Matrix4f ou, boolean dedans, float brillance) {
        s.pose(tranche, ou).matiere(brillance, 0);
        Scene3D.Pose p = masquer(s.pose(plaque, ou).matiere(brillance, 0));
        p.coupe.x = dedans ? 1 : 2;
        return p;
    }

    /** La tranche de la coupe, entre deux points du contour (0 à 1), épaisse de {@code y0} à {@code y1}. */
    Maille tranche(Maille m, float y0, float y1, float de, float a, float k) {
        m.vider();
        int n = marches.size();
        for (int i = Math.round(de * n); i < Math.round(a * n); i++) {
            float[] p = marches.get(i % n), q = marches.get((i + 1) % n), no = normale(p, q);
            float u0 = (p[0] + p[1]) * k, u1 = u0 + (float) Math.hypot(q[0] - p[0], q[1] - p[1]) * k, v = (y1 - y0) * k;
            m.face(new Vector3f(p[0], y1, p[1]), new Vector3f(q[0], y1, q[1]), new Vector3f(q[0], y0, q[1]), new Vector3f(p[0], y0, p[1]), new Vector3f(no[0], 0, no[1]), new float[] {u0, 0, u1, v});
        }
        return m;
    }

    private static float[] normale(float[] a, float[] b) {
        float dx = b[0] - a[0], dz = b[1] - a[1], l = Math.max(1e-5F, (float) Math.hypot(dx, dz));
        return new float[] {dz / l, -dx / l};
    }

    private final Map<Integer, float[]> points = new HashMap<>();

    /** Un point sur l'objet, au milieu de sa partie la plus large : {@code i} parmi {@code n}, répartis le long du plus grand côté. */
    float[] point(int i, int n) {
        return points.computeIfAbsent(n * 1000 + i, k -> {
            float w = plaque[2] - plaque[0] - 2.6F, x = -w / 2 + w * (i + 0.5F) / n, pas = 0.2F, z = 0, large = 0, debut = Float.NaN;
            for (float v = plaque[1]; v < plaque[3] + pas; v += pas) {
                // pas dans un trou de l'objet
                boolean plein = dedans(x, v) && maille.hauteur(x, v) > 0.03F;
                if (plein && Float.isNaN(debut)) debut = v;
                if (plein || Float.isNaN(debut)) continue;
                if (v - debut > large) {
                    large = v - debut;
                    z = (v - pas + debut) / 2;
                }
                debut = Float.NaN;
            }
            return new float[] {x, large > 0 ? z : pres(x, 0)};
        });
    }

    /** Le z le plus proche où l'objet a de la matière, sous ce x. */
    float pres(float x, float z) {
        for (float d = 0; d < 20; d += 0.2F) {
            if (dedans(x, z + d)) return z + d + 0.2F;
            if (dedans(x, z - d)) return z - d - 0.2F;
        }
        return z;
    }

    void liberer() {
        maille.close();
        dressee.close();
        if (enMatiere != null) enMatiere.close();
        masque.close();
        if (image != 0) TextureUtil.releaseTextureId(image);
        image = 0;
    }
}
