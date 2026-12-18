package fr.pandoramc.mob;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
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
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Veilleur : grand monstre voûté de 3 blocs de haut, aux bras très longs. Par défaut agressif (comportement
 * réglable dans Systèmes › Mob) : il marche vers les joueurs, les frappe d'un coup de griffe, et de temps en temps
 * en attrape un, le soulève et le mord à la gorge : c'est la morsure mortelle. Le joueur attrapé ne peut plus
 * bouger, voit la scène par ses propres yeux, et meurt quand le monstre le lâche.
 * Ses réglages (vie, dégâts, vitesses, fréquence de la morsure…) viennent du système Mob.
 */
public class Veilleur extends Monster implements Mobs.Custom {
    public static final String ID = "veilleur";
    public static final int VARIANTS = 1;
    private static final String[] COLORS = {"standard"};
    public static final int NONE = 0, CLAW = 1, EXEC = 2;
    /** Images d'animation par tick (les animations sont à 24 images par seconde). */
    public static final float FPS = 24F / 20F;
    /** Coup de griffe : durée et moment du coup, en ticks. */
    public static final int CLAW_TICKS = 27, CLAW_HIT = 12;
    /**
     * Morsure mortelle, en ticks depuis le début : les mains se referment, il mord, il secoue 4 fois,
     * puis il lâche sa proie (c'est là qu'elle meurt) et l'animation se termine.
     */
    public static final int EXEC_TICKS = 64, EXEC_GRAB = 10, EXEC_BITE = 27, EXEC_KILL = 41;
    private static final int[] EXEC_SHAKES = {29, 31, 33, 35};
    /** La mort dure 59 ticks, puis le corps reste un moment au sol avant de disparaître. */
    public static final int DEATH_TICKS = 110;
    /** Après une morsure, son museau reste rouge pendant ce temps (en ticks). */
    public static final int BLOOD_TICKS = 900;
    private static final byte EVENT_CLAW = 81, EVENT_EXEC = 82, EVENT_BLOOD = 83;
    /** Un mob qui marche au sol avance de 43,17 × (attribut de vitesse)² blocs par seconde. */
    private static final double SPEED_K = 43.17;

    private static final EntityDataAccessor<Integer> VARIANT =
            SynchedEntityData.defineId(Veilleur.class, EntityDataSerializers.INT);

    // Côté serveur : attaque en cours.
    private int attackType = NONE;
    private int attackLeft = 0;
    private int cooldown = 0;
    /** Ticks avant de pouvoir refaire une morsure mortelle. */
    private int execWait = 0;
    /** Ticks avant de pouvoir rejouer le son de détection. */
    private int detectWait = 0;
    /** Le joueur qu'il tient pendant la morsure mortelle. */
    private @Nullable Player grabbed = null;
    /** Vrai le temps de le lâcher (sinon le joueur ne peut pas quitter ses mains). */
    private boolean releasing = false;
    private float grabYaw = 0F;
    /** Vrai une fois qu'il a mordu pendant la morsure en cours (son museau goutte). */
    private boolean bloody = false;
    /** Vitesse de marche par rapport à la course (multiplie l'attribut de vitesse). */
    private double walkFactor = 0.4;

    /** Où était le joueur quand il a été attrapé, par rapport au monstre : il glisse de là jusque dans ses mains. */
    private @Nullable Vec3 grabFrom = null;

    // Côté client : ce que le modèle doit jouer.
    public int animAttack = NONE;
    public int animAttackStart = 0;
    /** Tick où son museau s'est couvert de sang (-1 : museau propre). */
    public int bloodStart = -1;
    /** Part de course dans l'allure (0 = pas, 1 = course), lissée d'un tick à l'autre. */
    public float run, runO;
    /** Aperçu du menu Mob : animation imposée (null en jeu) et temps écoulé en ticks. */
    public @Nullable String previewAnim = null;
    public float previewTicks = 0F;

    public Veilleur(EntityType<? extends Veilleur> type, Level level) {
        super(type, level);
        xpReward = 20;
        if (!level.isClientSide) applyStats();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 80.0)
                .add(Attributes.ATTACK_DAMAGE, 9.0)
                .add(Attributes.ATTACK_KNOCKBACK, 1.0)
                .add(Attributes.ARMOR, 6.0)
                .add(Attributes.MOVEMENT_SPEED, 0.34)
                .add(Attributes.FOLLOW_RANGE, 28.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.8)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    /** Ses comportements (agressif, fuyant…) et ses sens, réglés dans Systèmes › Mob. */
    private Cerveau brain;

    private Cerveau brain() {
        if (brain == null) brain = new Cerveau(this, ID, () -> walkFactor);
        return brain;
    }

    @Override
    protected void registerGoals() {
        brain().install(goalSelector, targetSelector, new HuntGoal());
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
        setBase(Attributes.MOVEMENT_SPEED, Math.sqrt(runSpeed / SPEED_K));
        walkFactor = Math.sqrt(walkSpeed / runSpeed);
        // Il garde la même part de vie (un monstre blessé à moitié le reste).
        if (!isDeadOrDying()) setHealth(Math.max(1F, ratio * getMaxHealth()));
        // Le comportement a pu changer : on refait ses objectifs.
        if (!level().isClientSide) {
            goalSelector.removeAllGoals(goal -> true);
            targetSelector.removeAllGoals(goal -> true);
            registerGoals();
            setBase(Attributes.FOLLOW_RANGE, brain().range());
        }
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
        String color = tag.getString("Couleur");
        for (int i = 0; i < COLORS.length; i++) if (COLORS[i].equals(color)) setVariant(i);
    }

    // ---- attaques ----

    /** Il s'arrête et se tourne vers sa cible, puis la griffe ou, de temps en temps, l'attrape pour la mordre. */
    private void startAttack(LivingEntity target) {
        getNavigation().stop();
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * (180.0 / Math.PI)) - 90F;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        if (target instanceof Player player && execWait <= 0 && canGrab(player)
                && random.nextInt(100) < Mobs.get(ID, "morsure_chance") && startExecution(player, yaw)) {
            return;
        }
        attackType = CLAW;
        attackLeft = CLAW_TICKS;
        // « cadence » est en dixièmes de seconde ; jamais plus court que l'animation.
        cooldown = Math.max(attackLeft + 4, Mobs.get(ID, "cadence") * 2);
        level().broadcastEntityEvent(this, EVENT_CLAW);
        son(sonGriffe(), 1.0F, 0.75F + random.nextFloat() * 0.1F);
    }

    /** Moment du coup de griffe : la cible doit encore être devant lui, à portée de son long bras. */
    private void strike() {
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) return;
        if (!getBoundingBox().inflate(2.0, 0.5, 2.0).intersects(target.getBoundingBox())) return;
        Vec3 to = target.position().subtract(position());
        Vec3 forward = Vec3.directionFromRotation(0F, yBodyRot);
        if (to.horizontalDistanceSqr() > 0.25 && to.x * forward.x + to.z * forward.z < 0.0) return;
        setBase(Attributes.ATTACK_DAMAGE, Mobs.get(ID, "griffe"));
        doHurtTarget(target);
    }

    // ---- morsure mortelle ----

    private boolean canGrab(Player player) {
        return player.isAlive() && !player.isCreative() && !player.isSpectator() && !player.isPassenger()
                && Math.abs(player.getY() - getY()) < 1.2 && getPassengers().isEmpty();
    }

    /** Il attrape le joueur : celui-ci est tenu (comme un passager) jusqu'à ce que le monstre le lâche. */
    private boolean startExecution(Player player, float yaw) {
        grabFrom = player.position().subtract(position());
        grabbed = player;
        releasing = false;
        grabYaw = yaw;
        bloody = false;
        attackType = EXEC;
        attackLeft = EXEC_TICKS;
        if (!player.startRiding(this, true)) {
            grabbed = null;
            grabFrom = null;
            attackType = NONE;
            attackLeft = 0;
            return false;
        }
        cooldown = Math.max(EXEC_TICKS + 10, Mobs.get(ID, "cadence") * 2);
        execWait = EXEC_TICKS + Mobs.get(ID, "morsure_delai") * 20;
        level().broadcastEntityEvent(this, EVENT_EXEC);
        return true;
    }

    /** Vrai tant qu'il tient ce joueur : celui-ci ne peut pas se dégager. */
    public boolean holds(Entity entity) {
        return grabbed == entity && !releasing && isAlive() && !isRemoved() && entity.isAlive() && !entity.isRemoved();
    }

    /** Le joueur attrapé ne peut pas « descendre » en s'accroupissant. */
    public static void onMount(EntityMountEvent event) {
        if (event.isDismounting() && !event.getLevel().isClientSide()
                && event.getEntityBeingMounted() instanceof Veilleur veilleur && veilleur.holds(event.getEntityMounting())) {
            event.setCanceled(true);
        }
    }

    /** Se déconnecter pendant la morsure ne sauve pas : le joueur tenu meurt comme s'il était resté. */
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Player player = event.getEntity();
        if (player.getVehicle() instanceof Veilleur veilleur && veilleur.grabbed == player) veilleur.release(true);
    }

    /** Il lâche sa proie ; {@code kill} : elle meurt à ce moment (rien ne l'en protège). */
    private void release(boolean kill) {
        Player player = grabbed;
        if (player == null) return;
        releasing = true;
        if (kill && player.isAlive() && player.getVehicle() == this && !player.isCreative() && !player.isSpectator()) {
            player.invulnerableTime = 0;
            player.hurt(damageSources().genericKill(), Float.MAX_VALUE);
        }
        if (player.getVehicle() == this) player.stopRiding();
        grabbed = null;
        releasing = false;
    }

    /** Les étapes de la morsure mortelle, tick après tick (côté serveur). */
    private void tickExecution(int tick) {
        // Il ne bouge plus et reste tourné vers sa proie.
        getNavigation().stop();
        setDeltaMovement(0.0, Math.min(0.0, getDeltaMovement().y), 0.0);
        setYRot(grabYaw);
        yBodyRot = grabYaw;
        yHeadRot = grabYaw;
        Player player = grabbed;
        if (player != null && (player.isRemoved() || player.getVehicle() != this)) {
            grabbed = null;
            player = null;
        }
        // Déjà mort (il ne lui restait presque plus de vie quand il a été mordu) : il le lâche tout de suite.
        if (player != null && !player.isAlive()) {
            release(false);
            player = null;
        }
        if (player == null) return;
        // Le serveur le replace lui-même à chaque tick (même si le joueur appuie sur « s'accroupir »).
        positionRider(player);
        if (tick == EXEC_GRAB) {
            son(sonPrise(), 1.0F, 0.6F);
        } else if (tick == EXEC_BITE) {
            player.hurt(damageSources().mobAttack(this), 2F);
            son(sonMorsure(), 1.0F, 0.8F);
            bloody = true;
            level().broadcastEntityEvent(this, EVENT_BLOOD);
            blood(throat(player), 14, player);
        } else if (tick == EXEC_KILL) {
            blood(throat(player), 8, player);
            release(true);
        } else {
            for (int shake : EXEC_SHAKES) if (tick == shake) blood(throat(player), 7, player);
        }
    }

    /** La gorge du joueur tenu, du côté du monstre. */
    private Vec3 throat(Player player) {
        Vec3 forward = Vec3.directionFromRotation(0F, grabYaw);
        return new Vec3(player.getX() - forward.x * 0.2, player.getY() + 1.42, player.getZ() - forward.z * 0.2);
    }

    /** Le bout de son museau quand il regarde sa proie tombée. */
    private Vec3 muzzle() {
        Vec3 forward = Vec3.directionFromRotation(0F, yBodyRot);
        return new Vec3(getX() + forward.x * 1.15, getY() + 2.2, getZ() + forward.z * 1.15);
    }

    /**
     * Giclée de sang : petits éclats rouges qui partent dans tous les sens et retombent.
     * Le joueur mordu ne les voit pas (rien ne doit gêner sa vue).
     */
    private void blood(Vec3 at, int count, @Nullable Player except) {
        if (!(level() instanceof ServerLevel server)) return;
        BlockParticleOption drop = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.NETHER_WART_BLOCK.defaultBlockState());
        for (ServerPlayer viewer : server.players()) {
            if (viewer == except) continue;
            server.sendParticles(viewer, drop, false, at.x, at.y, at.z, count, 0.1, 0.06, 0.1, 0.05);
        }
    }

    /** Où se trouvent les pieds du joueur tenu, à une image donnée de l'animation de morsure. */
    public Vec3 holdPosition(float frame) {
        float[] track = VeilleurPrise.PIEDS;
        int last = VeilleurPrise.FRAMES - 1;
        float f = Mth.clamp(frame, 0F, last);
        int a = (int) f, b = Math.min(a + 1, last);
        float k = f - a;
        double side = Mth.lerp(k, track[a * 3], track[b * 3]);
        double up = Mth.lerp(k, track[a * 3 + 1], track[b * 3 + 1]);
        double front = Mth.lerp(k, track[a * 3 + 2], track[b * 3 + 2]);
        double yaw = yBodyRot * Mth.DEG_TO_RAD;
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        Vec3 held = new Vec3(getX() + side * cos - front * sin, getY() + up, getZ() + side * sin + front * cos);
        // Au début il glisse de là où il se trouvait jusqu'entre les mains du monstre.
        float slide = Mth.clamp(frame / 11F, 0F, 1F);
        slide = slide * slide * (3F - 2F * slide);
        Vec3 from = grabFrom;
        if (from == null || slide >= 1F) return held;
        return position().add(from).lerp(held, slide);
    }

    /** Image de l'animation de morsure en cours (le client et le serveur comptent chacun de leur côté). */
    public float execFrame(float partialTick) {
        if (level().isClientSide) return (tickCount - animAttackStart + partialTick) * FPS;
        return (EXEC_TICKS - attackLeft) * FPS;
    }

    /** Vrai pendant la morsure mortelle (côté client : tant que l'animation se joue). */
    public boolean executing() {
        return level().isClientSide ? animAttack == EXEC : attackType == EXEC;
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        if (!(passenger instanceof Player)) {
            super.positionRider(passenger, callback);
            return;
        }
        if (level().isClientSide && animAttack != EXEC) startExecutionAnim();
        if (grabFrom == null) grabFrom = passenger.position().subtract(position());
        // Une image d'avance : à l'écran, la position glisse de l'ancienne vers celle-ci pendant le tick,
        // et reste ainsi calée sur les mains du monstre.
        Vec3 at = holdPosition(execFrame(1F));
        callback.accept(passenger, at.x, at.y, at.z);
    }

    /** Lâché, le joueur reste là où il était tenu (au lieu d'être posé sur la tête du monstre). */
    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        return passenger.position();
    }

    /** Le joueur tenu reste debout (il n'est pas assis comme sur une monture). */
    @Override
    public boolean shouldRiderSit() {
        return false;
    }

    private void startExecutionAnim() {
        animAttack = EXEC;
        animAttackStart = tickCount;
        grabFrom = null;
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == EVENT_CLAW) {
            animAttack = CLAW;
            animAttackStart = tickCount;
        } else if (id == EVENT_EXEC) {
            startExecutionAnim();
        } else if (id == EVENT_BLOOD) {
            bloodStart = tickCount;
        } else {
            super.handleEntityEvent(id);
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide) {
            runO = run;
            // Il court quand il chasse, ou dès qu'il va vite.
            float speed = walkAnimation.speed();
            boolean running = (isAggressive() && speed > 0.25F) || speed > 0.55F;
            run += ((running ? 1F : 0F) - run) * 0.3F;
            if (animAttack == EXEC) {
                // Pendant la morsure, le corps ne tourne plus : il suit exactement l'orientation donnée par le serveur.
                yBodyRot = getYRot();
                yHeadRot = getYRot();
            }
            if (animAttack != NONE && tickCount - animAttackStart > (animAttack == EXEC ? EXEC_TICKS + 8 : CLAW_TICKS)) {
                animAttack = NONE;
            }
            if (bloodStart >= 0 && tickCount - bloodStart > BLOOD_TICKS) bloodStart = -1;
            return;
        }
        if (!isAlive()) return;
        // Personne ne reste accroché à lui en dehors d'une morsure (monde rechargé pendant une prise, par exemple).
        if (attackType != EXEC && !getPassengers().isEmpty()) ejectPassengers();
        if (cooldown > 0) cooldown--;
        if (execWait > 0) execWait--;
        if (detectWait > 0) detectWait--;
        tickSons();
        if (attackLeft > 0) {
            int tick = (attackType == EXEC ? EXEC_TICKS : CLAW_TICKS) - attackLeft;
            if (attackType == EXEC) {
                tickExecution(tick);
                // Après l'avoir lâché, quelques gouttes tombent encore de son museau.
                if (tick > EXEC_KILL && tick < EXEC_KILL + 16 && tick % 3 == 0 && bloody) blood(muzzle(), 2, null);
            } else if (tick == CLAW_HIT) {
                strike();
            }
            attackLeft--;
            if (attackLeft == 0) {
                if (attackType == EXEC) release(false);
                attackType = NONE;
                bloody = false;
            }
        }
    }

    /** Poursuite : il avance vers sa cible et attaque dès qu'elle est à portée ; pendant l'attaque il ne bouge plus. */
    private class HuntGoal extends Goal {
        private int repath = 0;

        HuntGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        private boolean valid(@Nullable LivingEntity target) {
            return brain().validTarget(target);
        }

        @Override
        public boolean canUse() {
            return valid(getTarget()) || attackType == EXEC;
        }

        @Override
        public boolean canContinueToUse() {
            return valid(getTarget()) || attackType == EXEC;
        }

        @Override
        public void start() {
            setAggressive(true);
            repath = 0;
            // Son de détection quand il repère sa proie (pas plus d'une fois toutes les 10 secondes).
            if (detectWait <= 0) {
                detectWait = 200;
                if (getTarget() instanceof ServerPlayer proie) sonPsychique(proie, sonDetection(), 1.0F);
                else son(sonDetection(), 1.2F, 1.0F);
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
            if (attackLeft > 0) {
                getNavigation().stop();
                return;
            }
            LivingEntity target = getTarget();
            if (target == null) return;
            getLookControl().setLookAt(target, 30F, 30F);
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

    /** S'il meurt en tenant un joueur, celui-ci est simplement lâché. */
    @Override
    public void die(DamageSource source) {
        release(false);
        super.die(source);
    }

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

    /** Ses bras et son corps couché dépassent de sa boîte de collision : on le dessine dès qu'un bout est à l'écran. */
    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(2.6, 0.6, 2.6);
    }

    /** Posé par un admin (œuf ou menu Mob) : il ne disparaît pas quand les joueurs s'éloignent. */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    /** Ses bras sont longs : il attaque d'un peu plus loin que les autres monstres. */
    @Override
    protected AABB getAttackBoundingBox() {
        return getBoundingBox().inflate(1.4, 0.0, 1.4);
    }

    // ---- sons ----
    // Sons PROVISOIRES (ceux de Minecraft) en attendant les vrais sons du Veilleur.
    // Chaque méthode ci-dessous est un emplacement : pour brancher un son, il suffit de changer ce qu'elle renvoie
    // (par exemple Mobs.VEILLEUR_MURMURE.get()). null = pas de son.

    /** Au repos, de temps en temps (murmure, respiration…). */
    private @Nullable SoundEvent sonRepos() {
        return null;
    }

    /** Quand il repère une proie. */
    private @Nullable SoundEvent sonDetection() {
        return Mobs.VEILLEUR_DETECTION.get();
    }

    /** Coup de griffe (au début du geste). */
    private @Nullable SoundEvent sonGriffe() {
        return Mobs.FOSSOYEUR_CLAW.get();
    }

    /** Morsure mortelle : ses mains se referment sur le joueur. */
    private @Nullable SoundEvent sonPrise() {
        return SoundEvents.PLAYER_ATTACK_STRONG;
    }

    /** Morsure mortelle : il mord à la gorge. */
    private @Nullable SoundEvent sonMorsure() {
        return SoundEvents.RAVAGER_ATTACK;
    }

    /** Quand il est blessé. */
    private @Nullable SoundEvent sonBlessure() {
        return Mobs.VEILLEUR_GUTTURAL.get();
    }

    /** Quand il meurt. */
    private @Nullable SoundEvent sonMort() {
        return Mobs.VEILLEUR_DISPARITION.get();
    }

    /** Murmure psychique : entendu « dans la tête » du joueur proche, sans pouvoir le localiser. */
    private @Nullable SoundEvent sonMurmure() {
        return Mobs.VEILLEUR_MURMURE.get();
    }

    /** Quand il chasse : souffle rapide, sifflements, murmures superposés. */
    private @Nullable SoundEvent sonAgressif() {
        return Mobs.VEILLEUR_AGRESSIF.get();
    }

    // ---- réglages des sons (à ajuster pendant les tests) ----
    /** Au-delà, aucun murmure (blocs). */
    private static final double MURMURE_PORTEE = 30;
    /** Volume du murmure selon la distance : moins de 5, 10, 20, 30 blocs. */
    private static final float[] MURMURE_VOLUME = {1.0F, 0.7F, 0.45F, 0.2F};
    /** Délai entre deux murmures pour un même joueur, en ticks (20 ticks = 1 s) : minimum + aléatoire. */
    private static final int MURMURE_DELAI_MIN = 300, MURMURE_DELAI_ALEA = 500;
    /** Délai entre deux sons d'agressivité pendant la chasse, en ticks. */
    private static final int AGRESSIF_DELAI_MIN = 120, AGRESSIF_DELAI_ALEA = 100;
    /** Volume des sons d'agressivité (portée ≈ 16 blocs × volume). */
    private static final float AGRESSIF_VOLUME = 1.4F;

    private int murmureWait = 100;
    private int agressifWait = 0;

    /** Sons « vivants » gérés à chaque tick côté serveur : murmures psychiques et agressivité. */
    private void tickSons() {
        if (murmureWait > 0) murmureWait--;
        if (agressifWait > 0) agressifWait--;
        if (attackType == EXEC) return;   // pendant la morsure, on laisse la scène respirer
        if (isAggressive()) {
            if (agressifWait <= 0) {
                agressifWait = AGRESSIF_DELAI_MIN + random.nextInt(AGRESSIF_DELAI_ALEA);
                son(sonAgressif(), AGRESSIF_VOLUME, getVoicePitch());
            }
            return;
        }
        if (murmureWait > 0 || !(level() instanceof ServerLevel server)) return;
        murmureWait = MURMURE_DELAI_MIN + random.nextInt(MURMURE_DELAI_ALEA);
        for (ServerPlayer p : server.players()) {
            if (p.isSpectator() || p.level() != level()) continue;
            double d = p.distanceTo(this);
            if (d > MURMURE_PORTEE) continue;
            int palier = d < 5 ? 0 : d < 10 ? 1 : d < 20 ? 2 : 3;
            // Loin, il ne murmure qu'occasionnellement ; de près, presque à chaque fois.
            if (random.nextFloat() > 1.0F - palier * 0.2F) continue;
            sonPsychique(p, sonMurmure(), MURMURE_VOLUME[palier]);
        }
    }

    /**
     * Joue un son pour un seul joueur, à sa propre position : il l'entend « dans sa tête »
     * sans pouvoir savoir d'où il vient (le fichier est en stéréo).
     */
    private void sonPsychique(ServerPlayer p, @Nullable SoundEvent sound, float volume) {
        if (sound == null) return;
        float pitch = 0.95F + random.nextFloat() * 0.1F;
        p.connection.send(new ClientboundSoundPacket(Holder.direct(sound), SoundSource.HOSTILE,
                p.getX(), p.getEyeY(), p.getZ(), volume, pitch, random.nextLong()));
    }

    /** Ses pas. */
    private @Nullable SoundEvent sonPas() {
        return Mobs.VEILLEUR_PAS.get();
    }

    private void son(@Nullable SoundEvent sound, float volume, float pitch) {
        if (sound != null) playSound(sound, volume, pitch);
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return sonRepos();
    }

    @Override
    protected @Nullable SoundEvent getHurtSound(DamageSource source) {
        return sonBlessure();
    }

    @Override
    protected @Nullable SoundEvent getDeathSound() {
        return sonMort();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        son(sonPas(), 0.45F, 0.95F + random.nextFloat() * 0.1F);
    }

    @Override
    public float getVoicePitch() {
        return 0.9F + (random.nextFloat() - 0.5F) * 0.1F;
    }
}
