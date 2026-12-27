package fr.pandoramc.defibrillateur.client;

import java.util.SplittableRandom;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Au moment du choc, de fins arcs électriques courent autour de chaque électrode, avec quelques étincelles. */
final class Arcs {
    /** Durée des arcs, puis des étincelles. */
    private static final float DUREE = 620, VOL = 380;
    /** Un arc garde sa forme quelques centièmes de seconde, puis un autre le remplace. */
    private static final int ARCS = 4, FORME = 75, COUDES = 5, ETINCELLES = 5;
    /** Demi-largeurs, en blocs : le trait clair et son halo. */
    private static final float TRAIT = 0.0036F, HALO = 0.0115F;
    private static final int CLAIR = 0xEAF7FF, BLEU = 0x2F8CFF;
    /** Bord de l'électrode, en pixels. */
    private static final float BORD_X = 1.35F, BORD_Y = 1.75F;

    private Arcs() {}

    /**
     * @param plaque de l'électrode, en pixels, au monde : le corps est vers +z
     * @param choc   moment du choc
     */
    static void dessiner(PoseStack ps, MultiBufferSource.BufferSource buffers, Vec3 camera, Matrix4f plaque, long choc, int electrode) {
        long age = Util.getMillis() - choc;
        if (age < 0 || age > DUREE || Minecraft.getInstance().options.particles().get() == ParticleStatus.MINIMAL) return;
        VertexConsumer vc = buffers.getBuffer(RenderType.debugQuads());
        Vector3f oeil = camera.toVector3f();
        float reste = 1 - age / DUREE;
        for (int n = 0; n < ARCS; n++) {
            long t = age + n * FORME / ARCS;
            SplittableRandom r = hasard(choc, electrode, n, t / FORME);
            // De moins en moins d'arcs jusqu'à la fin.
            if (r.nextDouble() > 0.25F + 0.75F * reste) continue;
            arc(ps, vc, oeil, plaque, r, (0.35F + 0.65F * reste) * (1 - 0.6F * (t % FORME) / FORME));
        }
        for (int n = 0; n < ETINCELLES; n++) etincelle(ps, vc, oeil, plaque, hasard(choc, electrode, n, -1), age);
        buffers.endBatch(RenderType.debugQuads());
    }

    private static SplittableRandom hasard(long choc, int electrode, int n, long forme) {
        return new SplittableRandom(((choc * 31 + electrode) * 31 + n) * 31 + forme);
    }

    private static float entre(SplittableRandom r, float a, float b) {
        return a + (b - a) * (float) r.nextDouble();
    }

    /** Point du bord de l'électrode dans cette direction, écarté de quelques pixels. */
    private static Vector3f bord(float angle, float ecart, float z) {
        float c = Mth.cos(angle), s = Mth.sin(angle), k = Math.min(BORD_X / Math.max(1.0E-3F, Math.abs(c)), BORD_Y / Math.max(1.0E-3F, Math.abs(s)));
        return new Vector3f(c * (k + ecart), s * (k + ecart), z);
    }

    /** Un petit éclair qui saute du bord de l'électrode à la peau, un peu plus loin. */
    private static void arc(PoseStack ps, VertexConsumer vc, Vector3f oeil, Matrix4f plaque, SplittableRandom r, float force) {
        float angle = entre(r, 0, Mth.TWO_PI);
        Vector3f a = bord(angle, 0, -0.1F), b = bord(angle + entre(r, -0.9F, 0.9F), entre(r, 0.8F, 1.9F), 0.1F);
        float haut = entre(r, 0.3F, 0.9F);
        Vector3f[] p = new Vector3f[COUDES + 1];
        for (int i = 0; i <= COUDES; i++) {
            float k = (float) i / COUDES, casse = i == 0 || i == COUDES ? 0 : 0.28F;
            p[i] = plaque.transformPosition(new Vector3f(a).lerp(b, k)
                    .add(entre(r, -casse, casse), entre(r, -casse, casse), -haut * Mth.sin(k * Mth.PI) + entre(r, -casse, casse) * 0.6F));
        }
        for (int i = 0; i < COUDES; i++) trait(ps, vc, oeil, p[i], p[i + 1], HALO, BLEU, 0.5F * force);
        for (int i = 0; i < COUDES; i++) trait(ps, vc, oeil, p[i], p[i + 1], TRAIT, CLAIR, force);
    }

    /** Un point lumineux qui saute de l'électrode et retombe. */
    private static void etincelle(PoseStack ps, VertexConsumer vc, Vector3f oeil, Matrix4f plaque, SplittableRandom r, long age) {
        float t = (age - entre(r, 0, 160)) / VOL;
        if (t <= 0 || t >= 1) return;
        float angle = entre(r, 0, Mth.TWO_PI), loin = entre(r, 1.5F, 3.5F), haut = entre(r, 1.5F, 3.5F);
        Vector3f p = plaque.transformPosition(bord(angle, loin * t, -haut * Mth.sin(t * Mth.PI * 0.8F)));
        Vector3f q = plaque.transformPosition(bord(angle, loin * (t - 0.06F), -haut * Mth.sin((t - 0.06F) * Mth.PI * 0.8F)));
        trait(ps, vc, oeil, q, p, HALO * 0.8F, BLEU, 0.5F * (1 - t));
        trait(ps, vc, oeil, q, p, TRAIT * 1.4F, CLAIR, 1 - t);
    }

    /** Un trait plat tourné vers l'œil, plus fin de près ; le trait clair passe juste devant son halo. */
    private static void trait(PoseStack ps, VertexConsumer vc, Vector3f oeil, Vector3f de, Vector3f vers, float large, int couleur, float force) {
        Vector3f vue = new Vector3f(oeil).sub(de), sens = new Vector3f(vers).sub(de), cote = new Vector3f(sens).cross(vue);
        if (cote.lengthSquared() < 1.0E-12F) return;
        large *= Mth.clamp(vue.length() / 1.8F, 0.4F, 1.5F);
        cote.normalize(large);
        // Les bouts se recouvrent un peu, pour ne pas laisser de trou dans les coudes.
        sens.normalize(large * 0.6F);
        vue.normalize(0.012F - large * 0.5F);
        Vector3f a = new Vector3f(de).sub(sens).add(vue), b = new Vector3f(vers).add(sens).add(vue);
        int c = Math.round(255 * Mth.clamp(force, 0F, 1F)) << 24 | couleur;
        vc.addVertex(ps.last(), a.x + cote.x, a.y + cote.y, a.z + cote.z).setColor(c);
        vc.addVertex(ps.last(), b.x + cote.x, b.y + cote.y, b.z + cote.z).setColor(c);
        vc.addVertex(ps.last(), b.x - cote.x, b.y - cote.y, b.z - cote.z).setColor(c);
        vc.addVertex(ps.last(), a.x - cote.x, a.y - cote.y, a.z - cote.z).setColor(c);
    }
}
