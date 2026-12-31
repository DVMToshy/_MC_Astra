package fr.pandoramc.armes;

import java.util.HashSet;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Arc.Type;
import fr.pandoramc.coma.Coma;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;

/**
 * Flèche de l'arc à poulies : vraie pesanteur, frein de l'air selon la vitesse, dégâts selon l'élan et l'endroit touché.
 * Elle reste plantée dans le corps et le suit, tombe quand il meurt, et se casse parfois sur la pierre.
 */
public final class Fleche extends AbstractArrow implements IEntityWithComplexSpawn {
    private static final EntityDataAccessor<Byte> TYPE = SynchedEntityData.defineId(Fleche.class, EntityDataSerializers.BYTE);
    /** Corps où elle est plantée (id + 1, 0 : aucun), et où : décalage puis direction, tournés avec lui. */
    private static final EntityDataAccessor<Integer> CORPS = SynchedEntityData.defineId(Fleche.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<org.joml.Vector3f> LIEU = SynchedEntityData.defineId(Fleche.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<org.joml.Vector3f> ANGLE = SynchedEntityData.defineId(Fleche.class, EntityDataSerializers.VECTOR3);

    /** Elle ne vole plus vers une cible : elle retombe. */
    private boolean tombe;
    private int plantee, posee;
    /** Quelqu'un tire sur ce javelot : il l'a en main dans ce nombre de ticks. */
    private int reprise;
    private @Nullable Player repreneur;
    private final Set<Integer> traverses = new HashSet<>();

    public Fleche(EntityType<? extends Fleche> type, Level level) {
        super(type, level);
    }

    Fleche(ServerLevel level, LivingEntity tireur, ItemStack fleche, Type type) {
        super(Arc.FLECHE.get(), tireur, level, fleche, null);
        entityData.set(TYPE, (byte) type.ordinal());
    }

    void lancer(Vec3 v) {
        setDeltaMovement(v);
        orienter(v);
    }

    private void orienter(Vec3 v) {
        setYRot((float) (Mth.atan2(v.x, v.z) * Mth.RAD_TO_DEG));
        setXRot((float) (Mth.atan2(v.y, v.horizontalDistance()) * Mth.RAD_TO_DEG));
        yRotO = getYRot();
        xRotO = getXRot();
    }

    public Type type() {
        return Type.values()[Mth.clamp(entityData.get(TYPE), 0, Type.values().length - 1)];
    }

    /** Le corps où elle est plantée. */
    @Nullable
    public Entity corps() {
        int id = entityData.get(CORPS) - 1;
        return id < 0 ? null : level().getEntity(id);
    }

    public boolean dansUnCorps() {
        return entityData.get(CORPS) > 0;
    }

    public boolean auSol() {
        return inGround;
    }

    /** La direction de la pointe. */
    public Vec3 axe() {
        float y = getYRot() * Mth.DEG_TO_RAD, x = getXRot() * Mth.DEG_TO_RAD;
        return new Vec3(Mth.sin(y) * Mth.cos(x), Mth.sin(x), Mth.cos(y) * Mth.cos(x));
    }

    /** Un javelot planté, que personne n'est en train de reprendre. */
    public boolean aReprendre() {
        return type() == Type.JAVELOT && (inGround || dansUnCorps()) && reprise == 0 && !isRemoved();
    }

    /** Ce joueur tire dessus : son bras se tend d'abord. */
    void reprendre(Player p) {
        repreneur = p;
        reprise = Javelot.TIRER;
    }

    private void arracher() {
        Player p = repreneur;
        repreneur = null;
        if (p == null || p.isRemoved() || !p.isAlive() || p.isSpectator()) return;
        ItemStack s = getPickupItemStackOrigin().copy();
        level().playSound(null, getX(), getY(), getZ(), dansUnCorps() ? Arc.SON_IMPACT.get() : SoundEvents.TRIDENT_HIT_GROUND, getSoundSource(), 0.5F, 1.4F);
        discard();
        if (p.getMainHandItem().isEmpty()) p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, s);
        else if (!p.getInventory().add(s)) p.drop(s, false);
    }

    private static float cap(Entity e, float partiel) {
        return e instanceof LivingEntity l ? Mth.rotLerp(partiel, l.yBodyRotO, l.yBodyRot) : e.getViewYRot(partiel);
    }

    /** Où est la pointe, plantée dans ce corps. */
    public Vec3 lieu(Entity c, float partiel) {
        return c.getPosition(partiel).add(new Vec3(entityData.get(LIEU)).yRot(-cap(c, partiel) * Mth.DEG_TO_RAD));
    }

    public float lacet(Entity c, float partiel) {
        return entityData.get(ANGLE).x - cap(c, partiel);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(TYPE, (byte) 0);
        b.define(CORPS, 0);
        b.define(LIEU, new org.joml.Vector3f());
        b.define(ANGLE, new org.joml.Vector3f());
    }

    // ---------------------------------------------------------------- vol

    @Override
    public void tick() {
        if (reprise > 0 && --reprise == 0) {
            arracher();
            if (isRemoved()) return;
        }
        if (dansUnCorps()) {
            Entity c = corps();
            if (!level().isClientSide && (c == null || !c.isAlive() || c.isRemoved() || c instanceof Player p && Coma.actif(p) || ++plantee > (type() == Type.JAVELOT ? Javelot.v("corps") * 20 : c instanceof Player ? 600 : 6000))) {
                retomber(new Vec3(random.triangle(0, 0.06), 0.05, random.triangle(0, 0.06)));
            } else if (c != null) {
                baseTick();
                setOldPosAndRot();
                setPos(lieu(c, 1));
                setYRot(lacet(c, 1));
                setXRot(entityData.get(ANGLE).y);
                setDeltaMovement(Vec3.ZERO);
                return;
            } else return;
        }
        Vec3 avant = getDeltaMovement();
        super.tick();
        if (isRemoved() || inGround || dansUnCorps() || isInWater() || getDeltaMovement().lengthSqr() < 1.0E-7) return;
        // Minecraft a freiné la flèche à sa façon ; on refait le calcul, sauf si elle vient de rebondir ou de traverser.
        Vec3 v = tombe || avant.dot(getDeltaMovement()) <= 0 || getDeltaMovement().lengthSqr() < avant.lengthSqr() * 0.8 ? null : avant;
        if (v != null) setDeltaMovement(v.scale(1 - type().frein * v.length()).add(0, -Arc.PESANTEUR, 0));
    }

    @Override
    protected double getDefaultGravity() {
        return tombe ? 0.05 : Arc.PESANTEUR;
    }

    private void retomber(Vec3 v) {
        entityData.set(CORPS, 0);
        tombe = true;
        setDeltaMovement(v);
        hasImpulse = true;
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        return !tombe && !traverses.contains(e.getId()) && super.canHitEntity(e);
    }

    /** Minecraft agrandit les corps de 30 cm pour ses flèches : ici il faut vraiment les toucher. */
    @Nullable
    @Override
    protected EntityHitResult findHitEntity(Vec3 de, Vec3 a) {
        EntityHitResult h = ProjectileUtil.getEntityHitResult(level(), this, de, a, getBoundingBox().expandTowards(getDeltaMovement()).inflate(1), this::canHitEntity, 0.06F);
        if (h == null) return null;
        AABB corps = h.getEntity().getBoundingBox().inflate(0.06);
        return new EntityHitResult(h.getEntity(), corps.clip(de, a).orElse(de));
    }

    // ---------------------------------------------------------------- impact

    /** Tête, jambes ou reste du corps : 2, 0 ou 1. */
    private static int zone(LivingEntity e, Vec3 p) {
        double haut = (p.y - e.getY()) / Math.max(0.1, e.getBbHeight());
        if (e.getBbHeight() > e.getBbWidth() * 1.8) return haut > 0.76 ? 2 : haut < 0.36 ? 0 : 1;   // debout
        // À quatre pattes : la tête est devant.
        Vec3 devant = Vec3.directionFromRotation(0, e.yBodyRot);
        double avance = p.subtract(e.position()).dot(devant);
        return haut > 0.45 && avance > e.getBbWidth() * 0.38 ? 2 : haut < 0.3 ? 0 : 1;
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        Entity e = hit.getEntity();
        Vec3 v = getDeltaMovement(), dir = v.normalize();
        if (level().isClientSide) {   // le serveur décide ; en attendant, elle s'arrête sur le corps
            setPos(hit.getLocation());
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        Entity tireur = getOwner();
        DamageSource source = damageSources().arrow(this, tireur != null ? tireur : this);
        int zone = e instanceof LivingEntity l ? zone(l, hit.getLocation()) : 1;
        float degats = Arc.degats(type(), v.length()) * (zone == 2 ? Arc.v("tete") / 100F : zone == 0 ? 0.6F : 1);
        if (tireur instanceof LivingEntity l) l.setLastHurtMob(e);
        setPos(hit.getLocation());
        if (!e.hurt(source, degats)) {   // bouclier, joueur protégé...
            retomber(dir.scale(-0.15).add(0, 0.05, 0));
            playSound(SoundEvents.ARROW_HIT, 0.6F, 1.3F);
            return;
        }
        playSound(Arc.SON_IMPACT.get(), 0.8F, (type() == Type.JAVELOT ? 0.7F : 0.95F) + random.nextFloat() * 0.1F);
        if (type() == Type.JAVELOT && !user(1)) {
            briser((ServerLevel) level());
            return;
        }
        if (tireur instanceof ServerPlayer p && e instanceof Player && e != tireur) p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.ARROW_HIT_PLAYER, 0));
        if (e instanceof LivingEntity l && type().lames) Arc.saigner(l);
        // Les lames traversent le petit gibier.
        if (type() == Type.CHASSE && e.getBbWidth() < 0.75F && e.getBbHeight() < 1.1F && v.length() > 2) {
            traverses.add(e.getId());
            setDeltaMovement(v.scale(0.45));
            return;
        }
        if (!e.isAlive() || !(e instanceof LivingEntity)) {
            retomber(new Vec3(random.triangle(0, 0.06), 0.05, random.triangle(0, 0.06)));
            return;
        }
        float cap = cap(e, 1);
        // La boîte de Minecraft est plus large que le corps : la pointe entre vers son milieu.
        Vec3 pointe = hit.getLocation().add(dir.scale(Math.min(0.45, 0.12 + e.getBbWidth() * 0.22)));
        entityData.set(LIEU, pointe.subtract(e.position()).yRot(cap * Mth.DEG_TO_RAD).toVector3f());
        entityData.set(ANGLE, new org.joml.Vector3f(getYRot() + cap, getXRot(), 0));
        entityData.set(CORPS, e.getId() + 1);
        setDeltaMovement(Vec3.ZERO);
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        double vitesse = getDeltaMovement().length();
        super.onHitBlock(hit);
        if (!(level() instanceof ServerLevel level) || tombe) return;
        SoundType s = level.getBlockState(hit.getBlockPos()).getSoundType(level, hit.getBlockPos(), this);
        boolean dur = s == SoundType.STONE || s == SoundType.METAL || s == SoundType.DEEPSLATE || s == SoundType.NETHER_BRICKS || s == SoundType.ANVIL
                || s == SoundType.NETHERITE_BLOCK || s == SoundType.COPPER || s == SoundType.GLASS || s == SoundType.BASALT || s == SoundType.DEEPSLATE_BRICKS;
        if (type() == Type.JAVELOT) {   // il ne casse pas d'un coup, il s'use
            level.playSound(null, getX(), getY(), getZ(), dur ? SoundEvents.TRIDENT_HIT_GROUND : SoundEvents.TRIDENT_HIT, getSoundSource(), 0.7F, 0.85F);
            if (user(dur ? Javelot.v("usure") : 1)) return;
        }
        double chance = type() == Type.JAVELOT ? 1 : Arc.v("casse") / 100.0 * (type() == Type.ARTISANALE ? 1.8 : 1) * (dur ? 1 : 0.12) * Math.min(1, vitesse / 3);
        if (random.nextDouble() >= chance) return;
        briser(level);
    }

    private void briser(ServerLevel level) {
        level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, getPickupItemStackOrigin()), getX(), getY(), getZ(), 8, 0.05, 0.05, 0.05, 0.08);
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.SHIELD_BREAK, getSoundSource(), 0.5F, 1.7F);
        discard();
    }

    /** Use le javelot lancé ; faux s'il casse. */
    private boolean user(int de) {
        ItemStack s = getPickupItemStackOrigin();
        if (pickup == Pickup.CREATIVE_ONLY || !s.isDamageableItem()) return true;
        s.setDamageValue(s.getDamageValue() + de);
        return s.getDamageValue() < s.getMaxDamage();
    }

    @Override
    protected SoundEvent getDefaultHitGroundSoundEvent() {
        return SoundEvents.ARROW_HIT;
    }

    @Override
    protected void tickDespawn() {
        if (++posee > (type() == Type.JAVELOT ? Javelot.v("reste") : Arc.v("reste")) * 1200) discard();
    }

    /** Plantée dans quelqu'un de vivant, on ne la reprend pas en le frôlant. */
    @Override
    public void playerTouch(Player player) {
        if (!dansUnCorps() && reprise == 0) super.playerTouch(player);
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, Type.CARBONE.id)));
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 128 * 128;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putByte("genre", entityData.get(TYPE));
        tag.putInt("posee", posee);
        tag.putBoolean("tombe", tombe || dansUnCorps());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(TYPE, tag.getByte("genre"));
        posee = tag.getInt("posee");
        tombe = tag.getBoolean("tombe");
    }

    @Override
    public void writeSpawnData(RegistryFriendlyByteBuf b) {
        b.writeVec3(getDeltaMovement());
        b.writeBoolean(tombe);
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf b) {
        Vec3 v = b.readVec3();
        tombe = b.readBoolean();
        setDeltaMovement(v);
        if (v.lengthSqr() > 1.0E-4) orienter(v);
    }
}
