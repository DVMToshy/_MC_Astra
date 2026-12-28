package fr.pandoramc.mob.client;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.PandoraMC;
import org.jetbrains.annotations.Nullable;

/**
 * Modèle d'un monstre exporté de Blender (fichier assets/pandoramc/mob/&lt;id&gt;.bin) : un squelette, les faces
 * accrochées à chaque os, et les animations image par image (24 par seconde).
 * Une pose = 7 nombres par os : position (x, y, z) puis rotation (quaternion x, y, z, w), dans le repère
 * des modèles de Minecraft (en blocs, y vers le bas, l'avant vers -z).
 *
 * <p>Format 2 (animaux) : au lieu de faces rigides, une peau souple dont chaque point suit jusqu'à quatre os, en deux
 * finesses (de près, de loin). Voir {@link Peau}.
 */
public final class MobGeo {
    /** Nombres par face : normale (3) puis 4 sommets (x, y, z, u, v). */
    public static final int QUAD = 23;

    /** {@code distance} : blocs parcourus pendant un cycle à la taille 1 (0 : sur place, ou format 1). */
    public record Anim(int frames, float fps, float[] data, float distance) {}

    /**
     * Morceau de peau souple. {@code os} : l'os qui permet de le cacher (cornes du mâle, laine, collier…), -1 = toujours visible.
     * Chaque point a une place et une normale au repos, quatre os et leurs poids ; chaque face a quatre points et leurs coins de texture.
     */
    public record Peau(int os, float[] places, float[] normales, int[] bones, float[] poids, int[] faces, float[] uv, boolean[] lueur) {
        public int points() {
            return places.length / 3;
        }
    }

    private static final Map<String, MobGeo> CACHE = new HashMap<>();

    public final String[] names;
    public final int[] parent;
    public final int[][] children;
    public final int[] roots;
    /** Faces de chaque os, et celles qui brillent dans le noir (yeux). */
    public final float[][] quads, glow;
    private final Map<String, Anim> anims;
    /** Place de chaque os au repos (3 nombres par os), et la peau par finesse ; null au format 1. */
    public final float @Nullable [] rest;
    public final Peau @Nullable [][] peau;

    private MobGeo(String[] names, int[] parent, float[][] quads, float[][] glow, Map<String, Anim> anims,
                   float @Nullable [] rest, Peau @Nullable [][] peau) {
        this.rest = rest;
        this.peau = peau;
        this.names = names;
        this.parent = parent;
        this.quads = quads;
        this.glow = glow;
        this.anims = anims;
        List<List<Integer>> kids = new ArrayList<>();
        for (int i = 0; i < names.length; i++) kids.add(new ArrayList<>());
        List<Integer> top = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            if (parent[i] >= 0 && parent[i] < names.length) kids.get(parent[i]).add(i);
            else top.add(i);
        }
        children = new int[names.length][];
        for (int i = 0; i < names.length; i++) children[i] = kids.get(i).stream().mapToInt(Integer::intValue).toArray();
        roots = top.stream().mapToInt(Integer::intValue).toArray();
    }

    public static synchronized MobGeo get(String id) {
        return CACHE.computeIfAbsent(id, MobGeo::load);
    }

    public int bones() {
        return names.length;
    }

    /** Numéro d'un os, ou -1. */
    public int bone(String name) {
        for (int i = 0; i < names.length; i++) if (names[i].equals(name)) return i;
        return -1;
    }

    public @Nullable Anim anim(String name) {
        return anims.get(name);
    }

    private static MobGeo load(String id) {
        String path = "/assets/pandoramc/mob/" + id + ".bin";
        try (InputStream raw = MobGeo.class.getResourceAsStream(path)) {
            if (raw == null) throw new IOException("fichier absent");
            DataInputStream in = new DataInputStream(new BufferedInputStream(raw));
            if (in.readInt() != 0x50414E44) throw new IOException("format inconnu");
            int version = in.readInt();
            if (version == 2) return souple(in);
            if (version != 1) throw new IOException("format inconnu");
            in.readInt(); // largeur de la texture
            in.readInt(); // hauteur de la texture
            int n = in.readInt();
            String[] names = new String[n];
            int[] parent = new int[n];
            float[][] quads = new float[n][];
            float[][] glow = new float[n][];
            for (int b = 0; b < n; b++) {
                names[b] = in.readUTF();
                parent[b] = in.readInt();
                quads[b] = floats(in, in.readInt() * QUAD);
                glow[b] = floats(in, in.readInt() * QUAD);
            }
            Map<String, Anim> anims = new HashMap<>();
            int count = in.readInt();
            for (int a = 0; a < count; a++) {
                String name = in.readUTF();
                int frames = in.readInt();
                float fps = in.readFloat();
                anims.put(name, new Anim(frames, fps, floats(in, frames * n * 7), 0F));
            }
            return new MobGeo(names, parent, quads, glow, anims, null, null);
        } catch (IOException | RuntimeException e) {
            PandoraMC.LOGGER.error("PandoraMC : modèle de monstre illisible ({})", path, e);
            return new MobGeo(new String[0], new int[0], new float[0][], new float[0][], new HashMap<>(), null, null);
        }
    }

    private static MobGeo souple(DataInputStream in) throws IOException {
        in.readInt(); // largeur de la texture
        in.readInt(); // hauteur de la texture
        int n = in.readInt();
        String[] names = new String[n];
        int[] parent = new int[n];
        float[] rest = new float[n * 3];
        for (int b = 0; b < n; b++) {
            names[b] = in.readUTF();
            parent[b] = in.readInt();
            for (int k = 0; k < 3; k++) rest[b * 3 + k] = in.readFloat();
        }
        Peau[][] peau = new Peau[in.readInt()][in.readInt()];
        for (Peau[] finesse : peau) for (int g = 0; g < finesse.length; g++) {
            String nom = in.readUTF();
            int os = -1;
            for (int b = 0; b < n; b++) if (names[b].equals(nom)) os = b;
            int points = in.readInt(), faces = in.readInt();
            float[] places = floats(in, points * 3), normales = new float[points * 3], poids = new float[points * 4];
            for (int i = 0; i < normales.length; i++) normales[i] = in.readByte() / 127F;
            int[] bones = new int[points * 4], quatre = new int[faces * 4];
            for (int i = 0; i < bones.length; i++) bones[i] = in.readUnsignedByte();
            for (int i = 0; i < poids.length; i++) poids[i] = in.readUnsignedByte() / 255F;
            for (int i = 0; i < quatre.length; i++) quatre[i] = in.readUnsignedShort();
            float[] uv = new float[faces * 8];
            for (int i = 0; i < uv.length; i++) uv[i] = in.readUnsignedShort() / 65535F;
            boolean[] lueur = new boolean[faces];
            for (int i = 0; i < faces; i++) lueur[i] = in.readBoolean();
            finesse[g] = new Peau(os, places, normales, bones, poids, quatre, uv, lueur);
        }
        Map<String, Anim> anims = new HashMap<>();
        int count = in.readInt();
        for (int a = 0; a < count; a++) {
            String name = in.readUTF();
            int frames = in.readInt();
            float fps = in.readFloat(), distance = in.readFloat();
            float[] data = new float[frames * n * 7];
            for (int i = 0; i < data.length; i++) data[i] = in.readShort() / (i % 7 < 3 ? 8192F : 32767F);
            anims.put(name, new Anim(frames, fps, data, distance));
        }
        return new MobGeo(names, parent, new float[n][0], new float[n][0], anims, rest, peau);
    }

    private static float[] floats(DataInputStream in, int count) throws IOException {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) out[i] = in.readFloat();
        return out;
    }

    /**
     * Pose de l'animation à l'image {@code frame} (interpolée entre deux images) écrite dans {@code out}.
     * En boucle, la dernière image enregistrée répète la première.
     */
    public void sample(Anim anim, float frame, boolean loop, float[] out) {
        int last = anim.frames() - 1;
        if (last <= 0) {
            frame = 0F;
        } else if (loop) {
            frame = frame % last;
            if (frame < 0F) frame += last;
        } else {
            frame = Math.max(0F, Math.min(last, frame));
        }
        int f0 = (int) Math.floor(frame);
        int f1 = Math.min(f0 + 1, Math.max(last, 0));
        float k = frame - f0;
        int stride = names.length * 7;
        float[] d = anim.data();
        int a = f0 * stride, b = f1 * stride;
        for (int i = 0; i < stride; i += 7) {
            for (int j = 0; j < 3; j++) out[i + j] = d[a + i + j] + (d[b + i + j] - d[a + i + j]) * k;
            mixRotation(d, a + i + 3, d, b + i + 3, k, out, i + 3);
        }
    }

    /** {@code pose} glisse vers {@code other} : poids 0 = inchangée, 1 = l'autre pose. */
    public void blend(float[] pose, float[] other, float weight) {
        blend(pose, other, weight, null);
    }

    /** Pareil, mais seulement pour les os marqués vrais dans {@code only} (null = tous). */
    public void blend(float[] pose, float[] other, float weight, boolean @Nullable [] only) {
        if (weight <= 0F) return;
        float w = Math.min(1F, weight);
        for (int i = 0; i < names.length * 7; i += 7) {
            if (only != null && !only[i / 7]) continue;
            for (int j = 0; j < 3; j++) pose[i + j] += (other[i + j] - pose[i + j]) * w;
            mixRotation(pose, i + 3, other, i + 3, w, pose, i + 3);
        }
    }

    /** Mélange de deux rotations (quaternions), par le chemin le plus court. */
    private static void mixRotation(float[] p, int pi, float[] q, int qi, float w, float[] out, int oi) {
        float dot = p[pi] * q[qi] + p[pi + 1] * q[qi + 1] + p[pi + 2] * q[qi + 2] + p[pi + 3] * q[qi + 3];
        float s = dot < 0F ? -1F : 1F;
        float x = p[pi] + (s * q[qi] - p[pi]) * w;
        float y = p[pi + 1] + (s * q[qi + 1] - p[pi + 1]) * w;
        float z = p[pi + 2] + (s * q[qi + 2] - p[pi + 2]) * w;
        float ww = p[pi + 3] + (s * q[qi + 3] - p[pi + 3]) * w;
        float len = (float) Math.sqrt(x * x + y * y + z * z + ww * ww);
        if (len < 1.0e-6F) {
            x = 0F;
            y = 0F;
            z = 0F;
            ww = 1F;
            len = 1F;
        }
        out[oi] = x / len;
        out[oi + 1] = y / len;
        out[oi + 2] = z / len;
        out[oi + 3] = ww / len;
    }
}
