package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Poses de mort des PNJ humains (marchands et bandits), et des joueurs dans le coma. À la mort, le serveur essaie toutes les poses autour du
 * corps (sol, marches, murs, vide) et choisit celle qui passe le mieux, dans le sens du coup reçu. Le client
 * recalcule ensuite les mêmes positions, en posant chaque bras et chaque jambe sur le sol qu'il a dessous.
 *
 * <p>Repère d'une pose : {@code h} = direction (à plat) du bassin vers la tête, {@code s} = son côté. Les angles
 * des membres partent de {@code h} et tournent vers {@code s}.
 */
public final class Morts {
    /** Où une pose est possible. */
    private enum Lieu { LIBRE, SERRE, MUR, BORD_TETE, BORD_JAMBES }

    /** Élévation d'un membre calculée d'après le sol. */
    private static final float SOL = Float.NaN;

    /** Un membre : angle à plat depuis {@code h}, et élévation ({@link #SOL} = posé sur le sol). */
    private record Membre(float angle, float elevation) {}

    private static Membre m(float angle) {
        return new Membre(angle, SOL);
    }

    /**
     * @param redresse angle du buste au-dessus de l'horizontale
     * @param penche   buste penché vers {@code s}
     * @param roulis   0 = sur le dos, 180 = sur le ventre, 90 = sur le côté droit, -90 = sur le côté gauche
     * @param tete     tête : tournée, levée, penchée
     * @param membres  bras droit, bras gauche, jambe droite, jambe gauche
     */
    private record Pose(Lieu lieu, float redresse, float penche, float roulis, float[] tete, Membre... membres) {}

    private static float[] tete(float tourne, float leve, float penche) {
        return new float[] {tourne, leve, penche};
    }

    private static final Pose[] POSES = {
            // Sur le dos : bras en croix, un bras au-dessus de la tête et l'autre sur le ventre, bras le long du corps.
            new Pose(Lieu.LIBRE, 0, 0, 0, tete(25, 0, 0), m(75), m(-100), m(163), m(-158)),
            new Pose(Lieu.LIBRE, 0, 0, 0, tete(-35, 0, 0), m(32), new Membre(152, 22), m(172), m(-150)),
            new Pose(Lieu.LIBRE, 0, 0, 0, tete(12, 0, 0), m(152), m(-140), m(174), m(-170)),
            // Sur le ventre : bras en avant, un bras le long du corps et une jambe écartée.
            new Pose(Lieu.LIBRE, 0, 0, 180, tete(78, 0, 0), m(-35), m(60), m(-164), m(172)),
            new Pose(Lieu.LIBRE, 0, 0, 180, tete(-78, 0, 0), m(-150), m(42), m(-172), m(142)),
            // Sur le côté droit, sur le côté gauche, recroquevillé.
            new Pose(Lieu.LIBRE, 0, 0, 70, tete(15, 0, -14), m(70), m(112), m(155), m(128)),
            new Pose(Lieu.LIBRE, 0, 0, -70, tete(-15, 0, 14), m(-125), m(-62), m(-128), m(-160)),
            new Pose(Lieu.SERRE, 0, 0, 78, tete(0, -35, -10), m(88), m(125), m(108), m(96)),
            // Contre un mur : assis, assis penché, à moitié allongé, affalé face au mur.
            new Pose(Lieu.MUR, 78, 0, 0, tete(12, -38, 6), m(125), m(-130), m(166), m(-168)),
            new Pose(Lieu.MUR, 74, 20, 0, tete(-10, -28, -22), m(95), m(-160), m(172), m(-150)),
            new Pose(Lieu.MUR, 38, 0, 0, tete(-15, -30, 0), m(100), m(-135), m(170), m(-160)),
            new Pose(Lieu.MUR, 52, 0, 180, tete(55, 10, 0), m(-75), m(65), m(-163), m(170)),
            // Au bord du vide : le buste qui pend, ou les jambes.
            new Pose(Lieu.BORD_TETE, -58, 0, 180, tete(10, 12, 0), m(-20), m(25), m(-166), m(171)),
            new Pose(Lieu.BORD_JAMBES, 0, 0, 0, tete(-20, 0, 0), m(80), m(-125), m(172), m(-166)),
    };

    private static final float[] TOURNER = {0, 25, -25, 50, -50, 90, -90, 135, -135, 180};
    /** Décalage du bassin quand il tombe : d'abord vers la tête, sinon vers les pieds s'il manque de place. */
    private static final float[] DECALER = {0.15F, -0.35F};

    private static final float BASSIN = 0.75F, COU = 0.75F, EPAULE_X = 0.3125F, EPAULE_Y = 0.625F, HANCHE_X = 0.119F;
    public static final float BRAS = 0.625F, JAMBE = 0.75F;
    private static final Vector3f HAUT = new Vector3f(0, 1, 0);

    private Morts() {}

    /** Un PNJ humain qui prend une pose de mort (valeur synchronisée : pose + 1, orientation, décalage x et z). */
    public interface Cadavre {
        Quaternionf poseMort();

        void poseMort(Quaternionf pose);
    }

    /** La même pose pour un corps tourné de {@code tour} degrés de plus ; adossé à un mur ou au bord du vide, il se couche. */
    public static Quaternionf tourne(Quaternionf pose, float tour) {
        Lieu lieu = POSES[Mth.clamp((int) pose.x - 1, 0, POSES.length - 1)].lieu;
        boolean couche = lieu == Lieu.LIBRE || lieu == Lieu.SERRE;
        Vec3 d = couche ? new Vec3(pose.z, 0, pose.w).yRot(-tour * Mth.DEG_TO_RAD) : Vec3.ZERO;
        return new Quaternionf(couche ? pose.x : 1, pose.y + tour, (float) d.x, (float) d.z);
    }

    // ---- côté serveur : choix de la pose ----

    /** Suivi d'un PNJ mort sur le serveur : le sens du coup, et l'endroit où sa pose a été choisie. */
    public static final class Suivi {
        private float sens;
        private @Nullable Vec3 choisie;

        /** À appeler à la mort, serveur seulement. */
        public <T extends LivingEntity & Cadavre> void mort(T e, DamageSource source) {
            sens = sens(e, source);
            // Il s'écroule sur place au lieu de glisser debout.
            e.setDeltaMovement(e.getDeltaMovement().multiply(0.2, 1.0, 0.2));
            choose(e);
        }

        /** À chaque tick de mort, serveur seulement : s'il est tombé plus loin, il prend la pose qui va à cet endroit. */
        public <T extends LivingEntity & Cadavre> void tick(T e) {
            if (choisie == null && e.poseMort().x >= 1F) {
                // Il a été porté puis reposé : il garde sa pose.
                sens = e.poseMort().y;
                choisie = e.position();
            } else if (choisie == null) {
                // Cadavre rechargé avec le monde.
                sens = e.yBodyRot + 180F;
                e.setPose(net.minecraft.world.entity.Pose.DYING);
                choose(e);
            } else if (e.onGround() && e.position().distanceToSqr(choisie) > 0.3 * 0.3) {
                choose(e);
            }
        }

        private <T extends LivingEntity & Cadavre> void choose(T e) {
            choisie = e.position();
            e.poseMort(choisir(e, sens, false));
        }
    }

    /** Vers où il tombe : dans le sens du coup reçu, ou en arrière sans origine (chute, faim…). */
    public static float sens(LivingEntity e, DamageSource source) {
        Vec3 from = source.getSourcePosition();
        double dx = from == null ? 0 : e.getX() - from.x, dz = from == null ? 0 : e.getZ() - from.z;
        return dx * dx + dz * dz < 1.0E-3 ? e.yBodyRot + 180F : (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
    }

    /** La pose qui passe le mieux là où il est ; {@code dos} : seulement celles où il finit sur le dos, face au ciel. */
    public static Quaternionf choisir(LivingEntity e, float sens, boolean dos) {
        Vec3 pos = e.position();
        return choisir(new Terrain(e.level(), pos), pos, sens, e.yBodyRot, e.getRandom(), dos);
    }

    private static Quaternionf choisir(Terrain t, Vec3 pos, float sens, float regard, RandomSource random, boolean dos) {
        Quaternionf best = new Quaternionf(1, sens, 0, 0);
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < POSES.length; i++) {
            Pose p = POSES[i];
            if (dos && p.roulis != 0) continue;
            float envie = random.nextFloat() * 1.2F + (p.lieu == Lieu.SERRE ? 1.2F : 0F);
            for (Quaternionf q : essais(i, p, t, pos, sens, random)) {
                float score = envie + note(p, solve(t, pos, q), t, pos, q.y, sens, regard);
                if (score < bestScore) {
                    bestScore = score;
                    best = q;
                }
            }
        }
        return best;
    }

    /** Les orientations et places possibles pour cette pose, ici. */
    private static List<Quaternionf> essais(int i, Pose p, Terrain t, Vec3 pos, float sens, RandomSource random) {
        List<Quaternionf> out = new ArrayList<>();
        if (p.lieu == Lieu.LIBRE || p.lieu == Lieu.SERRE) {
            float jitter = random.nextFloat() * 20F - 10F;
            for (float turn : TOURNER) {
                float yaw = sens + turn + jitter;
                Vector3f h = dir(yaw);
                for (float d : DECALER) out.add(new Quaternionf(i + 1, yaw, h.x * d, h.z * d));
            }
            return out;
        }
        for (int k = 0; k < 4; k++) {
            Vector3f d = dir(k * 90F);
            if (p.lieu == Lieu.MUR) {
                float wall = mur(t, pos, d);
                if (wall > 1.1F) continue;
                float a = p.redresse * Mth.DEG_TO_RAD;
                // Distance du bassin au mur pour que le haut du buste (et la tête) touche sans rentrer dedans.
                float gap = p.roulis == 0 ? COU * Mth.cos(a) + 0.2F : (COU + 0.25F) * Mth.cos(a) + 0.25F * Mth.sin(a) + 0.02F;
                float off = wall - gap;
                if (Math.abs(off) > 0.75F) continue;
                // Décalé le long du mur aussi, pour ne pas finir dans le coin.
                for (float side : new float[] {0, 0.3F, -0.3F}) {
                    out.add(new Quaternionf(i + 1, k * 90F + random.nextFloat() * 8F - 4F, d.x * off - d.z * side, d.z * off + d.x * side));
                }
            } else {
                float edge = bord(t, pos, d);
                if (edge > 0.8F) continue;
                if (p.lieu == Lieu.BORD_TETE) out.add(new Quaternionf(i + 1, k * 90F, d.x * (edge - 0.02F), d.z * (edge - 0.02F)));
                else out.add(new Quaternionf(i + 1, k * 90F + 180F, d.x * (edge - 0.1F), d.z * (edge - 0.1F)));
            }
        }
        return out;
    }

    /** Distance du mur dans cette direction (assez large et haut pour s'y adosser), ou une grande valeur. */
    private static float mur(Terrain t, Vec3 pos, Vector3f d) {
        float min = 9F, max = 0F;
        for (float side : new float[] {-0.2F, 0.2F}) {
            for (float y : new float[] {0.3F, 0.85F}) {
                float hit = 9F;
                for (float a = 0.1F; a <= 1.15F; a += 0.05F) {
                    if (t.plein(pos.x + d.x * a - d.z * side, pos.y + y, pos.z + d.z * a + d.x * side)) {
                        hit = a - 0.025F;
                        break;
                    }
                }
                min = Math.min(min, hit);
                max = Math.max(max, hit);
            }
        }
        return max - min > 0.15F ? 9F : min;
    }

    /** Distance du bord du vide (plus de 0,9 bloc de profondeur, rien devant) dans cette direction. */
    private static float bord(Terrain t, Vec3 pos, Vector3f d) {
        if (Double.isNaN(t.sol(pos.x - d.x * 0.3, pos.y, pos.z - d.z * 0.3, 0.3F))) return 9F;
        for (float a = -0.3F; a <= 0.8F; a += 0.05F) {
            double x = pos.x + d.x * a, z = pos.z + d.z * a;
            if (t.plein(x, pos.y + 0.3, z)) return 9F;
            if (t.sol(x, pos.y, z, 0.3F) > pos.y - 0.9) continue;
            for (float b = 0.15F; b <= 0.6F; b += 0.15F) {
                double x2 = x + d.x * b, z2 = z + d.z * b;
                if (t.plein(x2, pos.y + 0.2, z2) || t.sol(x2, pos.y, z2, 0.3F) > pos.y - 0.9) return 9F;
            }
            return a;
        }
        return 9F;
    }

    /** Plus c'est petit, mieux c'est : corps dans un bloc, dans le vide, ou qui ne tombe pas dans le sens du coup. */
    private static float note(Pose p, Corpse c, Terrain t, Vec3 pos, float yaw, float sens, float regard) {
        float score = 0;
        Vector3f right = c.torso.transform(new Vector3f(1, 0, 0)), up = c.torso.transform(new Vector3f(0, 1, 0));
        Vector3f front = c.torso.transform(new Vector3f(0, 0, -1));
        for (float d = 0F; d <= 1.01F; d += 0.2F) {
            for (int side = -1; side <= 1; side++) {
                double x = pos.x + c.pelvis.x + up.x * d + right.x * side * 0.25, y = pos.y + c.pelvis.y + up.y * d + right.y * side * 0.25 + 0.03,
                        z = pos.z + c.pelvis.z + up.z * d + right.z * side * 0.25;
                if (t.plein(x, y, z)) score += 2.5F;
            }
        }
        for (int i = 0; i < 4; i++) {
            Vector3f from = c.pivot(i, c.torso, c.pelvis), v = c.limbs[i].transform(new Vector3f(0, -1, 0));
            for (float f = 0.5F; f <= 1F; f += 0.5F) {
                float l = f * longueur(i);
                if (t.plein(pos.x + from.x + v.x * l, pos.y + from.y + v.y * l + 0.05, pos.z + from.z + v.z * l)) score += 0.8F;
            }
        }
        if (p.lieu == Lieu.LIBRE || p.lieu == Lieu.SERRE) {
            // Buste et bassin posés sur quelque chose.
            if (Double.isNaN(t.sol(pos.x + c.pelvis.x, pos.y, pos.z + c.pelvis.z, 0.7F))) score += 6F;
            if (Double.isNaN(t.sol(pos.x + c.pelvis.x + up.x * 0.6, pos.y, pos.z + c.pelvis.z + up.z * 0.6, 0.7F))) score += 3F;
        } else {
            score -= p.lieu == Lieu.MUR ? 1.1F : 0.9F;
        }
        // Il tombe dans le sens du coup…
        score += Math.abs(Mth.wrapDegrees(yaw - sens)) / 180F * (p.lieu == Lieu.BORD_JAMBES ? 0.8F : 1.6F);
        // … et garde à peu près le côté qu'il présentait : touché de face, il finit sur le dos.
        if (p.lieu != Lieu.BORD_JAMBES) {
            float dot = dir(regard).dot(dir(yaw));   // 1 = il tombe vers l'avant
            float ventre = Mth.clamp(-front.y, -1F, 1F);
            if (p.lieu == Lieu.MUR) ventre = p.roulis == 0 ? -1F : 1F;
            score += Math.abs(dot - ventre) * 0.6F;
        }
        return score;
    }

    /** Les yeux d'un corps couché, par rapport à l'entité. */
    public static Vec3 yeux(Corpse c) {
        Vector3f v = c.torso.transform(new Vector3f(0, 0.75F, 0)).add(c.head.transform(new Vector3f(0, 0.25F, -0.3F))).add(c.pelvis);
        return new Vec3(v.x, v.y, v.z);
    }

    // ---- pose calculée sur le terrain ----

    private static float longueur(int limb) {
        return limb < 2 ? BRAS : JAMBE;
    }

    /** Position complète du corps, dans les axes du monde, par rapport aux pieds de l'entité. */
    public static final class Corpse {
        public final Vector3f pelvis = new Vector3f();
        public final Quaternionf torso = new Quaternionf(), head = new Quaternionf();
        /** Bras droit, bras gauche, jambe droite, jambe gauche. */
        public final Quaternionf[] limbs = {new Quaternionf(), new Quaternionf(), new Quaternionf(), new Quaternionf()};
        /** Hauteur du sol sous le bassin. */
        public float ground;

        /** Épaule ou hanche de ce membre. */
        public Vector3f pivot(int limb, Quaternionf q, Vector3f from) {
            float side = limb % 2 == 0 ? 1F : -1F;
            Vector3f v = limb < 2 ? new Vector3f(side * EPAULE_X, EPAULE_Y, 0) : new Vector3f(side * HANCHE_X, 0, 0);
            return q.transform(v).add(from);
        }
    }

    /** Direction à plat d'une orientation de Minecraft (0 = sud, 90 = ouest). */
    private static Vector3f dir(float yaw) {
        float a = yaw * Mth.DEG_TO_RAD;
        return new Vector3f(-Mth.sin(a), 0, Mth.cos(a));
    }

    /** Orientation d'un PNJ debout qui regarde par là. */
    public static Quaternionf debout(float yaw) {
        return new Quaternionf().rotationY((180F - yaw) * Mth.DEG_TO_RAD);
    }

    /** Pose synchronisée → position du corps à cet endroit. */
    public static Corpse solve(BlockGetter level, Vec3 pos, Quaternionf data) {
        return solve(new Terrain(level, pos), pos, data);
    }

    private static Corpse solve(Terrain t, Vec3 pos, Quaternionf data) {
        Pose p = POSES[Mth.clamp((int) data.x - 1, 0, POSES.length - 1)];
        Corpse c = new Corpse();
        Vector3f h = dir(data.y), s = new Vector3f(HAUT).cross(h);
        double px = pos.x + data.z, pz = pos.z + data.w;
        // Bassin : posé sur le plus haut des points qu'il a dessous.
        double ground = Double.NaN;
        for (float[] o : new float[][] {{0, 0}, {0.1F, 0}, {-0.1F, 0}, {0, 0.1F}, {0, -0.1F}}) {
            double g = t.sol(px + o[0], pos.y, pz + o[1], 0.7F);
            if (!Double.isNaN(g) && (Double.isNaN(ground) || g > ground)) ground = g;
        }
        c.ground = Double.isNaN(ground) ? 0F : (float) (ground - pos.y);
        float roll = p.roulis * Mth.DEG_TO_RAD;
        float thick = Math.abs(Mth.cos(roll)) * 0.125F + Math.abs(Mth.sin(roll)) * 0.25F;
        c.pelvis.set(data.z, c.ground + thick + 0.005F, data.w);

        // Buste : l'angle de la pose, ou la pente du sol (marches, dalles, bosses) s'il est allongé.
        float tilt = p.redresse * Mth.DEG_TO_RAD;
        if (p.redresse == 0) {
            float slope = -1F;
            for (float d = 0.4F; d <= 1.01F; d += 0.15F) {
                double g = t.sol(px + h.x * d, pos.y + c.ground, pz + h.z * d, 0.8F);
                if (!Double.isNaN(g)) slope = Math.max(slope, (float) Mth.atan2(g - pos.y - c.ground, d));
            }
            tilt = Mth.clamp(slope, -0.9F, 0.9F) + (Math.abs(p.roulis) < 45 || p.roulis == 180 ? 0.1F : 0F);
        }
        Vector3f up = new Vector3f(h).mul(Mth.cos(tilt)).add(0, Mth.sin(tilt), 0);
        Vector3f normal = new Vector3f(h).mul(-Mth.sin(tilt)).add(0, Mth.cos(tilt), 0);
        Vector3f front = normal.mul(Mth.cos(roll)).add(new Vector3f(s).mul(Mth.sin(roll)));
        if (p.penche != 0) {
            Quaternionf lean = new Quaternionf().rotationAxis(p.penche * Mth.DEG_TO_RAD, new Vector3f(up).cross(s).normalize());
            lean.transform(up);
            lean.transform(front);
        }
        Vector3f back = new Vector3f(front).negate(), right = new Vector3f(up).cross(back);
        c.torso.setFromNormalized(new Matrix3f(right, up, back));
        c.head.set(c.torso).rotateY(p.tete[0] * Mth.DEG_TO_RAD).rotateX(p.tete[1] * Mth.DEG_TO_RAD).rotateZ(p.tete[2] * Mth.DEG_TO_RAD);

        for (int i = 0; i < 4; i++) {
            Vector3f from = c.pivot(i, c.torso, c.pelvis);
            Vector3f v = membre(t, pos, from, h, s, p.membres[i], longueur(i));
            orienter(c.limbs[i].set(c.torso), v);
        }
        return c;
    }

    /** Tourne un membre (au plus court) pour qu'il pointe dans cette direction. */
    public static void orienter(Quaternionf limb, Vector3f v) {
        Vector3f now = limb.transform(new Vector3f(0, -1, 0));
        limb.premul(new Quaternionf().rotationTo(now, v));
    }

    /** Direction d'un membre : posé sur le sol, dévié s'il rencontre un mur, pendant s'il est au-dessus du vide. */
    private static Vector3f membre(Terrain t, Vec3 pos, Vector3f from, Vector3f h, Vector3f s, Membre m, float length) {
        Vector3f first = null;
        for (float turn : new float[] {0, 15, -15, 30, -30, 50, -50, 75, -75}) {
            float a = (m.angle + turn) * Mth.DEG_TO_RAD;
            Vector3f flat = new Vector3f(h).mul(Mth.cos(a)).add(new Vector3f(s).mul(Mth.sin(a)));
            float e = Float.isNaN(m.elevation) ? pente(t, pos, from, flat, length) : m.elevation * Mth.DEG_TO_RAD;
            Vector3f v = flat.mul(Mth.cos(e)).add(0, Mth.sin(e), 0);
            if (first == null) first = v;
            boolean free = true;
            for (float f = 0.5F; f <= 1.05F && free; f += 0.25F) {
                float l = f * length;
                free = !t.plein(pos.x + from.x + v.x * l, pos.y + from.y + v.y * l + 0.03, pos.z + from.z + v.z * l);
            }
            if (free) return v;
        }
        return first;
    }

    /** Élévation du membre pour qu'il repose sur le plus haut des points qu'il a dessous. */
    private static float pente(Terrain t, Vec3 pos, Vector3f from, Vector3f flat, float length) {
        float slope = -1.35F;
        for (float f = 0.4F; f <= 1.01F; f += 0.2F) {
            float d = f * length;
            double g = t.sol(pos.x + from.x + flat.x * d, pos.y + from.y - 0.1, pos.z + from.z + flat.z * d, 0.45F);
            if (Double.isNaN(g)) continue;
            float drop = (float) (g - pos.y) + 0.125F - from.y;
            // Plus haut que la longueur du membre : il pend presque droit.
            slope = Math.max(slope, f > 0.9F ? (float) Math.asin(Mth.clamp(drop / length, -0.97F, 0.7F)) : drop < -0.5F * length ? -1.35F : (float) Mth.atan2(drop, d));
        }
        return Mth.clamp(slope, -1.35F, 0.8F);
    }

    // ---- terrain ----

    /** Les formes solides autour du corps, lues une seule fois. */
    private static final class Terrain {
        private final BlockGetter level;
        private final Map<BlockPos, List<AABB>> shapes = new HashMap<>();

        Terrain(BlockGetter level, Vec3 pos) {
            this.level = level;
        }

        private List<AABB> at(int x, int y, int z) {
            return shapes.computeIfAbsent(new BlockPos(x, y, z), b -> {
                List<AABB> list = new ArrayList<>();
                for (AABB a : level.getBlockState(b).getCollisionShape(level, b).toAabbs()) list.add(a.move(b));
                return list;
            });
        }

        boolean plein(double x, double y, double z) {
            for (AABB a : at(Mth.floor(x), Mth.floor(y), Mth.floor(z))) if (a.contains(x, y, z)) return true;
            return false;
        }

        /** Hauteur du sol à cet endroit, entre {@code y + above} et 1,6 bloc plus bas, ou NaN s'il n'y en a pas. */
        double sol(double x, double y, double z, float above) {
            double top = Double.NaN;
            for (int by = Mth.floor(y + above); by >= Mth.floor(y - 1.6) - 1; by--) {
                for (AABB a : at(Mth.floor(x), by, Mth.floor(z))) {
                    if (x < a.minX || x > a.maxX || z < a.minZ || z > a.maxZ) continue;
                    if (a.maxY <= y + above && a.maxY >= y - 1.6 && (Double.isNaN(top) || a.maxY > top)) top = a.maxY;
                }
                if (!Double.isNaN(top)) return top;
            }
            return top;
        }
    }
}
