package fr.pandoramc.mob;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Fossoyeur : bête mutante à quatre pattes. Par défaut agressive (comportement réglable dans Systèmes › Mob) :
 * elle rôde au pas, fonce au galop sur les joueurs, puis mord, donne un coup de griffe, ou l'attrape
 * par les jambes pour le traîner ({@link Traine}). Selon sa couleur, ses coups transmettent un effet ({@link Contagion}). Elle ne brûle pas au soleil et reste là où on l'a posée.
 * Ses réglages (vie, dégâts, vitesses…) viennent du système Mob ; 3 couleurs possibles.
 */
public class Fossoyeur extends Monster implements Mobs.Custom {
    public static final String ID = "fossoyeur";
    public static final int VARIANTS = 3;
    /** Nom de chaque couleur dans la sauvegarde (la couleur « blessé » a été retirée). */
    private static final String[] COLORS = {"standard", "mute", "cendre"};
    public static final int NONE = 0, BITE = 1, CLAW = 2, DRAG = 3;
    /** Durée de chaque attaque et moment du coup, en ticks (les animations sont à 24 images par seconde). */
    public static final int BITE_TICKS = 20, BITE_HIT = 9, CLAW_TICKS = 27, CLAW_HIT = 12;
    /** La mort dure 58 ticks, puis le corps reste un moment au sol avant de disparaître. */
    public static final int DEATH_TICKS = 110;
    private static final byte EVENT_BITE = 80, EVENT_CLAW = 81;
    /** Un mob qui marche au sol avance de 43,17 × (attribut de vitesse)² blocs par seconde. */
    private static final double SPEED_K = 43.17;

    private static final EntityDataAccessor<Integer> VARIANT =
            SynchedEntityData.defineId(Fossoyeur.class, EntityDataSerializers.INT);
    /** Étape de la traînée en cours (voir {@link Traine}). */
    private static final EntityDataAccessor<Integer> TRAINE =
            SynchedEntityData.defineId(Fossoyeur.class, EntityDataSerializers.INT);
    /** Coups de pied reçus : deux fois leur nombre, plus 1 si le dernier vient de la jambe droite. */
    private static final EntityDataAccessor<Integer> COUPS =
            SynchedEntityData.defineId(Fossoyeur.class, EntityDataSerializers.INT);
    /** Effort du joueur pour se libérer, de 0 à 100. */
    private static final EntityDataAccessor<Integer> EFFORT =
            SynchedEntityData.defineId(Fossoyeur.class, EntityDataSerializers.INT);

    // Côté serveur : attaque en cours.
    private int attackType = NONE;
    private int attackLeft = 0;
    private int cooldown = 0;
    /** Ticks avant de pouvoir rugir à nouveau en repérant une proie. */
    private int roarWait = 0;
    /** Vitesse de marche par rapport à la course (multiplie l'attribut de vitesse). */
    private double walkFactor = 0.41;

    // Côté serveur : traînée en cours.
    private @Nullable Player proie = null;
    /** Vrai le temps de lâcher la proie (sinon elle ne peut pas descendre). */
    private boolean lache = false;
    private int traineTicks = 0, traineAttente = 0, bloque = 0, enLair = 0, dernierCoup = 0;
    private float traineSens = 0F, effort = 0F;
    private double parcouru = 0.0;
    /** Où était le joueur quand il a été attrapé, ticks depuis, et hauteur du sol sous lui (des deux côtés). */
    private @Nullable Vec3 prise = null;
    private int priseTicks = 0;
    private double solY = 0.0;

    // Côté client : ce que le modèle doit jouer.
    public int animAttack = NONE;
    public int animAttackStart = 0;
    /** Dernière étape de traînée vue et son début ; part de cette animation dans la pose, lissée. */
    public int animTraine = Traine.RIEN, animTraineStart = 0;
    public float tire, tireO;
    /** Début du dernier coup de pied reçu et sa jambe. */
    public int coupStart = -100;
    public boolean coupDroite = false;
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
        builder.define(TRAINE, Traine.RIEN);
        builder.define(COUPS, 0);
        builder.define(EFFORT, 0);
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

    /** À l'apparition : une couleur au hasard parmi celles cochées dans le système Mob. */
    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                  MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData) {
        setVariant(Mobs.pickVariant(this, level, spawnType));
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

    /** Se tourne aussitôt vers ce point. */
    private float faireFace(Vec3 vers) {
        float yaw = (float) (Mth.atan2(vers.z - getZ(), vers.x - getX()) * (180.0 / Math.PI)) - 90F;
        tourner(yaw);
        return yaw;
    }

    private void tourner(float yaw) {
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    /** Lance une morsure ou un coup de griffe : il s'arrête, se tourne vers sa cible, et les clients jouent l'animation. */
    private void startAttack(LivingEntity target) {
        if (target instanceof Player player && traineAttente <= 0 && random.nextInt(100) < Mobs.get(ID, "traine_chance") && peutTrainer(player)) {
            saisir(player);
            return;
        }
        attackType = random.nextFloat() < 0.4F ? CLAW : BITE;
        attackLeft = attackType == BITE ? BITE_TICKS : CLAW_TICKS;
        // « cadence » est en dixièmes de seconde ; jamais plus court que l'animation.
        cooldown = Math.max(attackLeft + 4, Mobs.get(ID, "cadence") * 2);
        getNavigation().stop();
        faireFace(target.position());
        level().broadcastEntityEvent(this, attackType == BITE ? EVENT_BITE : EVENT_CLAW);
        if (attackType == BITE) playSound(SoundEvents.RAVAGER_ATTACK, 1.0F, 1.35F);
        else playSound(Mobs.FOSSOYEUR_CLAW.get(), 1.0F, 0.95F + random.nextFloat() * 0.1F);
    }

    /** Mord-il en ce moment ? (sinon : coup de griffe) */
    public boolean mord() {
        return attackType != CLAW;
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
        frapper(target);
    }

    /** Blesse la cible avec les dégâts réglés, et lui transmet peut-être l'effet de sa couleur. */
    private void frapper(LivingEntity target) {
        if (doHurtTarget(target)) Contagion.transmettre(this, ID, getVariant(), target);
    }

    // ---- traînée par les jambes ----

    /** Étape de la traînée en cours, des deux côtés. */
    public int traine() {
        return entityData.get(TRAINE);
    }

    /** Effort du joueur pour se libérer, de 0 à 1. */
    public float effort() {
        return entityData.get(EFFORT) / 100F;
    }

    /** Tient-il encore ce joueur ? Côté serveur. */
    boolean tient(Entity e) {
        return proie == e && !lache && isAlive() && !isRemoved() && e.isAlive() && !e.isRemoved()
                && !(e instanceof Player p && fr.pandoramc.coma.Coma.actif(p));
    }

    private static Vec3 devant(float yaw) {
        return Vec3.directionFromRotation(0F, yaw);
    }

    /** Il faut un joueur debout au sol, la place de tomber derrière lui, et la place de reculer derrière le monstre. */
    private boolean peutTrainer(Player p) {
        if (p.isCreative() || p.isSpectator() || p.isPassenger() || p.isSleeping() || fr.pandoramc.coma.Coma.actif(p)
                || !onGround() || isInWater() || p.isInWater() || isVehicle() || Math.abs(p.getY() - getY()) > 1.1) return false;
        Vec3 vers = p.position().subtract(position()).multiply(1, 0, 1);
        if (vers.lengthSqr() < 1.0E-4) return false;
        vers = vers.normalize();
        Vec3 milieu = p.position().add(0, 0.5, 0), tete = position().add(vers.scale(Traine.DISTANCE + 0.3));
        if (!libre(milieu, new Vec3(tete.x, milieu.y, tete.z))) return false;
        for (int i = 1; i <= 3; i++) {
            AABB ici = getBoundingBox().deflate(0.05).move(vers.scale(-i));
            if (!level().noCollision(this, ici.move(0, 0.1, 0)) && !level().noCollision(this, ici.move(0, 1.05, 0))) return false;
        }
        return true;
    }

    private boolean libre(Vec3 de, Vec3 vers) {
        return level().clip(new ClipContext(de, vers, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    private void etape(int etape) {
        traineTicks = 0;
        entityData.set(TRAINE, etape);
        if (etape == Traine.RIEN && attackType == DRAG) attackType = NONE;
    }

    /** Il se ramasse puis saute sur les jambes ; il peut encore manquer son coup. */
    private void saisir(Player p) {
        attackType = DRAG;
        attackLeft = 0;
        cooldown = Mobs.get(ID, "cadence") * 2;
        traineSens = faireFace(p.position());
        etape(Traine.SAISIE);
        playSound(SoundEvents.RAVAGER_ATTACK, 1.0F, 1.1F);
    }

    /** La gueule se referme : le joueur est pris s'il est resté à portée, devant lui. */
    private void refermer() {
        if (!(getTarget() instanceof Player p) || !p.isAlive() || !getBoundingBox().inflate(1.6, 0.6, 1.6).intersects(p.getBoundingBox())) return;
        Vec3 vers = p.position().subtract(position()), avant = devant(traineSens);
        if (vers.horizontalDistanceSqr() > 0.25 && vers.x * avant.x + vers.z * avant.z < 0.35 * vers.horizontalDistance()) return;
        traineSens = faireFace(p.position());
        if (!peutTrainer(p)) return;
        setBase(Attributes.ATTACK_DAMAGE, Mobs.get(ID, "morsure") / 2.0);
        frapper(p);
        // Le bouclier, un vêtement ou le coma ont pu changer la donne.
        if (!p.isAlive() || fr.pandoramc.coma.Coma.actif(p)) return;
        proie = p;
        prise = null;
        lache = false;
        effort = 0F;
        parcouru = 0.0;
        bloque = enLair = 0;
        entityData.set(EFFORT, 0);
        entityData.set(COUPS, 0);
        if (!p.startRiding(this, true)) {
            proie = null;
            return;
        }
        p.stopUsingItem();
        p.setSprinting(false);
        if (p.containerMenu != p.inventoryMenu) p.closeContainer();
        p.setForcedPose(Pose.SWIMMING);
        playSound(Mobs.FOSSOYEUR_CLAW.get(), 1.0F, 0.8F);
    }

    /** Le joueur donne un coup de pied : il faut changer de jambe à chaque fois. */
    void coupDePied(Player p, boolean droite) {
        int avant = entityData.get(COUPS);
        if (!tient(p) || tickCount - dernierCoup < 2 || avant > 1 && (avant & 1) == (droite ? 1 : 0)) return;
        dernierCoup = tickCount;
        entityData.set(COUPS, (avant / 2 + 1) * 2 + (droite ? 1 : 0));
        playSound(SoundEvents.PLAYER_ATTACK_WEAK, 0.7F, 0.8F + random.nextFloat() * 0.2F);
        forcer(100F / Mobs.get(ID, "traine_coups"));
    }

    private void forcer(float plus) {
        effort = Mth.clamp(effort + plus, 0F, 100F);
        entityData.set(EFFORT, Math.round(effort));
        if (effort < 100F) return;
        // Libre : le dernier coup part dans le museau.
        lacher();
        etape(Traine.REPOUSSE);
        cooldown = Math.max(cooldown, Traine.REPOUSSE_TICKS + 10);
        playSound(SoundEvents.PLAYER_ATTACK_STRONG, 1.0F, 0.7F);
        playSound(Mobs.FOSSOYEUR_HURT.get(), 1.2F, 0.95F);
    }

    /** Un autre joueur qui frappe le monstre aide celui qui est traîné. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean touche = super.hurt(source, amount);
        if (touche && isAlive() && proie != null && source.getEntity() instanceof LivingEntity) forcer(amount * 5F);
        return touche;
    }

    private void lacher() {
        Player p = proie;
        if (p == null) return;
        lache = true;
        if (p.getVehicle() == this) p.stopRiding();
        if (!fr.pandoramc.coma.Coma.actif(p)) p.setForcedPose(null);
        proie = null;
        lache = false;
        prise = null;
        traineAttente = Mobs.get(ID, "traine_delai") * 20;
    }

    /** Fin de la traînée ; {@code mord} : avec la dernière morsure. */
    void finir(boolean mord) {
        Player p = proie;
        if (p != null && mord && p.isAlive()) {
            p.invulnerableTime = 0;
            setBase(Attributes.ATTACK_DAMAGE, Mobs.get(ID, "morsure"));
            frapper(p);
        }
        lacher();
    }

    private void tickTraine() {
        if (traineAttente > 0) traineAttente--;
        int etape = traine();
        if (etape == Traine.RIEN) return;
        if (!isAlive() || proie != null && (proie.getVehicle() != this || !tient(proie))) {
            lacher();
            // Sa proie lui a échappé ou est tombée dans le coma : il relève la tête.
            etape(Traine.RIEN);
            return;
        }
        if (etape == Traine.TIRE && proie == null) {
            etape(Traine.RIEN);
            return;
        }
        getNavigation().stop();
        tourner(traineSens);
        int t = ++traineTicks;
        if (proie != null && effort > 0F) {
            effort = Math.max(0F, effort - Traine.RELACHE * 5F / Mobs.get(ID, "traine_coups"));
            entityData.set(EFFORT, Math.round(effort));
        }
        switch (etape) {
            case Traine.SAISIE -> {
                if (t == Traine.SAISIE_PRISE) refermer();
                if (t >= Traine.SAISIE_TICKS) etape(proie != null ? Traine.TIRE : Traine.RIEN);
            }
            case Traine.TIRE -> tirer(t);
            case Traine.SECOUE -> {
                if (t == 2) playSound(Mobs.FOSSOYEUR_GROWL.get(), 1.4F, 1.2F);
                if (t == Traine.SECOUE_MORSURE) {
                    finir(true);
                    playSound(Mobs.FOSSOYEUR_ROAR.get(), 1.2F, 1.0F);
                }
                if (t >= Traine.SECOUE_TICKS) etape(Traine.RIEN);
            }
            default -> {
                if (t >= Traine.REPOUSSE_TICKS) etape(Traine.RIEN);
            }
        }
    }

    /** Il recule en ligne droite, jusqu'à la distance réglée, un obstacle, un vide ou un liquide. */
    private void tirer(int t) {
        double pas = Mobs.get(ID, "traine_vitesse") / 200.0, fait = Math.hypot(getX() - xo, getZ() - zo);
        if (t > 1) {
            parcouru += fait;
            bloque = fait < pas * 0.5 ? bloque + 1 : 0;
        }
        enLair = onGround() ? 0 : enLair + 1;
        Vec3 arriere = devant(traineSens).scale(-1);
        if (parcouru >= Mobs.get(ID, "traine_blocs") || bloque > 6 || enLair > 12 || isInWater() || isInLava() || !sol(arriere)) {
            etape(Traine.SECOUE);
            return;
        }
        setDeltaMovement(arriere.x * pas, getDeltaMovement().y, arriere.z * pas);
        int degats = Mobs.get(ID, "traine_degats");
        if (degats > 0 && t % 20 == 0) {
            proie.invulnerableTime = 0;
            proie.hurt(damageSources().generic(), degats);
            if (proie == null) return;
        }
        // Le corps racle le sol.
        BlockPos dessous = BlockPos.containing(proie.getX(), proie.getY() - 0.1, proie.getZ());
        BlockState bloc = level().getBlockState(dessous);
        if (bloc.isAir() || !(level() instanceof ServerLevel server)) return;
        if (t % 2 == 0) {
            Vec3 dos = proie.position().add(arriere.scale(0.6));
            server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, bloc), dos.x, dos.y + 0.05, dos.z, 4, 0.25, 0.02, 0.25, 0.02);
        }
        if (t % 5 == 0) {
            var son = bloc.getSoundType(level(), dessous, proie);
            level().playSound(null, proie.getX(), proie.getY(), proie.getZ(), son.getStepSound(), getSoundSource(), 0.6F, 0.6F + random.nextFloat() * 0.15F);
        }
        if (t % 30 == 10) playSound(Mobs.FOSSOYEUR_GROWL.get(), 1.0F, 1.1F);
    }

    /** Y a-t-il un sol sûr derrière lui, à moins de 3 blocs sous ses pattes ? */
    private boolean sol(Vec3 arriere) {
        BlockPos pos = BlockPos.containing(getX() + arriere.x * 1.2, getY() + 1.01, getZ() + arriere.z * 1.2);
        for (int i = 0; i < 5; i++, pos = pos.below()) {
            BlockState bloc = level().getBlockState(pos);
            if (!bloc.getFluidState().isEmpty() || bloc.is(net.minecraft.tags.BlockTags.FIRE)) return false;
            if (!bloc.getCollisionShape(level(), pos).isEmpty()) return true;
        }
        return false;
    }

    /** Ticks depuis que le joueur est tenu (des deux côtés). */
    public int priseTicks() {
        return priseTicks;
    }

    /** Le joueur glisse de là où il était jusque devant la gueule, puis suit le monstre, couché sur le sol. */
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        if (!(passenger instanceof Player)) {
            super.positionRider(passenger, callback);
            return;
        }
        if (prise == null) {
            prise = passenger.position();
            priseTicks = 0;
            solY = prise.y;
        }
        Vec3 but = position().add(devant(level().isClientSide ? yBodyRot : traineSens).scale(Traine.DISTANCE));
        double haut = getY() + 1.2;
        HitResult sol = level().clip(new ClipContext(new Vec3(but.x, haut, but.z), new Vec3(but.x, getY() - 2.5, but.z),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        double y = sol.getType() == HitResult.Type.MISS ? getY() : sol.getLocation().y;
        solY += Mth.clamp(y - solY, -0.3, 0.3);
        float k = Mth.clamp(priseTicks / (float) Traine.CHUTE, 0F, 1F);
        k = k * k * (3F - 2F * k);
        callback.accept(passenger, Mth.lerp(k, prise.x, but.x), solY, Mth.lerp(k, prise.z, but.z));
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        prise = null;
    }

    /** Lâché, le joueur reste là où il est couché ; si sa tête est dans un mur, il se relève plus près du monstre. */
    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 ici = passenger.position(), vers = position().subtract(ici).multiply(1, 0, 1).normalize();
        for (int i = 0; i < 4; i++) {
            Vec3 la = ici.add(vers.scale(i * 0.4)).add(0, 0.02, 0);
            if (level().noCollision(passenger, passenger.getDimensions(Pose.SWIMMING).makeBoundingBox(la))) return la;
        }
        return position();
    }

    @Override
    public boolean shouldRiderSit() {
        return false;
    }

    /** Couché, il ne peut pas tourner la tête derrière lui. */
    @Override
    public void onPassengerTurned(Entity passenger) {
        float face = yBodyRot + 180F, ecart = Mth.wrapDegrees(passenger.getYRot() - face), borne = Mth.clamp(ecart, -75F, 75F);
        if (priseTicks <= Traine.CHUTE) return;
        passenger.yRotO += borne - ecart;
        passenger.setYRot(passenger.getYRot() + borne - ecart);
        passenger.setYHeadRot(passenger.getYRot());
        passenger.setXRot(Mth.clamp(passenger.getXRot(), -70F, 45F));
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!level().isClientSide) return;
        if (TRAINE.equals(key) && traine() != Traine.RIEN) {
            animTraine = traine();
            animTraineStart = tickCount;
        } else if (COUPS.equals(key) && entityData.get(COUPS) > 1) {
            coupStart = tickCount;
            coupDroite = (entityData.get(COUPS) & 1) == 1;
        }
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
        if (isVehicle()) priseTicks++;
        if (level().isClientSide) {
            runO = run;
            tireO = tire;
            tire += Mth.clamp((traine() != Traine.RIEN && isAlive() ? 1F : 0F) - tire, -0.2F, 0.34F);
            // Il galope quand il chasse, ou dès qu'il va vite (quand il fuit, par exemple).
            float speed = walkAnimation.speed();
            boolean galloping = (isAggressive() && speed > 0.25F) || speed > 0.55F;
            run += ((galloping ? 1F : 0F) - run) * 0.3F;
            if (animAttack != NONE && tickCount - animAttackStart > (animAttack == BITE ? BITE_TICKS : CLAW_TICKS)) {
                animAttack = NONE;
            }
            return;
        }
        tickTraine();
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
            return brain().validTarget(target);
        }

        @Override
        public boolean canUse() {
            return valid(getTarget());
        }

        @Override
        public boolean canContinueToUse() {
            return traine() != Traine.RIEN || valid(getTarget());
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
            if (target == null || traine() != Traine.RIEN) return;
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
        // Puis le cadavre reste au sol le temps réglé (Systèmes › Mob › Butin et cadavre), pour le dépeçage.
        Corps.tickDeath(this, DEATH_TICKS);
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
        // Au repos : souffle rauque ou grognement rauque, au hasard.
        return random.nextBoolean() ? Mobs.FOSSOYEUR_GROWL.get() : Mobs.FOSSOYEUR_BREATH.get();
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
        // Pas lourds griffus (prise ElevenLabs, 10 variantes tirées au hasard).
        playSound(Mobs.FOSSOYEUR_STEP.get(), 0.5F, 0.95F + random.nextFloat() * 0.1F);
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
