package fr.pandoramc.station;

import fr.pandoramc.sync.GameDataSync;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * PNJ marchand à apparence humaine. Il reste sur place, regarde les joueurs autour de lui
 * et propose les échanges configurés par un OP (accroupi + clic droit main vide).
 * Invincible, sauf pour un joueur en créatif (un coup suffit à le retirer).
 */
public class MerchantNpc extends PathfinderMob implements RecipeHost {
    private static final EntityDataAccessor<String> SKIN =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> SLIM =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.BOOLEAN);

    private final StationConfig config = new StationConfig("Marchand");
    private final SyncState sync = new SyncState();

    public MerchantNpc(EntityType<? extends MerchantNpc> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        config.skin = "default:steve";
        setCustomName(Component.literal(config.name));
        setCustomNameVisible(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SKIN, "default:steve");
        builder.define(SLIM, false);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown() && player.hasPermissions(2) && player.getMainHandItem().isEmpty()) {
                EditMenu.open(serverPlayer, this);
            } else {
                StationNetwork.open(serverPlayer, new SimpleMenuProvider(
                        (id, inventory, p) -> new TradeMenu(id, inventory, this),
                        Component.literal(config.name)), config);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.isCreativePlayer()) return super.hurt(source, Float.MAX_VALUE);
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(source, amount);
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {}

    // --- RecipeHost -------------------------------------------------------------------

    @Override
    public StationConfig config() {
        return config;
    }

    @Override
    public void markChanged() {
        // L'entité est sauvegardée avec son tronçon de monde ; on prévient seulement la plateforme.
        if (!level().isClientSide) GameDataSync.changed(this);
    }

    @Override
    public boolean isMachine() {
        return false;
    }

    @Override
    public boolean stillValid(Player player) {
        return isAlive() && player.distanceToSqr(this) <= 64.0;
    }

    @Override
    public void rename(String name) {
        config.name = StationConfig.cleanName(name, "Marchand");
        setCustomName(Component.literal(config.name));
        markChanged();
    }

    @Override
    public boolean hasSkin() {
        return true;
    }

    /** Source du skin (vue par le client) : « default:steve », un pseudo ou un lien. */
    public String skinSource() {
        return entityData.get(SKIN);
    }

    public boolean slimArms() {
        return entityData.get(SLIM);
    }

    @Override
    public void setSkin(String source, boolean slim) {
        applySkin(source, slim);
        markChanged();
    }

    private void applySkin(String source, boolean slim) {
        String clean = MerchantSkins.normalize(source);
        config.skin = clean != null ? clean : "default:steve";
        config.slim = slim;
        entityData.set(SKIN, config.skin);
        entityData.set(SLIM, slim);
    }

    // --- Synchronisation avec la plateforme ---------------------------------------------

    @Override
    public SyncState sync() {
        return sync;
    }

    @Override
    public String syncType() {
        return "merchant";
    }

    @Override
    public String where() {
        return level().dimension().location() + " " + getBlockX() + " " + getBlockY() + " " + getBlockZ();
    }

    @Override
    public void applyRemote(StationConfig remote) {
        config.name = remote.name;
        config.recipes.clear();
        config.recipes.addAll(remote.recipes);
        setCustomName(Component.literal(config.name));
        applySkin(remote.skin, remote.slim);
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide && reason.shouldDestroy()) GameDataSync.deleted(this);
        super.remove(reason);
    }

    // --- Sauvegarde ---------------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Station", config.save(registryAccess()));
        tag.put("Sync", sync.save());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        config.load(tag.getCompound("Station"), registryAccess());
        if (config.skin.isEmpty() && tag.contains("Skin")) {
            // Ancien format (v0.1.9 à 0.1.11) : numéro de 0 à 17 (9 skins larges puis 9 fins).
            int old = Math.floorMod(tag.getInt("Skin"), MerchantSkins.PRESETS.length * 2);
            config.slim = old >= MerchantSkins.PRESETS.length;
            config.skin = MerchantSkins.preset(old);
        }
        applySkin(config.skin, config.slim);
        sync.load(tag.getCompound("Sync"));
    }
}
