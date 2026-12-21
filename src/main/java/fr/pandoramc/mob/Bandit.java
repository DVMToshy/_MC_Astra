package fr.pandoramc.mob;

import java.util.EnumSet;
import java.util.List;

import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.station.MerchantSkins;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Bandit : un humain hostile, dessiné avec le modèle du joueur. Son skin vient d'une des apparences faites
 * avec le créateur de personnage (Systèmes › Mob › Bandit), avec la tenue choisie, et il porte une arme tirée
 * au hasard dans la liste : une arme à feu TaCZ (il la tient, vise et tire comme un joueur, recharge quand
 * le chargeur est vide) ou une arme blanche / ses poings (il fonce et frappe).
 */
public class Bandit extends Monster implements Mobs.Custom {
    public static final String ID = "bandit";
    /** Un mob qui marche au sol avance de 43,17 × (attribut de vitesse)² blocs par seconde. */
    private static final double SPEED_K = 43.17;

    private static final EntityDataAccessor<String> SKIN = SynchedEntityData.defineId(Bandit.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> SLIM = SynchedEntityData.defineId(Bandit.class, EntityDataSerializers.BOOLEAN);

    /** Vitesse de marche par rapport à la course. */
    private double walkFactor = 0.7;
    // Côté serveur : combat.
    private boolean drawn = false;
    private int cooldown = 0, reloadLeft = 0, burstLeft = 0, pause = 0, aimFor = 0, strafeFor = 0;
    private boolean strafeLeft = false;

    /** Aperçu du menu Mob : l'arme montrée dans sa main (choisie dans la liste). */
    public static ItemStack previewWeapon = ItemStack.EMPTY;
    private float previewDone = 0F;

    public Bandit(EntityType<? extends Bandit> type, Level level) {
        super(type, level);
        xpReward = 8;
        if (!level.isClientSide) applyStats();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.ATTACK_DAMAGE, 3.0)
                .add(Attributes.ARMOR, 2.0)
                .add(Attributes.MOVEMENT_SPEED, 0.34)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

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
        builder.define(SKIN, "");
        builder.define(SLIM, false);
    }

    // ---- apparence ----

    /** Source du skin (comme pour les PNJ : « custom:… », « default:… »). */
    public String skinSource() {
        String s = entityData.get(SKIN);
        return s.isEmpty() ? "default:steve" : s;
    }

    public boolean slimArms() {
        return entityData.get(SLIM);
    }

    /** Met l'apparence n° {@code index} de la liste (skin + tenue) ; sans liste, un skin de base au hasard. */
    private void applyLook(int index) {
        List<Bandits.Look> looks = Bandits.looks();
        if (looks.isEmpty()) {
            entityData.set(SKIN, MerchantSkins.preset(random.nextInt(MerchantSkins.PRESETS.length)));
            entityData.set(SLIM, false);
            for (EquipmentSlot slot : Bandits.OUTFIT) setItemSlot(slot, ItemStack.EMPTY);
            return;
        }
        Bandits.Look look = looks.get(Math.floorMod(index, looks.size()));
        entityData.set(SKIN, look.skin());
        entityData.set(SLIM, look.slim());
        for (int i = 0; i < Bandits.OUTFIT.length; i++) {
            setItemSlot(Bandits.OUTFIT[i], look.piece(i).copy());
            setDropChance(Bandits.OUTFIT[i], 0F);
        }
    }

    /** Prend une arme au hasard dans la liste (rien = à mains nues). */
    private void applyWeapon() {
        List<ItemStack> weapons = Bandits.weapons();
        ItemStack weapon = weapons.isEmpty() ? ItemStack.EMPTY : weapons.get(random.nextInt(weapons.size())).copy();
        if (!weapon.isEmpty() && Tacz.loaded() && TaczGuns.isGun(weapon)) TaczGuns.refill(weapon);
        setItemSlot(EquipmentSlot.MAINHAND, weapon);
        setDropChance(EquipmentSlot.MAINHAND, 0F);
        drawn = false;
        reloadLeft = 0;
    }

    /** Nouvelle apparence et nouvelle arme, au hasard. */
    public void equipRandom() {
        applyLook(random.nextInt(Math.max(1, Bandits.looks().size())));
        applyWeapon();
    }

    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                  MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData) {
        SpawnGroupData data = super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
        setLeftHanded(false);
        equipRandom();
        return data;
    }

    /** Menu Mob « Faire apparaître » : l'apparence montrée dans l'aperçu. */
    @Override
    public void setVariant(int variant) {
        if (!Bandits.looks().isEmpty()) applyLook(variant);
    }

    @Override
    public void preview(String anim, float ticks, int variant) {
        List<Bandits.Look> looks = Bandits.looks();
        if (looks.isEmpty()) {
            entityData.set(SKIN, "default:steve");
            entityData.set(SLIM, false);
            for (EquipmentSlot slot : Bandits.OUTFIT) setItemSlot(slot, ItemStack.EMPTY);
        } else {
            Bandits.Look look = looks.get(Math.floorMod(variant, looks.size()));
            entityData.set(SKIN, look.skin());
            entityData.set(SLIM, look.slim());
            for (int i = 0; i < Bandits.OUTFIT.length; i++) {
                if (!ItemStack.matches(getItemBySlot(Bandits.OUTFIT[i]), look.piece(i))) setItemSlot(Bandits.OUTFIT[i], look.piece(i).copy());
            }
        }
        if (!ItemStack.matches(getMainHandItem(), previewWeapon)) setItemSlot(EquipmentSlot.MAINHAND, previewWeapon.copy());
        // Marche / course : on fait avancer le balancement des jambes d'un pas par tick écoulé.
        float speed = anim.equals("course") ? 1.0F : anim.equals("marche") ? 0.45F : 0F;
        if (ticks < previewDone) previewDone = ticks;
        while (previewDone + 1F <= ticks) {
            walkAnimation.update(speed, 0.4F);
            previewDone += 1F;
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("Skin", entityData.get(SKIN));
        tag.putBoolean("Fins", slimArms());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(SKIN, tag.getString("Skin"));
        entityData.set(SLIM, tag.getBoolean("Fins"));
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
        setBase(Attributes.ATTACK_DAMAGE, Mobs.get(ID, "poing"));
        setBase(Attributes.MOVEMENT_SPEED, Math.sqrt(runSpeed / SPEED_K));
        walkFactor = Math.sqrt(walkSpeed / runSpeed);
        if (!isDeadOrDying()) setHealth(Math.max(1F, ratio * getMaxHealth()));
        if (!level().isClientSide) {
            goalSelector.removeAllGoals(goal -> true);
            targetSelector.removeAllGoals(goal -> true);
            registerGoals();
            setBase(Attributes.FOLLOW_RANGE, Math.max(brain().range(), Mobs.get(ID, "portee") + 8));
        }
    }

    private void setBase(Holder<Attribute> attribute, double value) {
        AttributeInstance instance = getAttribute(attribute);
        if (instance != null && instance.getBaseValue() != value) instance.setBaseValue(value);
    }

    // ---- combat ----

    /** Tient-il une arme à feu TaCZ ? */
    public boolean hasGun() {
        return Tacz.loaded() && TaczGuns.isGun(getMainHandItem());
    }

    @Override
    public void aiStep() {
        super.aiStep();
        updateSwingTime();
        if (level().isClientSide || !isAlive()) return;
        if (cooldown > 0) cooldown--;
        if (pause > 0) pause--;
        if (reloadLeft > 0 && --reloadLeft == 0 && hasGun()) {
            TaczGuns.refill(getMainHandItem());
            burstLeft = 0;
            playSound(SoundEvents.LEVER_CLICK, 0.6F, 1.4F);
        }
    }

    /** Vise le centre du torse de la cible, avec une erreur qui dépend de sa précision. */
    private float[] aimAt(LivingEntity target) {
        Vec3 from = getEyePosition();
        double dx = target.getX() - from.x, dz = target.getZ() - from.z;
        double dy = target.getY() + target.getBbHeight() * 0.6 - from.y;
        double flat = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90F;
        float pitch = (float) -(Mth.atan2(dy, flat) * (180.0 / Math.PI));
        float spread = (100 - Mobs.get(ID, "precision")) * 0.08F;
        yaw += (float) random.nextGaussian() * spread;
        pitch += (float) random.nextGaussian() * spread * 0.7F;
        return new float[]{pitch, yaw};
    }

    private void fire(LivingEntity target) {
        ItemStack gun = getMainHandItem();
        if (!drawn) {
            TaczGuns.draw(this);
            drawn = true;
            return;
        }
        if (reloadLeft > 0) return;
        if (TaczGuns.ammo(gun) <= 0) {
            startReload(gun);
            return;
        }
        if (pause > 0 || aimFor > 0) return;
        if (burstLeft <= 0) burstLeft = Math.max(1, Mobs.get(ID, "rafale"));
        float[] angle = aimAt(target);
        switch (TaczGuns.shoot(this, angle[0], angle[1])) {
            case OK -> {
                if (--burstLeft <= 0) pause = Mobs.get(ID, "pause") * 2;
            }
            case EMPTY -> startReload(gun);
            case BOLT -> TaczGuns.bolt(this);
            case NOT_DRAWN -> drawn = false;
            default -> {}
        }
    }

    private void startReload(ItemStack gun) {
        reloadLeft = Math.max(10, TaczGuns.reloadTicks(gun));
        TaczGuns.aim(this, false);
        playSound(SoundEvents.LEVER_CLICK, 0.6F, 0.8F);
    }

    /** Une balle d'un bandit : dégâts réglés en % ; les bandits ne se blessent pas entre eux. */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getSource().getEntity() instanceof Bandit)) return;
        if (event.getEntity() instanceof Bandit) {
            event.setCanceled(true);
            return;
        }
        Entity direct = event.getSource().getDirectEntity();
        if (direct != null && !(direct instanceof Bandit)) {
            event.setAmount(event.getAmount() * Mobs.get(ID, "degats_balles") / 100F);
        }
    }

    /**
     * Poursuite. Avec une arme à feu : il approche jusqu'à sa distance de tir, s'arrête, met en joue puis
     * tire par rafales en se décalant sur le côté ; il recule si on vient au contact. Sinon : il fonce et frappe.
     */
    private class HuntGoal extends Goal {
        private int repath = 0;
        private boolean sawTarget = false;

        HuntGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return brain().validTarget(getTarget());
        }

        @Override
        public boolean canContinueToUse() {
            return brain().validTarget(getTarget());
        }

        @Override
        public void start() {
            setAggressive(true);
            repath = 0;
            sawTarget = false;
        }

        @Override
        public void stop() {
            setAggressive(false);
            getNavigation().stop();
            getMoveControl().strafe(0F, 0F);
            if (hasGun()) TaczGuns.aim(Bandit.this, false);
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
            if (hasGun()) gunTick(target);
            else meleeTick(target);
        }

        private void chase(LivingEntity target, double speed) {
            if (--repath <= 0) {
                repath = 4 + getRandom().nextInt(6);
                getNavigation().moveTo(target, speed);
            }
        }

        private void meleeTick(LivingEntity target) {
            chase(target, 1.0);
            if (cooldown <= 0 && isWithinMeleeAttackRange(target) && getSensing().hasLineOfSight(target)) {
                cooldown = Math.max(6, Mobs.get(ID, "cadence") * 2);
                swing(InteractionHand.MAIN_HAND);
                doHurtTarget(target);
            }
        }

        private void gunTick(LivingEntity target) {
            double dist = distanceTo(target);
            boolean sees = getSensing().hasLineOfSight(target);
            int range = Mobs.get(ID, "portee");
            if (!sees || dist > range) {
                // Trop loin ou caché : il avance, arme baissée.
                sawTarget = false;
                TaczGuns.aim(Bandit.this, false);
                getMoveControl().strafe(0F, 0F);
                chase(target, 1.0);
                return;
            }
            if (!sawTarget) {
                sawTarget = true;
                aimFor = Mobs.get(ID, "reaction") * 2;   // temps de réaction avant le premier tir
            }
            if (aimFor > 0) aimFor--;
            getNavigation().stop();
            if (reloadLeft <= 0) TaczGuns.aim(Bandit.this, true);
            // Il se décale sur le côté de temps en temps, et recule si on est trop près.
            if (--strafeFor <= 0) {
                strafeFor = 20 + getRandom().nextInt(40);
                strafeLeft = getRandom().nextBoolean();
            }
            float back = dist < 4.0 ? -0.6F : dist > range * 0.8 ? 0.3F : 0F;
            getMoveControl().strafe(back * (float) walkFactor, (strafeLeft ? 0.4F : -0.4F) * (float) walkFactor);
            setYRot(yHeadRot);
            yBodyRot = yHeadRot;
            fire(target);
        }
    }

    // ---- divers ----

    /** Posé par un admin (œuf ou menu Mob) : il ne disparaît pas quand les joueurs s'éloignent. */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.PLAYER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.PLAYER_DEATH;
    }
}
