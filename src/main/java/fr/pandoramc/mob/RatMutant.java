package fr.pandoramc.mob;

import java.util.EnumSet;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Rat mutant : gros comme un chien, il mord et griffe, et ses morsures infectent. Seul, il chasse comme les autres
 * prédateurs ; à plusieurs, ils se jettent ensemble sur le joueur et l'engloutissent ({@link Maree}).
 */
public class RatMutant extends Fauve {
    public static final String ID = "rat_mutant";
    public static final String[] COLORS = {"mutant"};
    private static final Geste[] GESTES = {new Geste("renifle", 80)};
    private static final Attaque[] ATTAQUES = {new Attaque("morsure", 24, 9, "morsure"), new Attaque("griffe", 27, 12, "griffe")};

    /** Étape de la marée, place et nombre de places : {@code étape | place << 4 | places << 12}. */
    private static final EntityDataAccessor<Integer> MAREE = SynchedEntityData.defineId(RatMutant.class, EntityDataSerializers.INT);
    /** Joueur englouti, ou -1. */
    private static final EntityDataAccessor<Integer> PROIE = SynchedEntityData.defineId(RatMutant.class, EntityDataSerializers.INT);
    /** Effort du joueur pour se dégager, de 0 à 100 (sur le premier rat de la marée). */
    private static final EntityDataAccessor<Integer> EFFORT = SynchedEntityData.defineId(RatMutant.class, EntityDataSerializers.INT);

    /** Vers où pointent les pieds du joueur couché, en degrés. */
    private static final EntityDataAccessor<Float> AXE = SynchedEntityData.defineId(RatMutant.class, EntityDataSerializers.FLOAT);

    private @Nullable Maree maree;
    private boolean dechire, dechireGriffe;
    /** Ticks pendant lesquels il s'écarte, et ce qu'il fuit. */
    private int ecart;
    private @Nullable Vec3 danger;
    /** Rats que l'œuf « nuée » pose avec lui. */
    private int nuee;

    // Côté client.
    /** Son passage sur le corps du joueur, de 0 à 1, et d'une place à une autre quand leur nombre change. */
    public float prise, priseO, passage = 1F, passageO = 1F;
    /** Le dernier joueur englouti, sa place autour de lui et celle d'avant. */
    public int proieVue = -1, placeVue, placesVues = 1, placeAvant, placesAvant = 1;

    public RatMutant(EntityType<? extends RatMutant> type, Level level) {
        super(type, level);
        xpReward = 5;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MAREE, 0);
        builder.define(PROIE, -1);
        builder.define(EFFORT, 0);
        builder.define(AXE, 0F);
    }

    @Override
    protected boolean mutant() {
        return true;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String[] colors() {
        return COLORS;
    }

    @Override
    public Geste[] gestes() {
        return GESTES;
    }

    @Override
    protected Attaque[] attaques() {
        return ATTAQUES;
    }

    @Override
    protected Attaque choisirAttaque() {
        return ATTAQUES[random.nextInt(ATTAQUES.length)];
    }

    @Override
    protected double portee() {
        return 0.6;
    }

    @Override
    protected int gesteMenace() {
        return 0;
    }

    @Override
    protected int menaceTicks() {
        return 14;
    }

    @Override
    protected void crier() {
        son(SoundEvents.CAT_HISS, 1F);
    }

    @Override
    protected void crierAttaque() {
        son(SoundEvents.RABBIT_ATTACK, 0.9F);
    }

    @Override
    public float walkCycle() {
        return 0.39F;
    }

    @Override
    public float runCycle() {
        return 1.1F;
    }

    @Override
    public float grandeur() {
        return 1.4F;
    }

    @Override
    public boolean griffe() {
        return dechire ? dechireGriffe : super.griffe();
    }

    // ---- marée ----

    @Nullable Maree maree() {
        return maree;
    }

    /** Peut-il rejoindre une marée ? */
    boolean libre() {
        return maree == null && ecart == 0 && isAlive() && !isNoAi() && !isLeashed() && !isPassenger() && !isInWater();
    }

    void rejoindre(Maree m, int place, int places) {
        maree = m;
        entityData.set(MAREE, entityData.get(MAREE) & 15 | place << 4 | places << 12);
    }

    void axe(float axe) {
        entityData.set(AXE, axe);
    }

    public float axe() {
        return entityData.get(AXE);
    }

    void etape(int phase, int proie) {
        entityData.set(PROIE, proie);
        entityData.set(MAREE, entityData.get(MAREE) & ~15 | phase);
        entityData.set(EFFORT, 0);
        getNavigation().stop();
    }

    void quitter(Maree m) {
        if (maree != m) return;
        maree = null;
        entityData.set(MAREE, 0);
        entityData.set(PROIE, -1);
        entityData.set(EFFORT, 0);
    }

    void effort(float effort) {
        entityData.set(EFFORT, Math.round(effort));
    }

    /** Étape de la marée où il se trouve, des deux côtés. */
    public int etapeMaree() {
        return entityData.get(MAREE) & 15;
    }

    public int place() {
        return entityData.get(MAREE) >> 4 & 255;
    }

    public int places() {
        return Math.max(1, entityData.get(MAREE) >> 12);
    }

    /** Numéro du joueur qu'il recouvre, ou -1. */
    public int proie() {
        return entityData.get(PROIE);
    }

    public float effort() {
        return entityData.get(EFFORT) / 100F;
    }

    /** Il garde sa place autour du joueur couché, plus près si un mur le gêne. */
    void entourer(ServerPlayer p, int places, float axe) {
        getNavigation().stop();
        Maree.Place place = Maree.place(place(), places, axe);
        Vec3 corps = p.position().add(place.corps()), but = p.position();
        for (double r = place.rayon(); r > 0; r -= 0.25) {
            Vec3 la = corps.add(Math.cos(place.angle()) * r, 0, Math.sin(place.angle()) * r);
            if (!level().noCollision(this, getBoundingBox().move(la.subtract(position())).deflate(0.12).move(0, 0.12, 0))) continue;
            but = la;
            break;
        }
        // Les derniers finissent de courir jusqu'à leur place.
        Vec3 pas = but.subtract(position());
        Vec3 la = pas.lengthSqr() > 0.42 * 0.42 ? position().add(pas.normalize().scale(0.42)) : but;
        setPos(la.x, la.y, la.z);
        setDeltaMovement(Vec3.ZERO);
        fallDistance = 0F;
        faireFace(p);
    }

    /** Une griffure ou une morsure donnée dans la marée. */
    void dechirer(ServerPlayer p, float degats, boolean griffe) {
        dechire = true;
        dechireGriffe = griffe;
        p.invulnerableTime = 0;
        setBase(Attributes.ATTACK_DAMAGE, degats);
        if (doHurtTarget(p) && !griffe) Contagion.transmettre(this, id(), getVariant(), p);
        dechire = false;
        son(griffe ? SoundEvents.PLAYER_ATTACK_WEAK : SoundEvents.FOX_BITE, 0.8F);
    }

    /** Est-il en train de blesser quelqu'un depuis la marée ? Les coups viennent alors de partout sur le corps. */
    public boolean dechire() {
        return dechire;
    }

    /** La marée est rompue : il s'écarte un moment ; {@code projete} : le joueur l'a envoyé rouler. */
    void ecarter(Vec3 de, int duree, boolean projete) {
        ecart = duree + random.nextInt(30);
        danger = de;
        setTarget(null);
        if (!projete) return;
        Vec3 v = position().subtract(de).multiply(1, 0, 1);
        v = v.lengthSqr() < 1.0E-4 ? Vec3.directionFromRotation(0, random.nextFloat() * 360F) : v.normalize();
        setDeltaMovement(v.x * 0.55, 0.16, v.z * 0.55);
        hasImpulse = true;
    }

    /** Dans le tas, ils se touchent sans se repousser, et sans faire glisser le joueur (des deux côtés). */
    @Override
    public boolean isPushable() {
        return etapeMaree() == Maree.RIEN && super.isPushable();
    }

    @Override
    protected void pushEntities() {
        if (etapeMaree() == Maree.RIEN && isAlive()) super.pushEntities();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // Contre un mur, ils peuvent se retrouver un instant dans un bloc.
        if (maree != null && source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)) return false;
        Maree m = maree;
        boolean touche = super.hurt(source, amount);
        if (touche && m != null && source.getEntity() instanceof LivingEntity) m.aider(amount);
        return touche;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (nuee > 0) amenerNuee((ServerLevel) level());
        if (ecart > 0) ecart--;
        if (maree == null && ecart == 0 && tickCount % 10 == getId() % 10 && getTarget() instanceof ServerPlayer p) Maree.tenter(this, p);
    }

    @Override
    protected void registerGoals() {
        super.registerGoals();
        goalSelector.addGoal(1, new MareeGoal());
    }

    /** Pendant la marée, c'est elle qui le déplace ; juste après, il s'écarte. */
    private class MareeGoal extends Goal {
        MareeGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return maree != null || ecart > 0 && danger != null;
        }

        @Override
        public void start() {
            setAggressive(true);
        }

        @Override
        public void stop() {
            setAggressive(false);
            getNavigation().stop();
        }

        @Override
        public void tick() {
            if (maree != null || danger == null || !getNavigation().isDone() || !onGround()) return;
            Vec3 pos = DefaultRandomPos.getPosAway(RatMutant.this, 12, 5, danger);
            if (pos != null) getNavigation().moveTo(pos.x, pos.y, pos.z, 1.0);
        }
    }

    // ---- nuée posée par l'œuf ----

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        nuee = Math.min(Maree.MAX, tag.getInt("Nuee"));
    }

    private void amenerNuee(ServerLevel level) {
        int n = nuee;
        nuee = 0;
        for (int essais = 60; n > 0 && essais > 0; essais--) {
            double a = random.nextDouble() * Math.PI * 2, d = 1.2 + random.nextDouble() * 3.5;
            RatMutant r = (RatMutant) getType().create(level);
            if (r == null) return;
            r.moveTo(getX() + Math.cos(a) * d, getY(), getZ() + Math.sin(a) * d, random.nextFloat() * 360F, 0F);
            if (!level.noCollision(r) || level.noCollision(r, r.getBoundingBox().move(0, -1.2, 0))) {
                r.discard();
                continue;
            }
            r.finalizeSpawn(level, level.getCurrentDifficultyAt(r.blockPosition()), MobSpawnType.MOB_SUMMONED, null);
            level.addFreshEntity(r);
            n--;
        }
    }

    // ---- côté client ----

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) return;
        int etape = isAlive() ? etapeMaree() : Maree.RIEN;
        priseO = prise;
        passageO = passage;
        passage = Mth.approach(passage, 1F, 0.08F);
        if (proie() >= 0) proieVue = proie();
        // Il ne se jette sur lui qu'une fois arrivé à sa place.
        boolean grimpe = etape == Maree.ENGLOUTIT
                && (prise > 0F || level().getEntity(proieVue) instanceof Entity p && distanceToSqr(p.position().add(Maree.place(place(), places(), axe()).ou())) < 1);
        prise = Mth.approach(prise, grimpe ? 1F : 0F, grimpe ? 0.09F : 0.14F);
        if (etape == Maree.RIEN || placeVue == place() && placesVues == places()) return;
        placeAvant = placeVue;
        placesAvant = placesVues;
        placeVue = place();
        placesVues = places();
        passage = passageO = prise > 0F ? 0F : 1F;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        AABB b = super.getBoundingBoxForCulling();
        return prise > 0F ? b.inflate(1.2, 1.4, 1.2) : b;
    }

    // ---- sons ----

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return isAggressive() ? SoundEvents.RABBIT_ATTACK : random.nextInt(3) == 0 ? SoundEvents.RABBIT_AMBIENT : null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.RABBIT_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.RABBIT_DEATH;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.SILVERFISH_STEP, 0.15F, getVoicePitch());
    }
}
