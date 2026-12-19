package fr.pandoramc.station;

import fr.pandoramc.sync.GameDataSync;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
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
 * Immortel par défaut ; sinon il a des points de vie et réapparaît à sa place après sa mort.
 * Un joueur en créatif le retire d'un coup, pour de bon.
 */
public class MerchantNpc extends PathfinderMob implements RecipeHost {
    private static final EntityDataAccessor<String> SKIN =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> SLIM =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.BOOLEAN);
    /** Début de l'encaissement (temps du monde, tronqué), -1 sinon : le client anime les bras à partir de là. */
    private static final EntityDataAccessor<Integer> CASH_START =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.INT);

    private final StationConfig config = new StationConfig("Marchand");
    private final SyncState sync = new SyncState();
    /** Retiré par un admin (créatif, /kill) : ne réapparaît pas. */
    private boolean removedForGood = false;
    /** Après une vente : il ouvre sa caisse enregistreuse, range l'argent et la referme. */
    private final CashRoutine cash = new CashRoutine(this);
    /**
     * Réserve d'un PNJ de faction : ce qu'il a à vendre. Ses membres y déposent les ressources (bouton « Réserve »
     * de la boutique) ; chaque vente y prend les items de l'article. Le stock d'un article = combien de fois la
     * réserve contient tous ses items.
     */
    private final net.minecraft.world.SimpleContainer reserve = new net.minecraft.world.SimpleContainer(54) {
        @Override
        public void setChanged() {
            super.setChanged();
            reserveChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return isAlive() && player.distanceToSqr(MerchantNpc.this) <= 64.0;
        }
    };

    public MerchantNpc(EntityType<? extends MerchantNpc> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        config.skin = "default:steve";
        applyName();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void registerGoals() {
        // Les deux regards sont coupés quand le PNJ est figé (option « Immobile »).
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0F) {
            @Override
            public boolean canUse() {
                return !config.frozen && !cash.busy() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !config.frozen && !cash.busy() && super.canContinueToUse();
            }
        });
        goalSelector.addGoal(2, new RandomLookAroundGoal(this) {
            @Override
            public boolean canUse() {
                return !config.frozen && !cash.busy() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !config.frozen && !cash.busy() && super.canContinueToUse();
            }
        });
    }

    /** Figé : il ne regarde plus les joueurs, tête et corps gardent l'orientation choisie. */
    @Override
    public void tick() {
        super.tick();
        // Garde à jour la copie du PNJ pour l'appli Gestion (place, articles, stock, faction supprimée…).
        if (!level().isClientSide && !config.base.isEmpty() && tickCount % 200 == 1) fr.pandoramc.generateur.Ressources.touch(this);
        if (!level().isClientSide) cash.tick();
        if (config.frozen && !level().isClientSide && !cash.busy()) {
            float yaw = getYRot();
            setYHeadRot(yaw);
            setYBodyRot(yaw);
            setXRot(0F);
        }
    }

    void setCashStart(int gameTime) {
        entityData.set(CASH_START, gameTime);
    }

    /**
     * Client : depuis combien de ticks il encaisse (bras dans le tiroir), ou -1.
     * @param partialTick fraction du tick en cours, pour un mouvement fluide
     */
    public float cashTicks(float partialTick) {
        int start = entityData.get(CASH_START);
        if (start < 0) return -1F;
        float t = (int) (level().getGameTime() & 0x3FFFFFFF) - start + partialTick;
        return t < 0 || t > CashRoutine.END ? -1F : t;
    }

    /** Une vente vient d'avoir lieu (boutique) : il encaisse s'il a une caisse enregistreuse à côté. */
    public void encaisser(Player customer) {
        cash.sale(customer);
    }

    @Override
    public void turn(float degrees) {
        float yaw = net.minecraft.util.Mth.wrapDegrees(getYRot() + degrees);
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        markChanged();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SKIN, "default:steve");
        builder.define(SLIM, false);
        builder.define(CASH_START, -1);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown() && player.hasPermissions(2) && player.getMainHandItem().isEmpty()) {
                refreshStock();
                EditMenu.open(serverPlayer, this);
            } else {
                refreshStock();
                StationNetwork.open(serverPlayer, new SimpleMenuProvider(
                        (id, inventory, p) -> new TradeMenu(id, inventory, this),
                        Component.literal(config.name)), config);
            }
        }
        return InteractionResult.CONSUME;
    }

    /**
     * Un joueur en créatif le retire d'un coup (pour de bon, sans réapparition), tout comme /kill.
     * Sinon : invincible s'il est immortel, ou il perd des points de vie normalement.
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.isCreativePlayer()) {
            removedForGood = true;
            return super.hurt(source, Float.MAX_VALUE);
        }
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (source.is(DamageTypes.GENERIC_KILL)) removedForGood = true;
            return super.hurt(source, amount);
        }
        return !config.immortal && super.hurt(source, amount);
    }

    /** Applique les points de vie réglés par l'admin. */
    @Override
    public void lifeChanged() {
        var attribute = getAttribute(Attributes.MAX_HEALTH);
        if (attribute != null) attribute.setBaseValue(Math.clamp(config.health, 1, StationConfig.MAX_HEALTH));
        if (getHealth() > getMaxHealth()) setHealth(getMaxHealth());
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
        applyName();
        markChanged();
    }

    /** Nom au-dessus de la tête, sauf si l'admin l'a caché. */
    private void applyName() {
        setCustomName(Component.literal(config.name));
        setCustomNameVisible(!config.hideName);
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
        // La plateforme ne connaît pas le stock : on garde celui de chaque article.
        java.util.List<StationRecipe> old = new java.util.ArrayList<>(config.recipes);
        config.recipes.clear();
        config.recipes.addAll(remote.recipes);
        for (int i = 0; i < Math.min(old.size(), config.recipes.size()); i++) config.recipes.get(i).stock = old.get(i).stock;
        config.hideName = remote.hideName;
        applyName();
        applySkin(remote.skin, remote.slim);
        config.immortal = remote.immortal;
        config.health = remote.health;
        config.respawnSeconds = remote.respawnSeconds;
        lifeChanged();
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide) cash.stop();
        if (!level().isClientSide && reason.shouldDestroy()) {
            boolean respawns = reason == RemovalReason.KILLED && !removedForGood && !config.immortal
                    && config.respawnSeconds > 0 && level() instanceof ServerLevel;
            if (respawns) MerchantRespawns.schedule((ServerLevel) level(), this, config.respawnSeconds);
            else {
                GameDataSync.deleted(this);
                fr.pandoramc.generateur.Ressources.forget(this);
                // Retiré pour de bon : sa réserve tombe par terre.
                net.minecraft.world.Containers.dropContents(level(), blockPosition(), reserve);
            }
        }
        super.remove(reason);
    }

    // --- Réserve (PNJ de faction) ------------------------------------------------------

    public net.minecraft.world.SimpleContainer reserve() {
        return reserve;
    }

    /** Recalcule le stock de chaque article d'après la réserve. */
    public void refreshStock() {
        for (StationRecipe r : config.recipes) r.stock = config.base.isEmpty() ? 0 : available(r);
    }

    /** Combien de fois la réserve contient tous les items de cet article (au plus 9 999). */
    public int available(StationRecipe r) {
        if (r.outputs.isEmpty()) return 0;
        java.util.List<net.minecraft.world.item.ItemStack> pool = new java.util.ArrayList<>();
        for (int i = 0; i < reserve.getContainerSize(); i++) pool.add(reserve.getItem(i).copy());
        int n = 0;
        while (n < 9999 && StationRecipe.canAfford(r.outputs, pool)) {
            StationRecipe.consume(r.outputs, pool);
            n++;
        }
        return n;
    }

    public boolean hasStock(StationRecipe r) {
        java.util.List<net.minecraft.world.item.ItemStack> pool = new java.util.ArrayList<>();
        for (int i = 0; i < reserve.getContainerSize(); i++) pool.add(reserve.getItem(i));
        return !r.outputs.isEmpty() && StationRecipe.canAfford(r.outputs, pool);
    }

    /** Prend dans la réserve les items d'un article vendu. Faux s'il n'y sont plus. */
    public boolean takeFromReserve(StationRecipe r) {
        java.util.List<net.minecraft.world.item.ItemStack> pool = new java.util.ArrayList<>();
        for (int i = 0; i < reserve.getContainerSize(); i++) pool.add(reserve.getItem(i));
        if (!StationRecipe.canAfford(r.outputs, pool)) return false;
        StationRecipe.consume(r.outputs, pool);
        reserve.setChanged();
        return true;
    }

    private void reserveChanged() {
        if (level() == null || level().isClientSide) return;
        refreshStock();
        fr.pandoramc.generateur.Ressources.touch(this);
    }

    /** Ouvre la réserve à un membre de la faction (ou à un admin). */
    public void openReserve(ServerPlayer player) {
        if (config.base.isEmpty()) return;
        if (!fr.pandoramc.generateur.Ressources.mayStock(player, this)) return;
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> net.minecraft.world.inventory.ChestMenu.sixRows(id, inv, reserve),
                Component.literal("Réserve · " + config.name)));
    }

    // --- Sauvegarde ---------------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Station", config.save(registryAccess()));
        if (!reserve.isEmpty()) tag.put("Reserve", reserve.createTag(registryAccess()));
        tag.put("Sync", sync.save());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        config.load(tag.getCompound("Station"), registryAccess());
        if (tag.contains("Reserve")) reserve.fromTag(tag.getList("Reserve", net.minecraft.nbt.Tag.TAG_COMPOUND), registryAccess());
        if (config.skin.isEmpty() && tag.contains("Skin")) {
            // Ancien format (v0.1.9 à 0.1.11) : numéro de 0 à 17 (9 skins larges puis 9 fins).
            int old = Math.floorMod(tag.getInt("Skin"), MerchantSkins.PRESETS.length * 2);
            config.slim = old >= MerchantSkins.PRESETS.length;
            config.skin = MerchantSkins.preset(old);
        }
        applySkin(config.skin, config.slim);
        applyName();
        lifeChanged();
        sync.load(tag.getCompound("Sync"));
        // Sauvegardé au milieu de l'encaissement : il ne garde pas le billet ou la monnaie en main.
        var hand = getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        if (hand.is(net.minecraft.world.item.Items.PAPER) || hand.is(net.minecraft.world.item.Items.GOLD_NUGGET)) {
            setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        }
    }

    /** Emplacements de tenue, dans l'ordre de l'écran admin : tête, haut, bas, chaussures. */
    public static final net.minecraft.world.entity.EquipmentSlot[] OUTFIT_SLOTS = {
            net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
            net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};

    /**
     * Habille le PNJ (menu admin) : met l'item dans l'emplacement, ou l'enlève avec minecraft:air.
     * Seuls les vêtements et armures qui vont à cet emplacement sont acceptés. Rien ne tombe à sa mort.
     */
    public void dress(int slotIndex, net.minecraft.resources.ResourceLocation id) {
        if (slotIndex < 0 || slotIndex >= OUTFIT_SLOTS.length) return;
        var slot = OUTFIT_SLOTS[slotIndex];
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id);
        if (item == net.minecraft.world.item.Items.AIR) {
            setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
        } else {
            var stack = new net.minecraft.world.item.ItemStack(item);
            if (getEquipmentSlotForItem(stack) != slot) return;
            setItemSlot(slot, stack);
        }
        setDropChance(slot, 0F);
        markChanged();
    }
}
