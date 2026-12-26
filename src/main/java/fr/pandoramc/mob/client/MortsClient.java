package fr.pandoramc.mob.client;

import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.mob.Morts;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Dessine la chute puis la pose de mort d'un PNJ humain, ou d'un joueur dans le coma ({@link Morts}) : {@link #placer} place le corps à la place
 * de la bascule de Minecraft, {@link #pose} place ensuite la tête, les bras et les jambes du modèle.
 */
public final class MortsClient {
    /** Durée de la chute, en ticks ; les bras et les jambes s'arrêtent un peu après le buste. */
    private static final float CHUTE = 13F, RETARD = 4F;
    /** Passage à une autre pose quand le corps est tombé plus bas. */
    private static final float GLISSE = 6F;

    /** Du modèle (y vers le bas) aux axes du monde. */
    private static final Quaternionf RETOURNE = new Quaternionf().rotationZ(Mth.PI);

    private static final Map<LivingEntity, Etat> ETATS = new WeakHashMap<>();

    private MortsClient() {}

    private static final class Etat {
        float facing;
        Quaternionf data;
        Vec3 at;
        Morts.Corpse target;
        /** Ce qui était affiché quand la cible a changé, et depuis quand. */
        @Nullable Morts.Corpse from;
        float since;
        /** Cadavre déjà là quand on arrive : pas de chute. */
        boolean already;
        /** Affiché en ce moment. */
        Morts.Corpse shown;
        float time;
    }

    /** Remplace la rotation du corps ; faux si ce PNJ n'est pas mort (ou pas encore de pose reçue). */
    public static <T extends LivingEntity & Morts.Cadavre> boolean placer(T e, PoseStack stack, float partial) {
        if (e.deathTime <= 0 || e.poseMort().x < 1F) {
            if (e.deathTime <= 0) ETATS.remove(e);
            return false;
        }
        placer(e, e.poseMort(), e.deathTime + partial - 1F, e.tickCount - e.deathTime < 3, stack);
        return true;
    }

    /**
     * La même chose pour n'importe quel corps.
     *
     * @param time    ticks depuis le début de la chute (en reculant, il se relève)
     * @param already déjà au sol quand on le voit pour la première fois
     */
    public static void placer(LivingEntity e, Quaternionf pose, float time, boolean already, PoseStack stack) {
        Etat s = ETATS.get(e);
        if (s == null) {
            s = new Etat();
            s.facing = e.yBodyRot;
            s.already = already;
            ETATS.put(e, s);
        }
        if (time < s.time) s.already = false;
        s.time = time;
        if (s.target == null || !s.data.equals(pose) || s.at.distanceToSqr(e.position()) > 0.02 * 0.02) {
            // Tombe encore : on garde ce qui est affiché comme départ, sauf pendant la chute du début.
            if (s.shown != null && time > CHUTE) {
                s.from = s.shown;
                s.since = time;
            }
            s.data = new Quaternionf(pose);
            s.at = e.position();
            s.target = Morts.solve(e.level(), s.at, s.data);
        }
        Morts.Corpse shown = new Morts.Corpse();
        float t = s.already ? 1F : Mth.clamp(time / CHUTE, 0F, 1F);
        // Les genoux lâchent, puis le corps accélère jusqu'au sol.
        float down = t * t * (1.6F - 0.6F * t), turn = t * t * t * (1.8F - 0.8F * t);
        shown.ground = s.target.ground;
        shown.pelvis.set(s.target.pelvis.x * down, Mth.lerp(down, Math.max(0.75F, shown.ground), s.target.pelvis.y), s.target.pelvis.z * down);
        shown.torso.set(Morts.debout(s.facing)).slerp(s.target.torso, turn);
        shown.head.set(s.target.head);
        for (int i = 0; i < 4; i++) shown.limbs[i].set(s.target.limbs[i]);
        if (s.from != null) {
            float k = Mth.clamp((time - s.since) / GLISSE, 0F, 1F);
            if (k >= 1F) s.from = null;
            else {
                shown.pelvis.set(new Vector3f(s.from.pelvis).lerp(shown.pelvis, k));
                shown.torso.set(new Quaternionf(s.from.torso).slerp(shown.torso, k));
                shown.head.set(new Quaternionf(s.from.head).slerp(shown.head, k));
                for (int i = 0; i < 4; i++) shown.limbs[i].set(new Quaternionf(s.from.limbs[i]).slerp(shown.limbs[i], k));
            }
        }
        s.shown = shown;
        stack.translate(shown.pelvis.x, shown.pelvis.y, shown.pelvis.z);
        stack.mulPose(shown.torso);
        stack.translate(0F, -0.751F, 0F);
    }

    /** Il est de nouveau debout. */
    public static void oublier(LivingEntity e) {
        ETATS.remove(e);
    }

    /** Durée de la chute complète, en ticks. */
    public static float duree() {
        return CHUTE + RETARD;
    }

    /** Appelé à la fin de HumanoidModel.setupAnim, après {@link #placer}. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!(entity instanceof Morts.Cadavre && entity.deathTime > 0) && !ComaClient.couche(entity)) return;
        Etat s = ETATS.get(entity);
        if (s == null || s.shown == null) return;
        // Départ : les bras et les jambes comme ils étaient, puis de plus en plus la pose de mort.
        float t = s.already ? 1F : Mth.clamp(s.time / (CHUTE + RETARD), 0F, 1F);
        float k = t * t * (3F - 2F * t);
        ModelPart[] parts = {model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        for (int i = 0; i < 4; i++) {
            Quaternionf world = k >= 1F ? new Quaternionf(s.shown.limbs[i])
                    : new Quaternionf(s.shown.torso).mul(versMonde(parts[i])).slerp(s.shown.limbs[i], k);
            if (t < 1F) auDessusDuSol(world, s.shown, i);
            appliquer(parts[i], s.shown.torso, world);
        }
        Quaternionf head = new Quaternionf(s.shown.torso).mul(versMonde(model.head)).slerp(s.shown.head, k);
        appliquer(model.head, s.shown.torso, head);
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> p) {
            p.rightSleeve.copyFrom(p.rightArm);
            p.leftSleeve.copyFrom(p.leftArm);
            p.rightPants.copyFrom(p.rightLeg);
            p.leftPants.copyFrom(p.leftLeg);
        }
        s.shown.head.set(head);
    }

    /** Pendant la chute : un bras ou une jambe ne traverse pas le sol, il s'écarte. */
    private static void auDessusDuSol(Quaternionf limb, Morts.Corpse c, int i) {
        float length = i < 2 ? Morts.BRAS : Morts.JAMBE;
        Vector3f from = c.pivot(i, c.torso, c.pelvis), v = limb.transform(new Vector3f(0, -1, 0));
        float lowest = Mth.clamp((c.ground - from.y) / length, -1F, 0.5F);
        Vector3f goal = c.limbs[i].transform(new Vector3f(0, -1, 0));
        // Le but est plus bas (marche, bord du vide) : on le laisse descendre.
        lowest = Math.min(lowest, goal.y);
        if (v.y >= lowest) return;
        Vector3f flat = new Vector3f(goal.x, 0, goal.z);
        if (flat.lengthSquared() < 1.0E-4F) return;
        flat.normalize().mul(Mth.sqrt(1F - lowest * lowest));
        Morts.orienter(limb, new Vector3f(flat.x, lowest, flat.z));
    }

    /** Rotation d'une partie du modèle, vue dans le repère du buste. */
    private static Quaternionf versMonde(ModelPart part) {
        Quaternionf q = new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot);
        return new Quaternionf(RETOURNE).mul(q).mul(new Quaternionf(RETOURNE).conjugate());
    }

    private static void appliquer(ModelPart part, Quaternionf torso, Quaternionf world) {
        Quaternionf local = new Quaternionf(torso).conjugate().mul(world);
        Quaternionf q = new Quaternionf(RETOURNE).conjugate().mul(local).mul(RETOURNE);
        Vector3f a = q.getEulerAnglesZYX(new Vector3f());
        part.setRotation(a.x, a.y, a.z);
    }

    /** Buste du corps tel qu'il est affiché : des pixels du modèle au monde, par rapport à l'entité ; null s'il est debout. */
    public static @Nullable Matrix4f buste(LivingEntity e) {
        Etat s = ETATS.get(e);
        return s == null || s.shown == null ? null : buste(s.shown);
    }

    public static Matrix4f buste(Morts.Corpse c) {
        return new Matrix4f().translate(c.pelvis).rotate(c.torso).translate(0F, -0.751F, 0F)
                .scale(-0.9375F, -0.9375F, 0.9375F).translate(0F, -1.501F, 0F).scale(1 / 16F);
    }

    /** Milieu du corps couché, par rapport à l'entité (pour y dessiner le dépeçage). */
    public static Vec3 centre(LivingEntity e) {
        Etat s = ETATS.get(e);
        if (s == null || s.target == null) return Vec3.ZERO;
        Vector3f v = s.target.torso.transform(new Vector3f(0, 0.3F, 0)).add(s.target.pelvis);
        return new Vec3(v.x, 0, v.z);
    }
}
