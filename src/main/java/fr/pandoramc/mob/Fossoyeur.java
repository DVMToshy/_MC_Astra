package fr.pandoramc.mob;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Fossoyeur : bête mutante à quatre pattes, hostile. Elle rôde au pas, fonce au galop sur les joueurs,
 * puis mord ou donne un coup de griffe. Elle ne brûle pas au soleil et reste là où on l'a posée.
 * Ses réglages (vie, dégâts, vitesses…) viennent du système Mob ; 3 couleurs possibles.
 */
public class Fossoyeur extends Monster implements Mobs.Custom {
    public static final String ID = "fossoyeur";
    public static final int VARIANTS = 3;
    /** Nom de chaque couleur dans la sauvegarde (la couleur « blessé » a été retirée). */
    private static final String[] COLORS = {"standard", "mute", "cendre"};
    public static final int NONE = 0, BITE = 1, CLAW = 2;
    /** Durée de chaque attaque et moment du coup, en ticks (les animations sont à 24 images par seconde). */
    public static final int BITE_TICKS = 20, BITE_HIT = 9, CLAW_TICKS = 27, CLAW_HIT = 12;
    /** La mort dure 58 ticks, puis le corps reste un moment au sol avant de disparaître. */
    public static final int DEATH_TICKS = 110;
    private static final byte EVENT_BITE = 80, EVENT_CLAW = 81;
    /** Un mob qui marche au sol avance de 43,17 × (attribut de vitesse)² blocs par seconde. */
    private static final double SPEED_K = 43.17;

    private static final EntityDataAccessor<Integer> VARIANT =
            SynchedEntityData.defineId(Fossoyeur.class, EntityDataSerializers.INT);

    // Côté serveur : attaque en cours.
    private int attackType = NONE;
    private int attackLeft = 0;
    private int cooldown = 0;
    /** Ticks avant de pouvoir rugir à nouveau en repérant une proie. */
    private int roarWait = 0;
    /** Vitesse de marche par rapport à la course (multiplie l'attribut de vitesse). */
    private double walkFactor = 0.41;

    // Côté client : ce que le modèle doit jouer.
    public int animAttack = NONE;
    public int animAttackStart = 0;
    /** Part de galop dans l'allure (0 = pas, 1 = galop), lissée d'un tick à l'autre. */
    public float run, runO;
    /** Aperçu du menu Mob : animation imposée (null en jeu) et temps écoulé en ticks. */
    public @Nullable String previewAnim = null;
    public float previewTicks = 0F;

    public Fossoyeur(EntityType<? extends Fossoyeur> type, Level level) {
        super(type, level);
        xpReward = 10;
        if (!level.isClientSide) applyStats();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 40.0)
                .add(Attributes.ATTACK_DAMAGE, 8.0)
                .add(Attributes.ATTACK_KNOCKBACK, 0.6)
                .add(Attributes.ARMOR, 4.0)
                .add(Attributes.MOVEMENT_SPEED, 0.354)
                .add(Attributes.FOLLOW_RANGE, 24.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.5)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new HuntGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 1.0) {
            // Il rôde au pas : la vitesse de marche vient du système Mob.
            @Override
            public void start() {
                mob.getNavigation().moveTo(wantedX, wantedY, wantedZ, walkFactor);
            }
        });
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 10.0F));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VARIANT, 0);
    }

    // ---- réglages du système Mob ----

    @Override
    public void applyStats() {
        double runSpeed = Mobs.get(ID, "course") / 10.0;
        double walkSpeed = Math.min(runSpeed, Mobs.get(ID, "marche") / 10.0);
        float ratio = getMaxHealth() > 0F ? getHealth() / getMaxHealth() : 1F;
        setBase(Attributes.MAX_HEALTH, Mobs.get(ID, "vie"));
        setBase(Attributes.ARMOR, Mobs.get(ID, "armure"));
        setBase(Attributes.KNOCKBACK_RESISTANCE, Mobs.get(ID, "recul") / 100.0);
        setBase(Attributes.FOLLOW_RANGE, Mobs.get(ID, "detection"));
        setBase(Attributes.MOVEMENT_SPEED, Math.sqrt(runSpeed / SPEED_K));
        walkFactor = Math.sqrt(walkSpeed / runSpeed);
        // Il garde la même part de vie (un monstre blessé à moitié le reste).
        if (!isDeadOrDying()) setHealth(Math.max(1F, ratio * getMaxHealth()));
    }

    private void setBase(Holder<Attribute> attribute, double value) {
        AttributeInstance instance = getAttribute(attribute);
        if (instance != null && instance.getBaseValue() != value) instance.setBaseValue(value);
    }

    // ---- couleur ----

    public int getVariant() {
        return Mth.clamp(entityData.get(VARIANT), 0, VARIANTS - 1);
    }

    @Override
    public void setVariant(int variant) {
        entityData.set(VARIANT, Mth.clamp(variant, 0, VARIANTS - 1));
    }

    @Override
    public void preview(String anim, float ticks, int variant) {
        previewAnim = anim;
        previewTicks = ticks;
        setVariant(variant);
    }

    /** À l'apparition : une couleur au hasard parmi celles cochées dans le système Mob. */
    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                  MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData) {
        int mask = Mobs.get(ID, Mobs.VARIANTS) & ((1 << VARIANTS) - 1);
        if (mask == 0) mask = 1;
        int pick = random.nextInt(VARIANTS);
        while ((mask & (1 << pick)) == 0) pick = (pick + 1) % VARIANTS;
        setVariant(pick);
        return super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Couleur", COLORS[getVariant()]);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Couleur")) {
            String color = tag.getString("Couleur");
            for (int i = 0; i < COLORS.length; i++) if (COLORS[i].equals(color)) setVariant(i);
        } else if (tag.contains("Variante")) {
            // Ancienne sauvegarde à 4 couleurs (standard, blessé, muté, cendré) : le blessé redevient standard.
            int old = tag.getInt("Variante");
            setVariant(old <= 1 ? 0 : old - 1);
        }
    }

    // ---- attaques ----

    /** Lance une morsure ou un coup de griffe : il s'arrête, se tourne vers sa cible, et les clients jouent l'animation. */
    private void startAttack(LivingEntity target) {
        attackType = random.nextFloat() < 0.4F ? CLAW : BITE;
        attackLeft = attackType == BITE ? BITE_TICKS : CLAW_TICKS;
        // « cadence » est en dixièmes de seconde ; jamais plus court que l'animation.
        cooldown = Math.max(attackLeft + 4, Mobs.get(ID, "cadence") * 2);
        getNavigation().stop();
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * (180.0 / Math.PI)) - 90F;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        level().broadcastEntityEvent(this, attackType == BITE ? EVENT_BITE : EVENT_CLAW);
        if (attackType == BITE) playSound(SoundEvents.RAVAGER_ATTACK, 1.0F, 1.35F);
        else playSound(Mobs.FOSSOYEUR_CLAW.get(), 1.0F, 0.95F + random.nextFloat() * 0.1F);
    }

    /** Moment du coup : la cible doit encore être devant lui, à portée. */
    private void strike() {
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) return;
        if (!getBoundingBox().inflate(1.7, 0.8, 1.7).intersects(target.getBoundingBox())) return;
        Vec3 to = target.position().subtract(position());
        Vec3 forward = Vec3.directionFromRotation(0F, yBodyRot);
        if (to.horizontalDistanceSqr() > 0.25 && to.x * forward.x + to.z * forward.z < 0.0) return;
        setBase(Attributes.ATTACK_DAMAGE, Mobs.get(ID, attackType == BITE ? "morsure" : "griffe"));
        doHurtTarget(target);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == EVENT_BITE || id == EVENT_CLAW) {
            animAttack = id == EVENT_BITE ? BITE : CLAW;
            animAttackStart = tickCount;
        } else {
            super.handleEntityEvent(id);
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide) {
            runO = run;
            boolean galloping = isAggressive() && walkAnimation.speed() > 0.25F;
            run += ((galloping ? 1F : 0F) - run) * 0.3F;
            if (animAttack != NONE && tickCount - animAttackStart > (animAttack == BITE ? BITE_TICKS : CLAW_TICKS)) {
                animAttack = NONE;
            }
            return;
        }
        if (!isAlive()) return;
        if (cooldown > 0) cooldown--;
        if (roarWait > 0) roarWait--;
        if (attackLeft > 0) {
            int total = attackType == BITE ? BITE_TICKS : CLAW_TICKS;
            if (total - attackLeft == (attackType == BITE ? BITE_HIT : CLAW_HIT)) strike();
            attackLeft--;
            if (attackLeft == 0) attackType = NONE;
        }
    }

    /** Poursuite : il galope vers sa cible et attaque dès qu'elle est à portée ; pendant l'attaque il ne bouge plus. */
    private class HuntGoal extends Goal {
        private int repath = 0;

        HuntGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        private boolean valid(@Nullable LivingEntity target) {
            if (target == null || !target.isAlive()) return false;
            return !(target instanceof Player player) || (!player.isCreative() && !player.isSpectator());
        }

        @Override
        public boolean canUse() {
            return valid(getTarget());
        }

        @Override
        public boolean canContinueToUse() {
            return valid(getTarget());
        }

        @Override
        public void start() {
            setAggressive(true);
            repath = 0;
            // Il rugit en repérant sa proie (pas plus d'une fois toutes les 10 secondes).
            if (roarWait <= 0) {
                roarWait = 200;
                playSound(Mobs.FOSSOYEUR_ROAR.get(), 1.4F, 0.95F + random.nextFloat() * 0.1F);
            }
        }

        @Override
        public void stop() {
            setAggressive(false);
            getNavigation().stop();
            if (!valid(getTarget())) setTarget(null);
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
            if (attackLeft > 0) {
                getNavigation().stop();
                return;
            }
            if (--repath <= 0) {
                repath = 4 + getRandom().nextInt(6);
                getNavigation().moveTo(target, 1.0);
            }
            if (cooldown <= 0 && isWithinMeleeAttackRange(target) && getSensing().hasLineOfSight(target)) {
                startAttack(target);
            }
        }
    }

    // ---- mort ----

    /** La mort est animée (il s'effondre sur le flanc) : le corps reste plus longtemps que chez les autres monstres. */
    @Override
    protected void tickDeath() {
        ++deathTime;
        if (deathTime >= DEATH_TICKS && !level().isClientSide() && !isRemoved()) {
            level().broadcastEntityEvent(this, (byte) 60);
            remove(Entity.RemovalReason.KILLED);
        }
    }

    // ---- divers ----

    /** Le corps dépasse de sa boîte de collision (museau, queue, corps couché) : on le dessine dès qu'un bout est à l'écran. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(1.3, 0.5, 1.3);
    }

    /** Posé par un admin (œuf ou menu Mob) : il ne disparaît pas quand les joueurs s'éloignent. */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Mobs.FOSSOYEUR_BREATH.get();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Mobs.FOSSOYEUR_HURT.get();
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Mobs.FOSSOYEUR_DEATH.get();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.RAVAGER_STEP, 0.2F, 1.3F);
    }

    @Override
    public float getVoicePitch() {
        return 1.0F + (random.nextFloat() - 0.5F) * 0.1F;
    }

    /** Son de repos long (6 s) : on l'espace pour qu'il ne se chevauche pas. */
    @Override
    public int getAmbientSoundInterval() {
        return 240;
    }
}
