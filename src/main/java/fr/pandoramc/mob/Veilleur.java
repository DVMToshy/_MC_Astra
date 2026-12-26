package fr.pandoramc.mob;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Veilleur : grand monstre voûté de 3 blocs de haut, aux bras très longs. Par défaut agressif (comportement
 * réglable dans Systèmes › Mob) : il marche vers les joueurs, les frappe d'un coup de griffe, et de temps en temps
 * en attrape un, le soulève et le mord à la gorge : c'est la morsure mortelle. Le joueur attrapé ne peut plus
 * bouger, voit la scène par ses propres yeux, et meurt quand le monstre le lâche.
 * Une porte ne l'arrête pas : si sa proie est passée derrière, il l'ouvre (ou la trouve ouverte), puis s'accroupit
 * pour passer dessous ; l'attaque qui suit est alors toujours la morsure mortelle. Sans proie, il lui arrive aussi
 * de franchir une porte restée ouverte.
 * Si sa proie se cache derrière un mur percé d'un trou d'un bloc à hauteur de tête, il vient y regarder, se met de
 * profil contre le mur et y enfonce le bras jusqu'à l'épaule pour ratisser derrière.
 * Ses réglages (vie, dégâts, vitesses, fréquence de la morsure…) viennent du système Mob.
 */
public class Veilleur extends Monster implements Mobs.Custom {
    public static final String ID = "veilleur";
    public static final int VARIANTS = 2;
    private static final String[] COLORS = {"standard", "noir"};
    /** Ce qu'il est en train de faire : rien, coup de griffe, morsure mortelle, passage d'une porte, bras par un trou. */
    public static final int NONE = 0, CLAW = 1, EXEC = 2, PASS = 3, REACH = 4;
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
    private static final byte EVENT_CLAW = 81, EVENT_EXEC = 82, EVENT_BLOOD = 83, EVENT_PASS = 84, EVENT_REACH = 85;
    /** Il se place à cette distance du milieu de la porte avant de l'ouvrir (comme dans l'animation), en blocs. */
    private static final double DOOR_START = 2.0;
    /** Il cherche une porte jusqu'à cette distance, autour de lui puis autour de sa proie, en blocs. */
    private static final int DOOR_SEARCH = 10;
    /**
     * Bras glissé par un trou : jusqu'où ses griffes ratissent derrière le mur à chacun de ses deux coups
     * (le premier de côté, à hauteur du trou ; le second au sol), en blocs depuis le milieu du mur, puis en largeur.
     */
    private static final double[] REACH_RANGE = {2.5, 2.2};
    private static final double[] REACH_ASIDE = {1.4, 0.8};
    /** Un mob qui marche au sol avance de 43,17 × (attribut de vitesse)² blocs par seconde. */
    private static final double SPEED_K = 43.17;

    private static final EntityDataAccessor<Integer> VARIANT =
            SynchedEntityData.defineId(Veilleur.class, EntityDataSerializers.INT);
    /** La porte qu'il franchit (bloc du bas) ou le mur du trou, connus des joueurs pour le dessiner au bon endroit. */
    private static final EntityDataAccessor<BlockPos> DOOR =
            SynchedEntityData.defineId(Veilleur.class, EntityDataSerializers.BLOCK_POS);
    /** Sens du passage (2 premiers bits : nord, sud, ouest, est) ; +4 si l'animation est jouée retournée (gauche et droite échangées). */
    private static final EntityDataAccessor<Integer> DOOR_SIDE =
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

    // Côté serveur : la porte qui le sépare de sa proie.
    /** La porte choisie (bloc du bas) : il va se placer devant, puis la franchit. null = aucune. */
    private @Nullable BlockPos doorPos = null;
    /** Vrai si ce n'est pas une porte mais un trou dans un mur ({@code doorPos} = le bloc du mur sous le trou). */
    private boolean doorHole = false;
    /** Le sens dans lequel il la franchit. */
    private Direction doorDir = Direction.NORTH;
    /** Ticks qu'il lui reste pour arriver devant la porte, avant de renoncer. */
    private int doorPatience = 0;
    /** Ticks avant de s'intéresser de nouveau à une porte. */
    private int doorWait = 0;
    /** Ticks avant de franchir de nouveau une porte ouverte en se promenant (sans proie). */
    private int wanderWait = 200;
    /** Ticks avant de recalculer son chemin vers la porte. */
    private int doorRepath = 0;
    /** Il cherche une fois autour de lui, une fois autour de sa proie. */
    private boolean doorNearTarget = false;
    /** Vrai s'il franchit la porte pour rejoindre une proie (et pas en se promenant). */
    private boolean doorHunt = false;
    /** Vrai après avoir franchi une porte pour rejoindre sa proie : sa prochaine attaque sera la morsure mortelle. */
    private boolean execNext = false;
    /** Pendant le passage : d'où il est parti, et le point exact où l'animation commence. */
    private Vec3 doorFrom = Vec3.ZERO, doorStart = Vec3.ZERO;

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
        // Une porte ouverte lui laisse moins de place que sa carrure (le battant prend un bout du passage) : il ne
        // tente jamais de s'y glisser debout, il resterait coincé contre le battant. Il la franchit accroupi.
        setPathfindingMalus(PathType.DOOR_OPEN, -1.0F);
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
        goalSelector.addGoal(5, new WanderDoorGoal());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VARIANT, 0);
        builder.define(DOOR, BlockPos.ZERO);
        builder.define(DOOR_SIDE, 0);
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
        // Sauvegardé au milieu d'une porte : au retour il sera remis là d'où il est parti (sinon il serait coincé dans le mur).
        if (inDoor()) {
            tag.putDouble("PorteX", doorStart.x);
            tag.putDouble("PorteY", doorStart.y);
            tag.putDouble("PorteZ", doorStart.z);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        String color = tag.getString("Couleur");
        for (int i = 0; i < COLORS.length; i++) if (COLORS[i].equals(color)) setVariant(i);
        if (tag.contains("PorteX")) {
            setPos(tag.getDouble("PorteX"), tag.getDouble("PorteY"), tag.getDouble("PorteZ"));
            setNoGravity(false);
        }
    }

    // ---- attaques ----

    /** Il s'arrête et se tourne vers sa cible, puis la griffe ou, de temps en temps, l'attrape pour la mordre. */
    private void startAttack(LivingEntity target) {
        getNavigation().stop();
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * (180.0 / Math.PI)) - 90F;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        // Après une porte franchie, c'est toujours la morsure mortelle (sauf si elle est réglée sur « jamais »).
        int chance = Mobs.get(ID, "morsure_chance");
        boolean bite = execNext ? chance > 0 : execWait <= 0 && random.nextInt(100) < chance;
        if (target instanceof Player player && bite && canGrab(player) && startExecution(player, yaw)) {
            execNext = false;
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
        return player.isAlive() && !player.isCreative() && !player.isSpectator() && !player.isPassenger() && !fr.pandoramc.coma.Coma.actif(player)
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
        if (kill && player.isAlive() && player.getVehicle() == this && !player.isCreative() && !player.isSpectator()
                && !fr.pandoramc.coma.Coma.actif(player)) {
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
        if (player != null && (!player.isAlive() || fr.pandoramc.coma.Coma.actif(player))) {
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

    // ---- portes ----

    /** Vrai pendant qu'il passe une porte ou glisse le bras par un trou (côté client : tant que l'animation se joue). */
    public boolean inDoor() {
        int type = level().isClientSide ? animAttack : attackType;
        return type == PASS || type == REACH;
    }

    private static int duration(int type) {
        return switch (type) {
            case EXEC -> EXEC_TICKS;
            case PASS -> VeilleurPorte.PASSAGE_TICKS;
            case REACH -> VeilleurPorte.BRAS_TICKS;
            default -> CLAW_TICKS;
        };
    }

    private static float ease(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** Une porte qu'il sait franchir : déjà ouverte, ou qui s'ouvre à la main (une porte en fer fermée l'arrête). */
    private static boolean usableDoor(BlockState state) {
        return state.getBlock() instanceof DoorBlock door && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                && (door.isOpen(state) || door.type().canOpenByHand());
    }

    /** Rien ne gêne dans ce bloc : il est vide, ou il n'y a qu'un tapis, une plaque de pression… */
    private boolean free(BlockPos pos) {
        VoxelShape shape = level().getBlockState(pos).getCollisionShape(level(), pos);
        return shape.isEmpty() || shape.max(Direction.Axis.Y) <= 0.2;
    }

    /** {@code height} blocs libres à partir de {@code feet} ; {@code floor} : et un sol plein juste dessous. */
    private boolean room(BlockPos feet, int height, boolean floor) {
        for (int i = 0; i < height; i++) if (!free(feet.above(i))) return false;
        if (!floor) return true;
        BlockPos below = feet.below();
        VoxelShape shape = level().getBlockState(below).getCollisionShape(level(), below);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) > 0.9;
    }

    /** De son côté de la porte : les deux cases où il se tient debout pour l'ouvrir. */
    private boolean nearSide(BlockPos door, Direction dir) {
        return room(door.relative(dir, -1), 3, true) && room(door.relative(dir, -2), 3, true);
    }

    /** Le bloc situé {@code k} cases à sa gauche (à sa droite si négatif) quand il regarde dans ce sens. */
    private static BlockPos aside(BlockPos pos, Direction dir, int k) {
        return pos.offset(dir.getStepZ() * k, 0, -dir.getStepX() * k);
    }

    /** Complètement vide : ni bloc, ni vitre, ni barreau (son bras doit pouvoir y passer). */
    private boolean open(BlockPos pos) {
        return level().getBlockState(pos).getCollisionShape(level(), pos).isEmpty();
    }

    /**
     * Un trou d'un bloc dans un mur, à hauteur de tête, par où glisser le bras. {@code base} est le bloc du mur au
     * niveau de ses pieds, le trou est juste au-dessus. Il faut du plein au-dessus et de chaque côté du trou, et
     * derrière le mur du vide sur 2 blocs de profondeur et 3 de large (là où son bras ratisse).
     */
    private boolean holeAt(BlockPos base, Direction dir) {
        BlockPos hole = base.above();
        if (!open(hole) || free(hole.above()) || free(aside(hole, dir, 1)) || free(aside(hole, dir, -1))) return false;
        for (int d = 1; d <= 2; d++) {
            BlockPos behind = hole.relative(dir, d);
            if (!open(behind) || !open(aside(behind, dir, 1)) || !open(aside(behind, dir, -1))) return false;
            if (!free(base.relative(dir, d))) return false;
        }
        return true;
    }

    /**
     * De son côté du mur : la place de se mettre de profil contre le mur, l'épaule dans le trou. Son corps part
     * vers sa gauche (vers sa droite si {@code mirror}) et sa tête de l'autre côté.
     */
    private boolean holeRoom(BlockPos base, Direction dir, boolean mirror) {
        int rear = mirror ? -1 : 1;
        BlockPos near = base.relative(dir, -1), far = base.relative(dir, -2);
        return room(aside(near, dir, rear), 3, true) && room(aside(far, dir, rear), 3, false)
                && room(aside(near, dir, -rear), 3, false) && room(aside(far, dir, -rear), 3, false);
    }

    /** Derrière la porte : la place de sortir accroupi, puis de se relever (il fait 3 blocs de haut). */
    private boolean canPassThrough(BlockPos door, Direction dir) {
        return room(door.relative(dir, 1), 2, true) && room(door.relative(dir, 2), 3, true);
    }

    /** Le point où l'animation commence : face à la porte, à 2 blocs de son milieu. */
    private static Vec3 startPoint(BlockPos door, Direction dir, double y) {
        return new Vec3(door.getX() + 0.5 - dir.getStepX() * DOOR_START, y, door.getZ() + 0.5 - dir.getStepZ() * DOOR_START);
    }

    /**
     * Le sens dans lequel franchir cette porte pour rejoindre sa proie, ou null si la porte ne les sépare pas
     * (ils sont du même côté, ou la proie est partie ailleurs).
     */
    private @Nullable Direction side(BlockPos door, Direction facing, LivingEntity target) {
        double cx = door.getX() + 0.5, cz = door.getZ() + 0.5;
        double mine = (getX() - cx) * facing.getStepX() + (getZ() - cz) * facing.getStepZ();
        double theirs = (target.getX() - cx) * facing.getStepX() + (target.getZ() - cz) * facing.getStepZ();
        if (Math.abs(mine) < 0.5 || Math.abs(theirs) < 0.5 || (mine > 0) == (theirs > 0)) return null;
        double aside = Math.abs((target.getX() - cx) * facing.getStepZ() - (target.getZ() - cz) * facing.getStepX());
        if (aside > 10.0 || Math.abs(target.getY() - door.getY()) > 4.0) return null;
        return theirs > 0 ? facing : facing.getOpposite();
    }

    /**
     * Il ne trouve pas de chemin jusqu'à sa proie, ou il piétine sans l'atteindre ({@code stuck}) :
     * y a-t-il une porte entre eux ?
     */
    private void lookForDoor(LivingEntity target, boolean stuck) {
        boolean doors = Mobs.get(ID, "portes") != 0, holes = Mobs.get(ID, "trous") != 0;
        if (!doors && !holes) return;
        Path path = getNavigation().getPath();
        if (!stuck && path != null && path.canReach()) return;
        doorNearTarget = !doorNearTarget;
        if (doors && findDoor(target, doorNearTarget ? target.blockPosition() : blockPosition())) return;
        // Pas de porte pour entrer : un trou dans le mur, juste devant sa proie, par où passer le bras ?
        if (holes && findHole(target)) return;
        // Rien cette fois : il regardera de nouveau dans un instant, de l'autre côté.
        doorWait = 12;
    }

    /** Cherche autour de {@code me} la porte qui le sépare de sa proie (celle qui lui fait le moins de détour). */
    private boolean findDoor(LivingEntity target, BlockPos me) {
        Level level = level();
        int r = DOOR_SEARCH;
        if (!level.isLoaded(me.offset(-r, 0, -r)) || !level.isLoaded(me.offset(r, 0, -r))
                || !level.isLoaded(me.offset(-r, 0, r)) || !level.isLoaded(me.offset(r, 0, r))) return false;
        double best = Math.sqrt(distanceToSqr(target)) + 16.0;
        BlockPos found = null;
        Direction foundDir = Direction.NORTH;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    pos.set(me.getX() + dx, me.getY() + dy, me.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!usableDoor(state)) continue;
                    Direction dir = side(pos, state.getValue(DoorBlock.FACING), target);
                    if (dir == null) continue;
                    BlockPos door = pos.immutable();
                    if (!nearSide(door, dir) || !canPassThrough(door, dir)) continue;
                    double cost = Math.sqrt(distanceToSqr(startPoint(door, dir, door.getY())))
                            + Math.sqrt(target.distanceToSqr(Vec3.atBottomCenterOf(door)));
                    if (cost < best) {
                        best = cost;
                        found = door;
                        foundDir = dir;
                    }
                }
            }
        }
        if (found == null) return false;
        doorPos = found;
        doorDir = foundDir;
        doorHole = false;
        // Le temps d'y aller : 5 secondes, plus ce qu'il faut pour la distance.
        doorPatience = 100 + (int) (Math.sqrt(distanceToSqr(startPoint(found, foundDir, found.getY()))) * 6.0);
        doorRepath = 0;
        return true;
    }

    /**
     * Cherche, tout près de sa proie, un trou d'un bloc dans le mur qui les sépare : assez près d'elle pour que son
     * bras l'atteigne, avec la place de se mettre contre le mur de son côté et un chemin pour y aller.
     */
    private boolean findHole(LivingEntity target) {
        Level level = level();
        BlockPos around = target.blockPosition();
        int r = 3;
        if (!level.isLoaded(around.offset(-r - 3, 0, -r - 3)) || !level.isLoaded(around.offset(r + 3, 0, -r - 3))
                || !level.isLoaded(around.offset(-r - 3, 0, r + 3)) || !level.isLoaded(around.offset(r + 3, 0, r + 3))) return false;
        double best = Double.MAX_VALUE;
        BlockPos found = null;
        Direction foundDir = Direction.NORTH;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    pos.set(around.getX() + dx, around.getY() + dy, around.getZ() + dz);
                    if (!open(pos.above())) continue;
                    BlockPos base = pos.immutable();
                    for (Direction dir : Direction.Plane.HORIZONTAL) {
                        if (!inReach(target, base, dir, 0) && !inReach(target, base, dir, 1)) continue;
                        double mine = (getX() - base.getX() - 0.5) * dir.getStepX() + (getZ() - base.getZ() - 0.5) * dir.getStepZ();
                        if (mine > -0.5 || !holeAt(base, dir) || !nearSide(base, dir)) continue;
                        if (!holeRoom(base, dir, false) && !holeRoom(base, dir, true)) continue;
                        double away = distanceToSqr(startPoint(base, dir, base.getY()));
                        if (away < best) {
                            best = away;
                            found = base;
                            foundDir = dir;
                        }
                    }
                }
            }
        }
        if (found == null) return false;
        Vec3 start = startPoint(found, foundDir, found.getY());
        Path path = getNavigation().createPath(start.x, start.y, start.z, 0);
        if (path == null || !path.canReach()) return false;
        doorPos = found;
        doorDir = foundDir;
        doorHole = true;
        doorPatience = 100 + (int) (Math.sqrt(best) * 6.0);
        doorRepath = 0;
        return true;
    }

    /**
     * Sans proie : cherche près de lui une porte restée ouverte qu'il a la place de franchir, et un chemin pour
     * aller se placer devant. Il n'ouvre jamais une porte fermée pour se promener.
     */
    private boolean findOpenDoor() {
        Level level = level();
        BlockPos me = blockPosition();
        int r = 8;
        if (!level.isLoaded(me.offset(-r, 0, -r)) || !level.isLoaded(me.offset(r, 0, -r))
                || !level.isLoaded(me.offset(-r, 0, r)) || !level.isLoaded(me.offset(r, 0, r))) return false;
        double best = Double.MAX_VALUE;
        BlockPos found = null;
        Direction foundDir = Direction.NORTH;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    pos.set(me.getX() + dx, me.getY() + dy, me.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!usableDoor(state) || !state.getValue(DoorBlock.OPEN)) continue;
                    Direction facing = state.getValue(DoorBlock.FACING);
                    double mine = (getX() - pos.getX() - 0.5) * facing.getStepX() + (getZ() - pos.getZ() - 0.5) * facing.getStepZ();
                    if (Math.abs(mine) < 0.5) continue;
                    Direction dir = mine < 0 ? facing : facing.getOpposite();
                    BlockPos door = pos.immutable();
                    if (!nearSide(door, dir) || !canPassThrough(door, dir)) continue;
                    double away = distanceToSqr(startPoint(door, dir, door.getY()));
                    if (away < best) {
                        best = away;
                        found = door;
                        foundDir = dir;
                    }
                }
            }
        }
        if (found == null) return false;
        Vec3 start = startPoint(found, foundDir, found.getY());
        Path path = getNavigation().createPath(start.x, start.y, start.z, 0);
        if (path == null || !path.canReach()) return false;
        doorPos = found;
        doorDir = foundDir;
        doorHole = false;
        // Le temps d'y aller au pas.
        doorPatience = 100 + (int) (Math.sqrt(best) * 20.0);
        doorRepath = 8;
        getNavigation().moveTo(path, walkFactor);
        return true;
    }

    /** Il laisse tomber la porte (ou le trou) choisie, et n'en cherche pas d'autre avant {@code wait} ticks. */
    private void dropDoor(int wait) {
        if (inDoor()) return;
        doorPos = null;
        doorHole = false;
        doorWait = Math.max(doorWait, wait);
    }

    /**
     * Il va se placer devant la porte choisie. Vrai tant qu'il s'en occupe (le reste attend).
     * {@code target} : sa proie, ou null s'il se promène (la porte doit alors être restée ouverte).
     */
    private boolean approachDoor(@Nullable LivingEntity target, double speed) {
        BlockPos door = doorPos;
        if (door == null) return false;
        BlockState state = level().getBlockState(door);
        boolean still;
        if (doorHole) {
            // Un trou : sa proie doit rester derrière ce mur, pas trop loin.
            still = target != null && holeAt(door, doorDir) && nearHole(target, door);
        } else {
            still = usableDoor(state) && (target != null
                    ? side(door, state.getValue(DoorBlock.FACING), target) == doorDir
                    : state.getValue(DoorBlock.OPEN) && state.getValue(DoorBlock.FACING).getAxis() == doorDir.getAxis());
        }
        if (--doorPatience <= 0 || !still) {
            dropDoor(60);
            return false;
        }
        Vec3 start = startPoint(door, doorDir, door.getY());
        double dx = start.x - getX(), dz = start.z - getZ();
        double away = dx * dx + dz * dz;
        boolean sameFloor = Math.abs(getY() - door.getY()) < 0.6;
        if (away < 0.7 * 0.7 && sameFloor && onGround()) {
            if (doorHole) beginHole(door);
            else beginDoor(target, door, state);
            return true;
        }
        getLookControl().setLookAt(door.getX() + 0.5, door.getY() + 1.2, door.getZ() + 0.5, 30F, 30F);
        if (away < 2.0 * 2.0 && sameFloor && getNavigation().isDone()) {
            // Tout près : il va droit sur le point de départ.
            getMoveControl().setWantedPosition(start.x, getY(), start.z, speed);
        } else if (--doorRepath <= 0) {
            doorRepath = 8;
            getNavigation().moveTo(start.x, door.getY(), start.z, speed);
        }
        return true;
    }

    /**
     * Vrai si cette proie est derrière le mur, là où ses griffes passent à ce coup-là
     * ({@code rake} 0 : de côté, à hauteur du trou ; 1 : au sol, devant le trou).
     */
    private static boolean inReach(LivingEntity e, BlockPos base, Direction dir, int rake) {
        double cx = base.getX() + 0.5, cz = base.getZ() + 0.5;
        double ahead = (e.getX() - cx) * dir.getStepX() + (e.getZ() - cz) * dir.getStepZ();
        double aside = (e.getX() - cx) * dir.getStepZ() - (e.getZ() - cz) * dir.getStepX();
        double low = base.getY() + (rake == 0 ? 0.9 : 0.0), high = base.getY() + (rake == 0 ? 2.1 : 1.3);
        return ahead > 0.5 && ahead < REACH_RANGE[rake] && Math.abs(aside) < REACH_ASIDE[rake]
                && e.getY() < high && e.getY() + e.getBbHeight() > low;
    }

    /** Vrai tant que sa proie reste de l'autre côté de ce mur, pas loin du trou. */
    private boolean nearHole(LivingEntity e, BlockPos base) {
        double cx = base.getX() + 0.5, cz = base.getZ() + 0.5;
        double ahead = (e.getX() - cx) * doorDir.getStepX() + (e.getZ() - cz) * doorDir.getStepZ();
        double aside = (e.getX() - cx) * doorDir.getStepZ() - (e.getZ() - cz) * doorDir.getStepX();
        return ahead > 0.5 && ahead < 4.0 && Math.abs(aside) < 2.5 && Math.abs(e.getY() - base.getY()) < 2.0;
    }

    /** Devant la porte : il commence à la franchir ({@code target} : sa proie, ou null s'il se promène). */
    private void beginDoor(@Nullable LivingEntity target, BlockPos door, BlockState state) {
        if (!nearSide(door, doorDir) || !canPassThrough(door, doorDir)) {
            dropDoor(200);
            return;
        }
        // Un autre Veilleur est déjà sous cette porte : il attend son tour.
        if (busyWithOther(door)) return;
        doorHunt = target != null;
        // L'animation est faite pour un battant qui, ouvert, se range à sa gauche ; s'il se range à sa droite,
        // on la joue retournée (gauche et droite échangées).
        boolean mirror = false;
        VoxelShape leaf = state.setValue(DoorBlock.OPEN, true).getShape(level(), door);
        if (!leaf.isEmpty()) {
            Vec3 middle = leaf.bounds().getCenter();
            mirror = (middle.x - 0.5) * doorDir.getStepZ() - (middle.z - 0.5) * doorDir.getStepX() < 0.0;
        }
        beginManoeuvre(PASS, door, mirror);
    }

    /**
     * Devant le trou : il regarde dedans, se met de profil contre le mur et y enfonce le bras. L'animation le fait
     * se ranger vers sa gauche ; s'il n'y a de la place qu'à sa droite, on la joue retournée.
     */
    private void beginHole(BlockPos base) {
        boolean mirror = !holeRoom(base, doorDir, false);
        if (!nearSide(base, doorDir) || !holeAt(base, doorDir) || (mirror && !holeRoom(base, doorDir, true))) {
            dropDoor(200);
            return;
        }
        if (busyWithOther(base)) return;
        doorHunt = true;
        beginManoeuvre(REACH, base, mirror);
    }

    /** Un autre Veilleur est déjà occupé à cette porte ou à ce trou. */
    private boolean busyWithOther(BlockPos door) {
        return !level().getEntitiesOfClass(Veilleur.class, new AABB(door).inflate(3.0), v -> v != this && v.inDoor()).isEmpty();
    }

    /** Début d'une porte ({@link #PASS}) ou d'un bras par un trou ({@link #REACH}) : à partir de là, il suit l'animation. */
    private void beginManoeuvre(int type, BlockPos door, boolean mirror) {
        getNavigation().stop();
        attackType = type;
        attackLeft = duration(type);
        cooldown = attackLeft + 10;
        doorFrom = position();
        doorStart = startPoint(door, doorDir, getY());
        entityData.set(DOOR, door);
        entityData.set(DOOR_SIDE, doorDir.get2DDataValue() | (mirror ? 4 : 0));
        // Pendant la manœuvre, c'est le serveur qui le déplace : plus de collisions (il est sous le linteau, ou
        // collé au mur) ni de chute.
        noPhysics = true;
        setNoGravity(true);
        setDeltaMovement(Vec3.ZERO);
        level().broadcastEntityEvent(this, type == REACH ? EVENT_REACH : EVENT_PASS);
    }

    /** Le passage d'une porte, tick après tick (côté serveur) : il suit le trajet de l'animation. */
    private void tickDoor(int tick) {
        BlockPos door = doorPos;
        if (door == null) return;
        boolean pass = attackType == PASS;
        int total = duration(attackType);
        float[] track = pass ? VeilleurPorte.PASSAGE : VeilleurPorte.BRAS;
        getNavigation().stop();
        // Il se tourne vers la porte et glisse jusqu'au point de départ exact, puis avance comme dans l'animation.
        float yaw = Mth.approachDegrees(getYRot(), doorDir.toYRot(), 30F);
        setYRot(yaw);
        setXRot(0F);
        yBodyRot = yaw;
        yHeadRot = yaw;
        float slide = ease((tick + 1) / 6F);
        double ahead = track[Math.min(tick + 1, total)];
        setPos(Mth.lerp(slide, doorFrom.x, doorStart.x) + doorDir.getStepX() * ahead, doorStart.y,
                Mth.lerp(slide, doorFrom.z, doorStart.z) + doorDir.getStepZ() * ahead);
        setDeltaMovement(Vec3.ZERO);
        // Sa main pousse la porte. Tant qu'il est dessous elle reste ouverte : on ne peut pas la lui refermer dessus.
        if (pass && tick >= VeilleurPorte.OUVRE && tick < total - 15) {
            BlockState state = level().getBlockState(door);
            if (state.getBlock() instanceof DoorBlock block && !block.isOpen(state) && block.type().canOpenByHand()) {
                block.setOpen(this, level(), state, door, true);
            }
        }
        if (pass) return;
        for (int i = 0; i < VeilleurPorte.COUPS.length; i++) {
            if (tick == VeilleurPorte.COUPS[i] - 5) son(sonGriffe(), 0.9F, 0.7F + random.nextFloat() * 0.1F);
            if (tick == VeilleurPorte.COUPS[i]) rake(door, Math.min(i, REACH_RANGE.length - 1));
        }
    }

    /** Ses griffes ratissent derrière le mur : ceux qu'elles touchent sont blessés et tirés vers le trou. */
    private void rake(BlockPos door, int rake) {
        setBase(Attributes.ATTACK_DAMAGE, Mobs.get(ID, "griffe"));
        LivingEntity target = getTarget();
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, new AABB(door).inflate(4.0, 2.0, 4.0))) {
            if (e == this || !(e instanceof Player || e == target)) continue;
            if (!brain().validTarget(e) || !inReach(e, door, doorDir, rake)) continue;
            if (doHurtTarget(e)) {
                e.setDeltaMovement(-doorDir.getStepX() * 0.5, 0.15, -doorDir.getStepZ() * 0.5);
                e.hurtMarked = true;
            }
        }
    }

    /** Fin du passage : il est exactement là où l'animation le laisse, et retrouve ses collisions. */
    private void endDoor() {
        boolean pass = attackType == PASS;
        double ahead = pass ? VeilleurPorte.PASSAGE[VeilleurPorte.PASSAGE_TICKS] : 0.0;
        setPos(doorStart.x + doorDir.getStepX() * ahead, doorStart.y, doorStart.z + doorDir.getStepZ() * ahead);
        setDeltaMovement(Vec3.ZERO);
        noPhysics = false;
        setNoGravity(false);
        if (pass && doorHunt) execNext = true;
        // Il ne recommence pas tout de suite : 3 secondes après être passé, 4 à 7 secondes après un coup de bras.
        doorWait = pass ? 60 : 80 + random.nextInt(60);
        // En promenade, il ne repasse pas une porte avant 20 à 40 secondes.
        wanderWait = 400 + random.nextInt(400);
        doorPos = null;
        doorHole = false;
    }

    /** Côté client : l'animation de la porte ou du trou se joue retournée (gauche et droite échangées). */
    public boolean doorMirror() {
        return (entityData.get(DOOR_SIDE) & 4) != 0;
    }

    /**
     * Côté client, pendant une porte : de combien décaler son dessin pour qu'il soit exactement là où l'animation
     * le veut. Le serveur le déplace aussi, mais sa position arrive avec un petit retard qui le ferait frotter
     * contre le mur.
     */
    public Vec3 doorOffset(float partialTick) {
        if ((animAttack != PASS && animAttack != REACH) || deathTime > 0) return Vec3.ZERO;
        int total = duration(animAttack);
        float[] track = animAttack == PASS ? VeilleurPorte.PASSAGE : VeilleurPorte.BRAS;
        float t = tickCount - animAttackStart + partialTick;
        if (t <= 0F || t >= total) return Vec3.ZERO;
        int a = (int) t;
        double ahead = Mth.lerp(t - a, track[a], track[Math.min(a + 1, total)]) - DOOR_START;
        BlockPos door = entityData.get(DOOR);
        Direction dir = Direction.from2DDataValue(entityData.get(DOOR_SIDE) & 3);
        double x = door.getX() + 0.5 + dir.getStepX() * ahead - Mth.lerp(partialTick, xOld, getX());
        double z = door.getZ() + 0.5 + dir.getStepZ() * ahead - Mth.lerp(partialTick, zOld, getZ());
        // Trop loin : la porte reçue n'est pas (encore) la bonne, on ne décale rien.
        if (x * x + z * z > 4.0) return Vec3.ZERO;
        float w = Math.min(ease(t / 6F), ease((total - t) / 4F));
        return new Vec3(x * w, 0.0, z * w);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == EVENT_CLAW) {
            animAttack = CLAW;
            animAttackStart = tickCount;
        } else if (id == EVENT_PASS || id == EVENT_REACH) {
            animAttack = id == EVENT_PASS ? PASS : REACH;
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
            if (animAttack == EXEC || animAttack == PASS || animAttack == REACH) {
                // Pendant la morsure ou une porte, le corps ne tourne plus : il suit exactement l'orientation donnée par le serveur.
                yBodyRot = getYRot();
                yHeadRot = getYRot();
            }
            if (animAttack != NONE && tickCount - animAttackStart > duration(animAttack) + (animAttack == EXEC ? 8 : 0)) {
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
        if (doorWait > 0) doorWait--;
        if (wanderWait > 0) wanderWait--;
        tickSons();
        if (attackLeft > 0) {
            int tick = duration(attackType) - attackLeft;
            if (attackType == PASS || attackType == REACH) {
                tickDoor(tick);
            } else if (attackType == EXEC) {
                tickExecution(tick);
                // Après l'avoir lâché, quelques gouttes tombent encore de son museau.
                if (tick > EXEC_KILL && tick < EXEC_KILL + 16 && tick % 3 == 0 && bloody) blood(muzzle(), 2, null);
            } else if (tick == CLAW_HIT) {
                strike();
            }
            attackLeft--;
            if (attackLeft == 0) {
                if (attackType == EXEC) release(false);
                if (attackType == PASS || attackType == REACH) endDoor();
                attackType = NONE;
                bloody = false;
            }
        }
    }

    /**
     * Poursuite : il avance vers sa cible et attaque dès qu'elle est à portée ; pendant l'attaque il ne bouge plus.
     * S'il ne trouve pas de chemin et qu'une porte les sépare, il va se placer devant pour la franchir.
     */
    private class HuntGoal extends Goal {
        private int repath = 0;
        /** Pour repérer qu'il piétine : là où il était au début des 2 dernières secondes. */
        private Vec3 anchor = Vec3.ZERO;
        private int anchorTicks = 0;
        private boolean stuck = false;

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
            return valid(getTarget()) || attackType == EXEC || inDoor();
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
            dropDoor(0);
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
                anchorTicks = 0;
                stuck = false;
                return;
            }
            LivingEntity target = getTarget();
            if (target == null) return;
            boolean canHit = isWithinMeleeAttackRange(target) && getSensing().hasLineOfSight(target);
            if (approachDoor(target, 1.0)) {
                // Il va vers la porte (ou vient de commencer à la franchir).
                anchorTicks = 0;
                stuck = false;
                if (attackLeft > 0) return;
            } else {
                // Il piétine : 2 secondes presque sans bouger alors que sa proie n'est pas à portée de griffe.
                if (canHit) {
                    anchorTicks = 0;
                    stuck = false;
                } else {
                    if (anchorTicks == 0) anchor = position();
                    if (++anchorTicks >= 40) {
                        stuck = position().distanceToSqr(anchor) < 0.25;
                        anchorTicks = 0;
                    }
                }
                getLookControl().setLookAt(target, 30F, 30F);
                if (--repath <= 0) {
                    repath = 4 + getRandom().nextInt(6);
                    getNavigation().moveTo(target, 1.0);
                    if (doorWait <= 0) lookForDoor(target, stuck);
                }
            }
            if (cooldown <= 0 && canHit) {
                dropDoor(20);
                startAttack(target);
            }
        }
    }

    /** Sans proie, il lui arrive de franchir une porte restée ouverte pour aller voir de l'autre côté. */
    private class WanderDoorGoal extends Goal {
        WanderDoorGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (wanderWait > 0 || attackLeft > 0 || doorPos != null || getTarget() != null || !onGround()) return false;
            if (Mobs.get(ID, "portes") == 0) return false;
            // Qu'il en trouve une ou non, il n'y repense pas avant 5 à 10 secondes.
            wanderWait = 100 + getRandom().nextInt(100);
            return findOpenDoor();
        }

        @Override
        public boolean canContinueToUse() {
            return inDoor() || (doorPos != null && getTarget() == null);
        }

        @Override
        public void stop() {
            getNavigation().stop();
            dropDoor(0);
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            if (attackLeft > 0) return;
            approachDoor(null, walkFactor);
        }
    }

    // ---- mort ----

    /** S'il meurt en tenant un joueur, celui-ci est simplement lâché. */
    @Override
    public void die(DamageSource source) {
        release(false);
        // Mort sous une porte : il retombe là où il est.
        if (inDoor()) {
            noPhysics = false;
            setNoGravity(false);
        }
        super.die(source);
    }

    /** La mort est animée (il s'effondre sur le flanc) : le corps reste plus longtemps que chez les autres monstres. */
    @Override
    protected void tickDeath() {
        // Puis le cadavre reste au sol le temps réglé (Systèmes › Mob › Butin et cadavre), pour le dépeçage.
        Corps.tickDeath(this, DEATH_TICKS);
    }

    // ---- divers ----

    /** Ses bras et son corps couché dépassent de sa boîte de collision : on le dessine dès qu'un bout est à l'écran. */
    @Override
    public AABB getBoundingBoxForCulling() {
        // Sous une porte, son bras tendu va encore plus loin.
        double side = inDoor() ? 4.5 : 2.6;
        return getBoundingBox().inflate(side, 0.6, side);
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
