package fr.pandoramc.mob;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Grand prédateur (loup, ours) : bâti sur le rat pour l'allure, les gestes, les pelages et la mort, avec en plus
 * une armure, des attaques animées dont le coup part au bon moment, et un avertissement avant de charger.
 */
public abstract class Fauve extends Rat {
    /** Une attaque : son animation, sa durée, le tick où elle touche et le réglage qui donne ses dégâts. */
    public record Attaque(String anim, int ticks, int coup, String degats) {}

    /** Premier événement d'attaque ; le numéro de l'attaque s'y ajoute. */
    private static final byte EVENT_ATTAQUE = 100;

    private @Nullable Attaque attaque;
    private int attaqueTicks, cooldown;
    /** Ticks d'avertissement restants avant de charger, et attente avant d'avertir de nouveau. */
    private int menace, menaceWait;

    protected Fauve(EntityType<? extends Fauve> type, Level level) {
        super(type, level);
        xpReward = 5;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.ATTACK_DAMAGE, 3.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    /** Ses attaques, dans l'ordre des événements envoyés aux joueurs. */
    protected abstract Attaque[] attaques();

    protected Attaque choisirAttaque() {
        return attaques()[0];
    }

    /** Portée de ses coups au-delà de sa boîte de collision, à la taille 1. */
    protected abstract double portee();

    /** Numéro du geste d'avertissement, et combien de ticks il dure avant la charge. */
    protected abstract int gesteMenace();

    protected abstract int menaceTicks();

    protected abstract void crier();

    /** Mutant : il peut transmettre une maladie, et sa voix est plus grave. */
    protected boolean mutant() {
        return false;
    }

    /** Donne-t-il un coup de griffe en ce moment ? (sinon il mord) */
    public boolean griffe() {
        return attaque != null && attaque.degats().equals("griffe");
    }

    // ---- réglages ----

    /** Un de ses réglages dans le système Mob, avec ce qui le multiplie pour lui (alpha). */
    protected int stat(String key) {
        return (int) Math.round(Mobs.get(id(), key) * facteur(key));
    }

    @Override
    public void applyStats() {
        super.applyStats();
        setBase(Attributes.ARMOR, stat("armure"));
        setBase(Attributes.KNOCKBACK_RESISTANCE, stat("recul") / 100.0);
    }

    // ---- attaque ----

    @Override
    protected Goal hunt() {
        return new HuntGoal();
    }

    /** Il s'arrête, fait face à sa cible et frappe ; les clients jouent l'animation. */
    private void attaquer(LivingEntity target) {
        attaque = choisirAttaque();
        attaqueTicks = 0;
        cooldown = Math.max(attaque.ticks() + 2, stat("cadence") * 2);
        faireFace(target);
        int n = java.util.Arrays.asList(attaques()).indexOf(attaque);
        level().broadcastEntityEvent(this, (byte) (EVENT_ATTAQUE + n));
        crierAttaque();
    }

    protected abstract void crierAttaque();

    protected void faireFace(LivingEntity target) {
        Vec3 to = target.position().subtract(position());
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90F;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    protected boolean aPortee(LivingEntity target) {
        double r = portee() * getScale();
        return getBoundingBox().inflate(r, 0.6 * getScale(), r).intersects(target.getBoundingBox());
    }

    /** Moment du coup : la cible doit encore être devant lui, à portée. */
    private void frapper(Attaque a) {
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive() || !aPortee(target)) return;
        Vec3 to = target.position().subtract(position()), forward = Vec3.directionFromRotation(0F, yBodyRot);
        if (to.horizontalDistanceSqr() > 0.25 && to.x * forward.x + to.z * forward.z < 0.0) return;
        setBase(Attributes.ATTACK_DAMAGE, stat(a.degats()));
        if (doHurtTarget(target) && mutant()) Contagion.transmettre(this, id(), getVariant(), target);
    }

    /** Appelé quand l'attaque est finie (le loup laisse sa place à un autre). */
    protected void finAttaque() {}

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide || !isAlive()) return;
        if (cooldown > 0) cooldown--;
        if (menaceWait > 0) menaceWait--;
        if (attaque == null) return;
        attaqueTicks++;
        if (attaqueTicks == attaque.coup() - 3 && getTarget() != null && onGround()) {
            // Il se jette en avant au moment de frapper.
            Vec3 f = Vec3.directionFromRotation(0F, yBodyRot).scale(0.28);
            setDeltaMovement(getDeltaMovement().add(f.x, 0, f.z));
        }
        if (attaqueTicks == attaque.coup()) frapper(attaque);
        if (attaqueTicks >= attaque.ticks()) {
            attaque = null;
            finAttaque();
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        // Un coup met fin à l'avertissement : il charge.
        if (hurt && !level().isClientSide) menace = 0;
        return hurt;
    }

    @Override
    public void handleEntityEvent(byte id) {
        int n = id - EVENT_ATTAQUE;
        if (n >= 0 && n < attaques().length) {
            attaqueStart = tickCount;
            attaqueAnim = attaques()[n].anim();
        } else super.handleEntityEvent(id);
    }

    /** Poursuite : avertissement si la proie est encore loin, course, puis attaque à portée. */
    protected class HuntGoal extends Goal {
        protected int repath = 0;

        protected HuntGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return brain().validTarget(getTarget());
        }

        @Override
        public boolean canContinueToUse() {
            return attaque != null || canUse();
        }

        @Override
        public void start() {
            setAggressive(true);
            repath = 0;
            LivingEntity target = getTarget();
            if (target != null && !Chasse.animal(target) && menaceWait <= 0 && getLastHurtByMob() != target && distanceToSqr(target) > 25) avertir();
        }

        @Override
        public void stop() {
            setAggressive(false);
            getNavigation().stop();
            menace = 0;
            if (!brain().validTarget(getTarget())) setTarget(null);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity target = getTarget();
            if (target == null) return;
            getLookControl().setLookAt(target, 30F, 30F);
            if (menace > 0) {
                menace--;
                getNavigation().stop();
                faireFace(target);
                // Trop près : il n'attend plus.
                if (aPortee(target)) menace = 0;
                return;
            }
            if (attaque != null) {
                getNavigation().stop();
                return;
            }
            if (peutAttaquer() && aPortee(target) && getSensing().hasLineOfSight(target)) {
                if (cooldown <= 0) attaquer(target);
                else {
                    // Entre deux coups, il reste face à sa proie.
                    getNavigation().stop();
                    faireFace(target);
                }
                return;
            }
            if (--repath <= 0) {
                repath = 4 + getRandom().nextInt(6);
                poursuivre(target);
            }
        }

        protected boolean peutAttaquer() {
            return true;
        }

        protected void poursuivre(LivingEntity target) {
            getNavigation().moveTo(target, 1.0);
        }
    }

    /** Montre les crocs ou se dresse avant de charger : le joueur a le temps de réagir. */
    private void avertir() {
        menace = menaceTicks();
        menaceWait = 600;
        showGeste(gesteMenace());
        crier();
    }

    // ---- divers ----

    @Override
    public float grandeur() {
        return 1F;
    }

    @Override
    protected int gesteChance() {
        return 260;
    }

    @Override
    protected int gestesLibres() {
        return 1;
    }

    /** La tête et la queue dépassent largement de sa boîte de collision. */
    @Override
    public AABB getBoundingBoxForCulling() {
        double s = getScale();
        return getBoundingBox().inflate(1.2 * s, 1.0 * s, 1.2 * s);
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.WOLF_STEP, 0.12F, getVoicePitch());
    }

    @Override
    public float getVoicePitch() {
        return (mutant() ? 0.62F : 0.95F) + random.nextFloat() * 0.1F;
    }

    protected void son(SoundEvent sound, float volume) {
        playSound(sound, volume, getVoicePitch());
    }
}
