package fr.pandoramc.assise;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** Place assise ou allongée d'un meuble : disparaît dès que le joueur se lève ou que le meuble est cassé. */
public class Assise extends Entity {
    private static final EntityDataAccessor<Boolean> ALLONGE = SynchedEntityData.defineId(Assise.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> AVANT = SynchedEntityData.defineId(Assise.class, EntityDataSerializers.FLOAT);

    /** Du haut du crâne aux yeux, en blocs : la vue est à la place de la tête. */
    private static final double TETE = 0.28;

    private BlockPos bloc = BlockPos.ZERO;
    private Block meuble;
    /** Où était le joueur avant de s'installer : il y retourne en se levant. */
    private Vec3 retour;

    public Assise(EntityType<? extends Assise> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    void preparer(BlockPos pos, Vec3 at, float yaw, boolean allonge, Vec3 retour) {
        this.bloc = pos.immutable();
        this.meuble = level().getBlockState(pos).getBlock();
        this.retour = retour;
        entityData.set(ALLONGE, allonge);
        entityData.set(AVANT, yaw);
        // Allongé : la tête est du côté avant du lit, on recule jusqu'aux yeux.
        setPos(allonge ? at.subtract(Vec3.directionFromRotation(0, yaw).scale(TETE)) : at);
    }

    BlockPos bloc() {
        return bloc;
    }

    public boolean allonge() {
        return entityData.get(ALLONGE);
    }

    /** Direction de l'avant du meuble (là où regarde une personne assise, ou côté tête d'un lit). */
    public float avant() {
        return entityData.get(AVANT);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ALLONGE, false).define(AVANT, 0F);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && (!isVehicle() || !level().getBlockState(bloc).is(meuble))) {
            ejectPassengers();
            discard();
        }
    }

    @Override
    protected void positionRider(Entity rider, MoveFunction move) {
        // Assis : le bas des cuisses du joueur est à environ 0,6 bloc de ses pieds.
        move.accept(rider, getX(), getY() - (allonge() ? 0 : 0.6), getZ());
        // La pose est imposée des deux côtés ; l'info « allongé » peut arriver au client après le joueur, d'où ce rappel.
        if (rider instanceof Player player && allonge() && player.getForcedPose() != Pose.SLEEPING) player.setForcedPose(Pose.SLEEPING);
    }

    @Override
    protected void addPassenger(Entity rider) {
        super.addPassenger(rider);
        if (!allonge()) tourner(rider);
    }

    @Override
    protected void removePassenger(Entity rider) {
        super.removePassenger(rider);
        if (rider instanceof Player player && player.getForcedPose() == Pose.SLEEPING) player.setForcedPose(null);
    }

    /** Assis : le corps reste dans l'axe de la chaise, la tête tourne librement jusqu'à l'épaule. */
    @Override
    public void onPassengerTurned(Entity rider) {
        if (allonge()) return;
        float ecart = Mth.wrapDegrees(rider.getYRot() - avant()), garde = Mth.clamp(ecart, -100F, 100F);
        rider.yRotO += garde - ecart;
        rider.setYRot(rider.getYRot() + garde - ecart);
        rider.setYHeadRot(rider.getYRot());
    }

    private void tourner(Entity rider) {
        rider.setYRot(avant());
        rider.setYHeadRot(avant());
        rider.setYBodyRot(avant());
    }

    @Override
    public boolean shouldRiderSit() {
        return !allonge();
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity rider) {
        return retour != null ? retour : super.getDismountLocationForPassenger(rider);
    }

    @Override
    protected boolean canAddPassenger(Entity rider) {
        return getPassengers().isEmpty();
    }

    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}
