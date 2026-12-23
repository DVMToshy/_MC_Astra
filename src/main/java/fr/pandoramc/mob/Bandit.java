package fr.pandoramc.mob;

import java.util.EnumSet;
import java.util.List;

import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.station.MerchantSkins;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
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
 * Bandit : un humain hostile, posé à un endroit précis comme un PNJ (Maj + clic droit par un admin : son menu).
 * Chacun a son équipement, sa zone de déplacement autour de sa place, sa réapparition et les factions qu'il
 * épargne ; ses réglages de combat (vie, précision…) sont ceux du système Mob.
 * Bandit : un humain hostile, dessiné avec le modèle du joueur. Son skin vient d'une des apparences faites
 * avec le créateur de personnage (Systèmes › Mob › Bandit), avec la tenue choisie, et il porte une arme tirée
 * au hasard dans la liste : une arme à feu TaCZ (il la tient, vise et tire comme un joueur, recharge quand
 * le chargeur est vide) ou une arme blanche / ses poings (il fonce et frappe).
 */
public class Bandit extends Monster implements Mobs.Custom, Morts.Cadavre {
    private static final net.minecraft.network.syncher.EntityDataAccessor<org.joml.Quaternionf> MORT =
            SynchedEntityData.defineId(Bandit.class, net.minecraft.network.syncher.EntityDataSerializers.QUATERNION);
    private final Morts.Suivi mort = new Morts.Suivi();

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
    /** Arme à feu rangée hors combat (il ne vise plus en se promenant) ; ressortie dès qu'il chasse. */
    private ItemStack holster = ItemStack.EMPTY;
    private int calm = 0;

    // Réglages propres à ce bandit (menu admin).
    private @Nullable BlockPos home = null;
    private int radius = 8;
    private boolean respawn = true;
    private int respawnDelay = 60;
    /** Les monstres l'attaquent, et lui attaque les monstres hostiles qu'il voit. */
    private boolean mobsAttack = true;
    private final Set<String> spared = new LinkedHashSet<>();
    /** Ses réglages de combat et de comportement (sans initialiseur : lus pendant le constructeur de Mob). */
    private Map<String, Integer> stats;
    /** Son butin à lui (null = celui de base des bandits). */
    private @Nullable Butin.Entry loot;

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
        if (brain == null) {
            brain = new Cerveau(this, ID, () -> walkFactor);
            brain.spare = this::spares;
            brain.stat = this::stat;
        }
        return brain;
    }

    @Override
    protected void registerGoals() {
        brain().install(goalSelector, targetSelector, new HuntGoal());
        goalSelector.addGoal(5, new HomeGoal());
        // « Attaqué par les mobs » : il prend aussi pour cible les monstres hostiles proches (pas les autres bandits).
        targetSelector.addGoal(3, new net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<>(this,
                net.minecraft.world.entity.Mob.class, 10, true, false, e -> mobsAttack && hostileMob(e)) {
            @Override
            public boolean canUse() {
                return mobsAttack && super.canUse();
            }
        });
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MORT, new org.joml.Quaternionf(0, 0, 0, 0));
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
        setWeapon(weapon);
    }

    /** Son arme : en main, ou rangée (arme à feu hors combat). */
    public ItemStack weapon() {
        return getMainHandItem().isEmpty() ? holster : getMainHandItem();
    }

    /** Lui donne une arme (vide = à mains nues). Une arme à feu est rangée jusqu'au prochain combat. */
    public void setWeapon(ItemStack weapon) {
        weapon = weapon.copy();
        boolean gun = !weapon.isEmpty() && Tacz.loaded() && TaczGuns.isGun(weapon);
        if (gun) TaczGuns.refill(weapon);
        if (gun && getTarget() == null) {
            holster = weapon;
            setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        } else {
            holster = ItemStack.EMPTY;
            setItemSlot(EquipmentSlot.MAINHAND, weapon);
        }
        setDropChance(EquipmentSlot.MAINHAND, 0F);
        drawn = false;
        reloadLeft = 0;
    }

    /** Met une apparence de la liste (skin + tenue), ou un skin envoyé par le créateur. */
    public void setLook(String skin, boolean slim) {
        entityData.set(SKIN, skin);
        entityData.set(SLIM, slim);
    }

    public void setOutfit(int i, ItemStack piece) {
        setItemSlot(Bandits.OUTFIT[i], piece.copyWithCount(Math.min(1, piece.getCount())));
        setDropChance(Bandits.OUTFIT[i], 0F);
    }

    public void lookFromList(int index) {
        applyLook(index);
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
        setHome(blockPosition());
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
        if (!holster.isEmpty()) tag.put("Arme", holster.save(registryAccess()));
        if (home != null) tag.putLong("Maison", home.asLong());
        tag.putInt("Rayon", radius);
        tag.putBoolean("Reapparait", respawn);
        tag.putInt("Delai", respawnDelay);
        tag.putBoolean("AttaqueMobs", mobsAttack);
        ListTag list = new ListTag();
        for (String key : spared) list.add(StringTag.valueOf(key));
        tag.put("Epargne", list);
        if (stats != null && !stats.isEmpty()) {
            CompoundTag st = new CompoundTag();
            stats.forEach(st::putInt);
            tag.put("Reglages", st);
        }
        if (loot != null) tag.putString("Butin", Butin.entryJson(loot));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(SKIN, tag.getString("Skin"));
        entityData.set(SLIM, tag.getBoolean("Fins"));
        holster = tag.contains("Arme") ? ItemStack.parseOptional(registryAccess(), tag.getCompound("Arme")) : ItemStack.EMPTY;
        if (tag.contains("Maison")) home = BlockPos.of(tag.getLong("Maison"));
        if (tag.contains("Rayon")) radius = tag.getInt("Rayon");
        if (tag.contains("Reapparait")) respawn = tag.getBoolean("Reapparait");
        if (tag.contains("Delai")) respawnDelay = tag.getInt("Delai");
        // Absent (bandits posés avant que l'option soit cochée de base) = attaqué par les mobs.
        mobsAttack = !tag.contains("AttaqueMobs") || tag.getBoolean("AttaqueMobs");
        spared.clear();
        ListTag list = tag.getList("Epargne", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) spared.add(list.getString(i));
        stats().clear();
        CompoundTag st = tag.getCompound("Reglages");
        for (String key : st.getAllKeys()) stats().put(key, st.getInt(key));
        loot = tag.contains("Butin") ? Butin.parseEntry(tag.getString("Butin")) : null;
        if (!level().isClientSide) applyStats();
        applyZone();
    }

    // ---- place, zone, réapparition, factions épargnées ----

    public @Nullable BlockPos home() {
        return home;
    }

    public void setHome(BlockPos pos) {
        home = pos.immutable();
        applyZone();
    }

    public int radius() {
        return radius;
    }

    public void setRadius(int r) {
        radius = Mth.clamp(r, 0, 128);
        applyZone();
    }

    public boolean respawns() {
        return respawn;
    }

    public void setRespawn(boolean on) {
        respawn = on;
    }

    public int respawnDelay() {
        return respawnDelay;
    }

    public void setRespawnDelay(int s) {
        respawnDelay = Mth.clamp(s, 1, 86400);
    }

    public boolean attackedByMobs() {
        return mobsAttack;
    }

    public void setAttackedByMobs(boolean on) {
        mobsAttack = on;
        if (!on && getTarget() != null && hostileMob(getTarget())) setTarget(null);
    }

    /** Un monstre hostile (zombie, squelette, monstre du mod…), sauf un autre bandit. */
    private static boolean hostileMob(@Nullable LivingEntity e) {
        if (e == null || !e.isAlive() || e instanceof Bandit) return false;
        if (!(e instanceof net.minecraft.world.entity.monster.Enemy)) return false;
        return !(e instanceof net.minecraft.world.entity.NeutralMob n) || n.isAngry();
    }

    public Set<String> spared() {
        return spared;
    }

    /** Il ne se promène pas plus loin que son rayon autour de sa place (0 = il reste à sa place). */
    private void applyZone() {
        if (home != null) restrictTo(home, radius);
    }

    /** Épargné : un joueur membre ou un PNJ d'une des factions choisies (et jamais un autre bandit). */
    public boolean spares(@Nullable LivingEntity e) {
        if (e == null) return false;
        if (e instanceof Bandit) return true;
        if (spared.isEmpty() || !(level() instanceof ServerLevel server)) return false;
        if (e instanceof fr.pandoramc.station.MerchantNpc npc) return spared.contains(npc.config().base);
        if (e instanceof Player p) {
            for (String key : spared) {
                if (fr.pandoramc.generateur.Comptes.isMemberOf(server.getServer(), p.getStringUUID(), key)) return true;
            }
        }
        return false;
    }

    /** Maj + clic droit par un administrateur : le menu de ce bandit. */
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || !isAlive()) return super.mobInteract(player, hand);
        if (player instanceof ServerPlayer sp) {
            if (!fr.pandoramc.content.ItemEditsNetwork.canEdit(sp)) return super.mobInteract(player, hand);
            BanditAdmin.open(sp, this);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide && isDeadOrDying()) mort.mort(this, source);
        if (!level().isClientSide && level() instanceof ServerLevel server) {
            if (respawn) {
                BanditRespawns.schedule(server, this);
                fr.pandoramc.station.NpcDirectory.seen(this, "bandit", "", true);
            } else {
                fr.pandoramc.station.NpcDirectory.forget(this);
            }
        }
    }

    @Override
    protected void tickDeath() {
        super.tickDeath();
        if (!level().isClientSide && !isRemoved()) mort.tick(this);
    }

    // ---- pose de mort (voir Morts) ----

    @Override
    public org.joml.Quaternionf poseMort() {
        return entityData.get(MORT);
    }

    @Override
    public void poseMort(org.joml.Quaternionf pose) {
        entityData.set(MORT, pose);
    }

    /** Mort, il est couché : boîte basse, un peu élargie pour le viser. */
    @Override
    protected net.minecraft.world.entity.EntityDimensions getDefaultDimensions(net.minecraft.world.entity.Pose pose) {
        return pose == net.minecraft.world.entity.Pose.DYING
                ? net.minecraft.world.entity.EntityDimensions.scalable(0.6F, 0.5F) : super.getDefaultDimensions(pose);
    }

    @Override
    public float getPickRadius() {
        return isDeadOrDying() ? 0.35F : super.getPickRadius();
    }

    @Override
    public net.minecraft.world.phys.AABB getBoundingBoxForCulling() {
        return isDeadOrDying() ? getBoundingBox().inflate(1.5) : super.getBoundingBoxForCulling();
    }

    // ---- ses réglages de combat (menu du bandit) ----

    private Map<String, Integer> stats() {
        if (stats == null) stats = new LinkedHashMap<>();
        return stats;
    }

    /** Valeur d'un réglage : la sienne, sinon celle de base des bandits. */
    public int stat(String key) {
        Integer v = stats().get(key);
        return v != null ? v : Mobs.get(ID, key);
    }

    /** Change un réglage (borné à ses limites). */
    public void setStat(String key, int value) {
        Mobs.Def def = Mobs.def(ID);
        Mobs.Stat s = def == null ? null : def.stat(key);
        if (s == null) return;
        stats().put(key, Mth.clamp(value, s.min(), s.max()));
        applyStats();
    }

    /** Tous ses réglages reviennent aux valeurs de base. */
    public void resetStats() {
        stats().clear();
        applyStats();
    }

    public @Nullable Butin.Entry loot() {
        return loot;
    }

    public void setLoot(@Nullable Butin.Entry entry) {
        loot = entry;
    }

    // ---- réglages du système Mob ----

    @Override
    public void applyStats() {
        double runSpeed = stat("course") / 10.0;
        double walkSpeed = Math.min(runSpeed, stat("marche") / 10.0);
        float ratio = getMaxHealth() > 0F ? getHealth() / getMaxHealth() : 1F;
        setBase(Attributes.MAX_HEALTH, stat("vie"));
        setBase(Attributes.ARMOR, stat("armure"));
        setBase(Attributes.KNOCKBACK_RESISTANCE, stat("recul") / 100.0);
        setBase(Attributes.ATTACK_DAMAGE, stat("poing"));
        setBase(Attributes.MOVEMENT_SPEED, Math.sqrt(runSpeed / SPEED_K));
        walkFactor = Math.sqrt(walkSpeed / runSpeed);
        if (!isDeadOrDying()) setHealth(Math.max(1F, ratio * getMaxHealth()));
        if (!level().isClientSide) {
            goalSelector.removeAllGoals(goal -> true);
            targetSelector.removeAllGoals(goal -> true);
            registerGoals();
            setBase(Attributes.FOLLOW_RANGE, Math.max(brain().range(), stat("portee") + 8));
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
        if (home == null) setHome(blockPosition());
        if (tickCount % 100 == 1) fr.pandoramc.station.NpcDirectory.seen(this, "bandit", "", false);
        // Arme à feu : sortie en combat, rangée après 3 s de calme (il ne vise pas en se promenant).
        boolean fighting = getTarget() != null && isAggressive();
        if (fighting) {
            calm = 0;
            if (getMainHandItem().isEmpty() && !holster.isEmpty()) {
                setItemSlot(EquipmentSlot.MAINHAND, holster);
                holster = ItemStack.EMPTY;
                drawn = false;
            }
        } else if (hasGun() && ++calm > 60 && reloadLeft <= 0) {
            TaczGuns.aim(this, false);
            holster = getMainHandItem();
            setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            drawn = false;
        }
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
        float spread = (100 - stat("precision")) * 0.08F;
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
        if (burstLeft <= 0) burstLeft = Math.max(1, stat("rafale"));
        float[] angle = aimAt(target);
        switch (TaczGuns.shoot(this, angle[0], angle[1])) {
            case OK -> {
                if (--burstLeft <= 0) pause = stat("pause") * 2;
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
            Bandit shooter = (Bandit) event.getSource().getEntity();
            event.setAmount(event.getAmount() * shooter.stat("degats_balles") / 100F);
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
                cooldown = Math.max(6, stat("cadence") * 2);
                swing(InteractionHand.MAIN_HAND);
                doHurtTarget(target);
            }
        }

        private void gunTick(LivingEntity target) {
            double dist = distanceTo(target);
            boolean sees = getSensing().hasLineOfSight(target);
            int range = stat("portee");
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
                aimFor = stat("reaction") * 2;   // temps de réaction avant le premier tir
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

    /** Sans proie, il revient dans sa zone s'il en est sorti (poursuite, fuite…). */
    private class HomeGoal extends Goal {
        HomeGoal() {
            setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        private boolean away() {
            return home != null && getTarget() == null
                    && home.distToCenterSqr(position()) > (radius + 2.0) * (radius + 2.0) + 1.0;
        }

        @Override
        public boolean canUse() {
            return away();
        }

        @Override
        public boolean canContinueToUse() {
            return away() && !getNavigation().isDone();
        }

        @Override
        public void start() {
            if (home != null) getNavigation().moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, walkFactor);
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
