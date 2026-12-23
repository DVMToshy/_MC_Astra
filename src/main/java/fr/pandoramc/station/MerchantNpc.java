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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * PNJ marchand à apparence humaine. Il reste sur place, regarde les joueurs autour de lui
 * et propose les échanges configurés par un OP (accroupi + clic droit main vide).
 * Immortel par défaut ; sinon il a des points de vie et réapparaît à sa place après sa mort.
 * On le retire pour de bon avec le bouton « Supprimer le PNJ » de son menu de configuration (ou /kill).
 */
public class MerchantNpc extends PathfinderMob implements RecipeHost, fr.pandoramc.mob.Morts.Cadavre {
    private static final net.minecraft.network.syncher.EntityDataAccessor<org.joml.Quaternionf> MORT =
            SynchedEntityData.defineId(MerchantNpc.class, net.minecraft.network.syncher.EntityDataSerializers.QUATERNION);
    /** Temps que son corps reste au sol, en ticks (moins s'il réapparaît avant). */
    private static final int CORPS = 30 * 20, CORPS_MIN = 40;
    private final fr.pandoramc.mob.Morts.Suivi mort = new fr.pandoramc.mob.Morts.Suivi();

    private static final EntityDataAccessor<String> SKIN =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> SLIM =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.BOOLEAN);
    /** Début de l'encaissement (temps du monde, tronqué), -1 sinon : le client anime les bras à partir de là. */
    private static final EntityDataAccessor<Integer> CASH_START =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.INT);
    /** Livre de comptes : début de la scène (temps du monde tronqué, -1 sinon), livre, page à tourner d'abord. */
    private static final EntityDataAccessor<Integer> LEDGER_START =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<java.util.Optional<net.minecraft.core.BlockPos>> LEDGER_POS =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    private static final EntityDataAccessor<Boolean> LEDGER_TURN =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.BOOLEAN);
    /** Arme donnée par l'admin (onglet Tenue) : sortie seulement quand il se défend contre un monstre. */
    private static final EntityDataAccessor<ItemStack> WEAPON =
            SynchedEntityData.defineId(MerchantNpc.class, EntityDataSerializers.ITEM_STACK);

    private final StationConfig config = new StationConfig("Marchand");
    private final SyncState sync = new SyncState();
    /** Retiré par un admin (créatif, /kill) : ne réapparaît pas. */
    private boolean removedForGood = false;
    /** Après une vente : il ouvre sa caisse enregistreuse, range l'argent et la referme. */
    private final CashRoutine cash = new CashRoutine(this);
    /** Quelques secondes après les ventes : il écrit une ligne dans son livre de comptes (et tourne la page s'il le faut). */
    private final LedgerRoutine ledger = new LedgerRoutine(this);
    /**
     * Face aux monstres : rien, il s'enfuit ou il se défend, puis revient à sa place.
     * Créé dans registerGoals (appelé par le constructeur de Mob, AVANT les initialiseurs de champs de cette classe) :
     * surtout pas d'initialiseur ici, sinon il vaut null pendant registerGoals et le PNJ ne peut plus être chargé.
     */
    private MerchantDanger danger;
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

    /** Coffre de vente : prix à l'unité de chaque type d'item (fixés par la faction) et bénéfices des ventes. */
    private final java.util.List<Offer> offers = new java.util.ArrayList<>();
    private long coffer = 0;

    public MerchantNpc(EntityType<? extends MerchantNpc> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        config.skin = "default:steve";
        // Serveur seulement : « nom caché » est la valeur par défaut, donc jamais envoyée au client à la connexion.
        // Si le client mettait lui-même le nom visible ici, il le resterait.
        if (!level.isClientSide) applyName();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, MerchantDanger.SPEED)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.ATTACK_KNOCKBACK, 0.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void registerGoals() {
        danger = new MerchantDanger(this);
        danger.install(goalSelector, targetSelector);
        // Les deux regards sont coupés quand le PNJ est figé (option « Immobile »).
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0F) {
            @Override
            public boolean canUse() {
                return !config.frozen && !busy() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !config.frozen && !busy() && super.canContinueToUse();
            }
        });
        goalSelector.addGoal(2, new RandomLookAroundGoal(this) {
            @Override
            public boolean canUse() {
                return !config.frozen && !busy() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !config.frozen && !busy() && super.canContinueToUse();
            }
        });
    }

    /** Figé : il ne regarde plus les joueurs, tête et corps gardent l'orientation choisie. */
    @Override
    public void tick() {
        super.tick();
        if (isDeadOrDying()) return;
        // Garde à jour la copie du PNJ pour l'appli Gestion (place, articles, stock, faction supprimée…).
        if (!level().isClientSide && !config.base.isEmpty() && tickCount % 200 == 1) fr.pandoramc.generateur.Ressources.touch(this);
        if (!level().isClientSide && tickCount % 100 == 1) NpcDirectory.seen(this, false);
        if (!level().isClientSide && danger != null) danger.ensurePlace();
        if (!level().isClientSide) {
            cash.tick();
            ledger.tick(cash.busy());
            // Frigo du coffre de vente : courant pris au générateur et péremption ralentie, chaque seconde.
            if (tickCount % 20 == 0) {
                if (config.base.isEmpty()) MerchantSettings.running(getUUID(), null, level().getGameTime());
                else fridgeTick();
            }
        }
        if (config.frozen && !level().isClientSide && !busy()) {
            float yaw = getYRot();
            setYHeadRot(yaw);
            setYBodyRot(yaw);
            setXRot(0F);
        }
    }

    /** Il encaisse ou écrit ses comptes : il ne regarde plus autour de lui. */
    private boolean busy() {
        return cash.busy() || ledger.busy();
    }

    void setLedger(int gameTime, net.minecraft.core.BlockPos pos, boolean turn) {
        entityData.set(LEDGER_START, gameTime);
        entityData.set(LEDGER_POS, java.util.Optional.ofNullable(pos));
        entityData.set(LEDGER_TURN, turn);
    }

    /** Client : depuis combien de ticks il tient ses comptes, ou -1. */
    public float ledgerTicks(float partialTick) {
        int start = entityData.get(LEDGER_START);
        if (start < 0 || entityData.get(LEDGER_POS).isEmpty()) return -1F;
        float t = (int) (level().getGameTime() & 0x3FFFFFFF) - start + partialTick;
        return t < 0 || t > LedgerRoutine.end(entityData.get(LEDGER_TURN)) ? -1F : t;
    }

    /** Client : angles des bras quand il écrit dans son livre de comptes, ou null. */
    public float[] ledgerArms(float partialTick) {
        float t = ledgerTicks(partialTick);
        if (t < 0) return null;
        net.minecraft.core.BlockPos pos = entityData.get(LEDGER_POS).get();
        if (!(level().getBlockEntity(pos) instanceof fr.pandoramc.comptes.LedgerBlockEntity book)) return null;
        return LedgerRoutine.arms(this, t, pos, level().getBlockState(pos), book.lines(), entityData.get(LEDGER_TURN));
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
    public void encaisser(Player customer, fr.pandoramc.comptes.Ledgers.Entry entry) {
        cash.sale(customer);
        ledger.sale(entry);
    }

    @Override
    public void turn(float degrees) {
        float yaw = net.minecraft.util.Mth.wrapDegrees(getYRot() + degrees);
        setYRot(yaw);
        if (!level().isClientSide) danger.turned(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        markChanged();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MORT, new org.joml.Quaternionf(0, 0, 0, 0));
        builder.define(SKIN, "default:steve");
        builder.define(SLIM, false);
        builder.define(CASH_START, -1);
        builder.define(LEDGER_START, -1);
        builder.define(LEDGER_POS, java.util.Optional.empty());
        builder.define(LEDGER_TURN, false);
        builder.define(WEAPON, ItemStack.EMPTY);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (isDeadOrDying()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown() && fr.pandoramc.staff.Staff.isOp(player) && player.getMainHandItem().isEmpty()) {
                refreshStock();
                EditMenu.open(serverPlayer, this);
            } else if (player.isShiftKeyDown() && !config.base.isEmpty()) {
                // Membre de la faction (droit « coffre des PNJ » donné depuis le PC) : coffre de vente.
                openReserve(serverPlayer);
            } else {
                refreshStock();
                serverPlayer.openMenu(new SimpleMenuProvider(
                        (id, inventory, p) -> new TradeMenu(id, inventory, this),
                        Component.literal(config.name)));
                if (serverPlayer.containerMenu instanceof TradeMenu menu) {
                    StationNetwork.sendRecipes(serverPlayer, menu.containerId, menu.config());
                }
            }
        }
        return InteractionResult.CONSUME;
    }

    /**
     * Un joueur en créatif ne lui fait rien (pour éviter les suppressions par erreur : on le supprime avec le bouton
     * « Supprimer » de son menu de configuration). /kill le retire pour de bon.
     * Sinon : invincible s'il est immortel, ou il perd des points de vie normalement.
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.isCreativePlayer()) return false;
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (source.is(DamageTypes.GENERIC_KILL)) removedForGood = true;
            return super.hurt(source, amount);
        }
        // Un joueur ne peut pas frapper un PNJ de sa propre faction.
        if (source.getEntity() instanceof Player attacker && !config.base.isEmpty() && getServer() != null
                && fr.pandoramc.generateur.Comptes.isMemberOf(getServer(), attacker.getStringUUID(), config.base)) {
            return false;
        }
        float before = getHealth();
        boolean took = !config.immortal && super.hurt(source, amount);
        // Frappé par un joueur (autre faction ou sans faction) : il riposte s'il est réglé sur « Se défend ».
        if (!level().isClientSide && source.getEntity() instanceof Player attacker) danger.hitBy(attacker);
        // PNJ de faction : l'attaque est notée dans l'onglet Incidents de l'appli Gestion.
        if (!level().isClientSide && !config.base.isEmpty()) {
            fr.pandoramc.generateur.Ressources.attacked(this, source, took ? before - getHealth() : 0, took && isDeadOrDying());
        }
        return took;
    }

    /** Il revient à sa place après sa mort (sinon il est retiré pour de bon). */
    private boolean respawns() {
        return !removedForGood && !config.immortal && config.respawn;
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (level().isClientSide || !isDeadOrDying()) return;
        cash.stop();
        ledger.stop();
        mort.mort(this, source);
        if (respawns()) NpcDirectory.seen(this, true);
        else dropReserve();
    }

    /** Son corps reste au sol un moment, sans retarder sa réapparition. */
    @Override
    protected void tickDeath() {
        int stay = respawns() ? Math.clamp(config.respawnSeconds * 20L, CORPS_MIN, CORPS) : CORPS;
        fr.pandoramc.mob.Corps.tickDeath(this, stay);
        if (!level().isClientSide && !isRemoved()) mort.tick(this);
    }

    /** Retiré pour de bon : son coffre tombe par terre (les bénéfices restants sont perdus). */
    private void dropReserve() {
        net.minecraft.world.Containers.dropContents(level(), blockPosition(), reserve);
        net.minecraft.world.Containers.dropContents(level(), blockPosition(), fridge);
        reserve.clearContent();
        fridge.clearContent();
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

    /** Avance l'animation du coup de bras (les monstres le font dans Monster.aiStep, pas les PathfinderMob). */
    @Override
    public void aiStep() {
        updateSwingTime();
        super.aiStep();
    }

    /** Coup porté en se défendant : dégâts fixes réglés par l'admin, sinon ceux de son arme (attributs). */
    @Override
    public boolean doHurtTarget(Entity target) {
        if (config.damage <= 0) return super.doHurtTarget(target);
        boolean hit = target.hurt(damageSources().mobAttack(this), config.damage);
        if (hit) setLastHurtMob(target);
        return hit;
    }

    /** Applique les points de vie réglés par l'admin. */
    @Override
    public void lifeChanged() {
        var attribute = getAttribute(Attributes.MAX_HEALTH);
        if (attribute != null) attribute.setBaseValue(Math.clamp(config.health, 1, StationConfig.MAX_HEALTH));
        if (getHealth() > getMaxHealth()) setHealth(getMaxHealth());
        // Anciens PNJ sauvegardés avec une vitesse nulle : il doit pouvoir fuir ou revenir à sa place.
        var speed = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getBaseValue() != MerchantDanger.SPEED) speed.setBaseValue(MerchantDanger.SPEED);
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
        config.respawn = remote.respawn;
        config.respawnSeconds = remote.respawnSeconds;
        config.attackable = remote.attackable;
        config.reaction = remote.reaction;
        config.damage = remote.damage;
        lifeChanged();
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide) MerchantSettings.running(getUUID(), null, 0);
        if (!level().isClientSide) {
            cash.stop();
            ledger.stop();
        }
        if (!level().isClientSide && reason.shouldDestroy()) {
            boolean respawns = reason == RemovalReason.KILLED && respawns() && level() instanceof ServerLevel;
            if (respawns) {
                MerchantRespawns.schedule((ServerLevel) level(), this, Math.max(0, config.respawnSeconds - deathTime / 20));
                NpcDirectory.seen(this, true);
            } else {
                NpcDirectory.forget(this);
                GameDataSync.deleted(this);
                fr.pandoramc.generateur.Ressources.forget(this);
                dropReserve();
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
        for (ItemStack stack : stockView()) pool.add(stack.copy());
        int n = 0;
        while (n < 9999 && StationRecipe.canAfford(r.outputs, pool)) {
            StationRecipe.consume(r.outputs, pool);
            n++;
        }
        return n;
    }

    public boolean hasStock(StationRecipe r) {
        java.util.List<net.minecraft.world.item.ItemStack> pool = new java.util.ArrayList<>();
        pool.addAll(stockView());
        return !r.outputs.isEmpty() && StationRecipe.canAfford(r.outputs, pool);
    }

    /**
     * Prend dans la réserve les items d'un article vendu et les renvoie tels quels (avec leur date de
     * péremption : un aliment gardé au frigo garde le temps qui lui reste). Null s'ils n'y sont plus.
     */
    public java.util.List<ItemStack> takeFromReserve(StationRecipe r) {
        java.util.List<net.minecraft.world.item.ItemStack> pool = new java.util.ArrayList<>();
        pool.addAll(stockView());
        if (!StationRecipe.canAfford(r.outputs, pool)) return null;
        java.util.List<ItemStack> taken = StationRecipe.take(r.outputs, pool);
        reserve.setChanged();
        fridge.setChanged();
        return taken;
    }

    /** Toutes les piles à vendre : le coffre puis le frigo (les vraies piles, pas des copies). */
    private java.util.List<ItemStack> stockView() {
        java.util.List<ItemStack> all = new java.util.ArrayList<>();
        for (int i = 0; i < reserve.getContainerSize(); i++) all.add(reserve.getItem(i));
        for (int i = 0; i < fridge.getContainerSize(); i++) all.add(fridge.getItem(i));
        return all;
    }

    // --- Frigo du coffre de vente (9 cases) -----------------------------------------------------

    public static final int FRIDGE_SIZE = 9;
    /** Frigo allumé par la faction : on peut y ranger des aliments, il prend du courant au générateur. */
    private boolean fridgeOn = false;

    private final net.minecraft.world.SimpleContainer fridge = new net.minecraft.world.SimpleContainer(FRIDGE_SIZE) {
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

    public net.minecraft.world.SimpleContainer fridge() {
        return fridge;
    }

    public boolean fridgeOn() {
        return fridgeOn;
    }

    public void toggleFridge() {
        fridgeOn = !fridgeOn;
        fridgeTick();
    }

    /** Un aliment (il a ou peut avoir une date de péremption) : seul ce qui va au frigo. */
    public static boolean isFood(ItemStack stack) {
        return !stack.isEmpty() && (stack.has(fr.pandoramc.food.Expiry.EXPIRES_AT.get())
                || stack.has(net.minecraft.core.component.DataComponents.FOOD));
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
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new SaleChestMenu(id, inv, this),
                Component.literal(config.name)));
    }

    // --- Coffre de vente : prix des items déposés et bénéfices ------------------------------

    /** Un type d'item présent dans le coffre et combien il y en a. */
    public record Lot(ItemStack item, int count) {}

    /** Types d'items du coffre (dans l'ordre où ils apparaissent), sans tenir compte de la date de péremption. */
    public java.util.List<Lot> lots() {
        java.util.List<ItemStack> types = new java.util.ArrayList<>();
        java.util.List<Integer> counts = new java.util.ArrayList<>();
        for (ItemStack stack : stockView()) {
            if (stack.isEmpty()) continue;
            int found = -1;
            for (int t = 0; t < types.size(); t++) if (StationRecipe.same(types.get(t), stack)) found = t;
            if (found < 0) {
                ItemStack type = stack.copyWithCount(1);
                type.remove(fr.pandoramc.food.Expiry.EXPIRES_AT.get());
                types.add(type);
                counts.add(stack.getCount());
            } else counts.set(found, counts.get(found) + stack.getCount());
        }
        java.util.List<Lot> lots = new java.util.ArrayList<>();
        for (int t = 0; t < types.size(); t++) lots.add(new Lot(types.get(t), counts.get(t)));
        return lots;
    }

    /**
     * Offre fixée par la faction pour un type d'item du coffre : items demandés en troc (vide = pas vendu).
     * Le prix est un reste de l'ancien système à l'argent : il est gardé mais ne sert plus.
     */
    public record Offer(ItemStack item, long price, java.util.List<ItemStack> troc) {
        public boolean sold() {
            return !troc.isEmpty(); // plus d'argent : seul le troc compte
        }
    }

    /** Nombre maximal d'items différents demandés en troc pour un article du coffre. */
    public static final int MAX_TROC = 6;

    public Offer offerOf(ItemStack item) {
        for (Offer o : offers) if (StationRecipe.same(o.item(), item)) return o;
        return null;
    }

    /** Prix à l'unité fixé par la faction (centimes), 0 = pas de prix. */
    public long priceOf(ItemStack item) {
        Offer o = offerOf(item);
        return o == null ? 0 : o.price();
    }

    /** Items demandés en troc pour un item du coffre (vide = pas de troc). */
    public java.util.List<ItemStack> trocOf(ItemStack item) {
        Offer o = offerOf(item);
        return o == null ? java.util.List.of() : o.troc();
    }

    /** Fixe le prix et le troc d'un item du coffre ; sans l'un ni l'autre, il n'est plus vendu. */
    public void setOffer(ItemStack item, long cents, java.util.List<ItemStack> troc) {
        if (item.isEmpty()) return;
        cents = Math.clamp(cents, 0L, StationRecipe.MAX_PRICE);
        java.util.List<ItemStack> clean = new java.util.ArrayList<>();
        for (ItemStack t : troc) {
            if (t.isEmpty() || clean.size() >= MAX_TROC) continue;
            ItemStack c = t.copyWithCount(Math.clamp(t.getCount(), 1, EditMenu.MAX_COUNT));
            c.remove(fr.pandoramc.food.Expiry.EXPIRES_AT.get());
            clean.add(c);
        }
        offers.removeIf(o -> StationRecipe.same(o.item(), item));
        if (cents > 0 || !clean.isEmpty()) {
            ItemStack key = item.copyWithCount(1);
            key.remove(fr.pandoramc.food.Expiry.EXPIRES_AT.get());
            offers.add(new Offer(key, cents, java.util.List.copyOf(clean)));
        }
        reserveChanged();
    }

    /** Coffre de vente branché sur le générateur de la faction (dernier état connu si le générateur n'est pas chargé). */
    private boolean powered = false;

    /**
     * Chaque seconde : si le frigo du coffre de vente est allumé et que le générateur de la faction est allumé,
     * le frigo prend du courant (réglage Systèmes › PNJ) et la date de péremption de ses aliments recule.
     */
    private void fridgeTick() {
        if (getServer() == null) return;
        fr.pandoramc.generateur.GeneratorBlock.Etat etat = fr.pandoramc.generateur.Bases.etat(getServer(), config.base);
        if (etat != null) powered = etat == fr.pandoramc.generateur.GeneratorBlock.Etat.ALLUME;
        else if (!fr.pandoramc.generateur.Bases.factions(getServer()).contains(config.base)) powered = false;
        boolean on = fridgeOn && powered && !config.base.isEmpty();
        MerchantSettings.running(getUUID(), on ? config.base : null, level().getGameTime());
        if (!on) return;
        long gained = 20L * MerchantSettings.chestSlowPct() / 100;
        if (gained <= 0) return;
        for (int i = 0; i < fridge.getContainerSize(); i++) {
            ItemStack stack = fridge.getItem(i);
            Long expires = stack.isEmpty() ? null : stack.get(fr.pandoramc.food.Expiry.EXPIRES_AT.get());
            if (expires != null) stack.set(fr.pandoramc.food.Expiry.EXPIRES_AT.get(), expires + gained);
        }
    }

    /** Le coffre de vente a du courant (générateur de la faction allumé). */
    public boolean powered() {
        return powered;
    }

    /** Bénéfices des ventes, gardés dans le coffre (centimes). */
    public long coffer() {
        return coffer;
    }

    public void addCoffer(long cents) {
        if (cents > 0) coffer = Math.min(fr.pandoramc.money.Money.MAX, coffer + cents);
    }

    /** Retire les bénéfices (tout ce qui rentre sur le compte du joueur) ; renvoie le montant pris. */
    public long takeCoffer(long max) {
        long take = Math.clamp(max, 0L, coffer);
        coffer -= take;
        return take;
    }

    /** Range des items dans le coffre (trocs reçus) ; ce qui ne rentre pas tombe aux pieds du PNJ. */
    public void storeInReserve(ItemStack stack) {
        ItemStack rest = reserve.addItem(stack.copy());
        if (!rest.isEmpty()) spawnAtLocation(rest);
    }

    /**
     * Articles de la boutique : ceux de l'admin, puis (PNJ de faction) chaque item du coffre qui a un prix,
     * vendu à l'unité. {@link #refreshShop} met ensuite à jour une boutique ouverte sans changer l'ordre des articles.
     */
    public StationConfig shopConfig() {
        refreshStock();
        StationConfig shop = config.copy();
        shop.factionChoices.clear();
        refreshShop(shop, shop.recipes.size());
        return shop;
    }

    /** Met à jour le stock, le prix et le troc des articles d'une boutique ouverte et ajoute les nouveaux items du coffre. */
    public void refreshShop(StationConfig shop, int autoStart) {
        for (int i = 0; i < shop.recipes.size(); i++) {
            StationRecipe r = shop.recipes.get(i);
            if (i < autoStart) {
                r.stock = config.base.isEmpty() ? 0 : available(r);
            } else if (!r.outputs.isEmpty()) {
                Offer o = config.base.isEmpty() ? null : offerOf(r.outputs.get(0));
                applyOffer(r, o);
                r.stock = o != null && o.sold() ? available(r) : 0;
            }
        }
        if (config.base.isEmpty()) return;
        for (Lot lot : lots()) {
            Offer o = offerOf(lot.item());
            if (o == null || !o.sold()) continue;
            boolean listed = false;
            for (int i = autoStart; i < shop.recipes.size(); i++) {
                var out = shop.recipes.get(i).outputs;
                if (!out.isEmpty() && StationRecipe.same(out.get(0), lot.item())) listed = true;
            }
            if (listed) continue;
            StationRecipe r = new StationRecipe();
            r.outputs.add(lot.item().copyWithCount(1));
            applyOffer(r, o);
            r.stock = lot.count();
            shop.recipes.add(r);
        }
    }

    /** Article du coffre : son prix et, s'il y en a, les items demandés en troc. */
    private static void applyOffer(StationRecipe r, Offer o) {
        r.price = o == null ? 0 : o.price();
        r.inputs.clear();
        if (o != null) for (ItemStack t : o.troc()) r.inputs.add(t.copy());
        r.troc = !r.inputs.isEmpty();
    }

    // --- Sauvegarde ---------------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Station", config.save(registryAccess()));
        if (removedForGood) tag.putBoolean("Retire", true);
        if (!reserve.isEmpty()) tag.put("Reserve", reserve.createTag(registryAccess()));
        if (!fridge.isEmpty()) tag.put("Frigo", fridge.createTag(registryAccess()));
        if (fridgeOn) tag.putBoolean("FrigoAllume", true);
        if (coffer > 0) tag.putLong("Benefices", coffer);
        net.minecraft.nbt.ListTag priceList = new net.minecraft.nbt.ListTag();
        for (Offer o : offers) {
            CompoundTag entry = new CompoundTag();
            entry.put("Item", o.item().save(registryAccess()));
            entry.putLong("Prix", o.price());
            net.minecraft.nbt.ListTag troc = new net.minecraft.nbt.ListTag();
            for (ItemStack t : o.troc()) troc.add(t.save(registryAccess()));
            if (!troc.isEmpty()) entry.put("Troc", troc);
            priceList.add(entry);
        }
        if (!priceList.isEmpty()) tag.put("Prix", priceList);
        tag.put("Sync", sync.save());
        if (!weapon().isEmpty()) tag.put("Arme", weapon().save(registryAccess()));
        danger.save(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        config.load(tag.getCompound("Station"), registryAccess());
        removedForGood = tag.getBoolean("Retire");
        if (tag.contains("Reserve")) reserve.fromTag(tag.getList("Reserve", net.minecraft.nbt.Tag.TAG_COMPOUND), registryAccess());
        if (tag.contains("Frigo")) fridge.fromTag(tag.getList("Frigo", net.minecraft.nbt.Tag.TAG_COMPOUND), registryAccess());
        fridgeOn = tag.getBoolean("FrigoAllume");
        coffer = Math.max(0L, tag.getLong("Benefices"));
        offers.clear();
        net.minecraft.nbt.ListTag priceList = tag.getList("Prix", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < priceList.size(); i++) {
            CompoundTag entry = priceList.getCompound(i);
            ItemStack item = ItemStack.parseOptional(registryAccess(), entry.getCompound("Item"));
            long price = Math.clamp(entry.getLong("Prix"), 0L, StationRecipe.MAX_PRICE);
            java.util.List<ItemStack> troc = new java.util.ArrayList<>();
            net.minecraft.nbt.ListTag trocList = entry.getList("Troc", net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int k = 0; k < trocList.size() && troc.size() < MAX_TROC; k++) {
                ItemStack t = ItemStack.parseOptional(registryAccess(), trocList.getCompound(k));
                if (!t.isEmpty()) troc.add(t);
            }
            if (item.isEmpty() || (price <= 0 && troc.isEmpty())) continue;
            offers.add(new Offer(item, price, java.util.List.copyOf(troc)));
        }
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
        entityData.set(WEAPON, tag.contains("Arme") ? ItemStack.parseOptional(registryAccess(), tag.getCompound("Arme")) : ItemStack.EMPTY);
        danger.load(tag);
        // Sauvegardé au milieu de l'encaissement : il ne garde pas le billet ou la monnaie en main.
        var hand = getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        if (hand.is(net.minecraft.world.item.Items.PAPER) || hand.is(net.minecraft.world.item.Items.GOLD_NUGGET)) {
            setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.item.ItemStack.EMPTY);
        }
    }

    /** Arme qu'il sort pour se défendre (vide = à mains nues). */
    public ItemStack weapon() {
        return entityData.get(WEAPON);
    }

    /** Place et orientation où il réapparaît (sa place d'origine s'il est mort en fuyant ou en se battant). */
    net.minecraft.core.BlockPos homePos() {
        return danger.homePos();
    }

    float homeYaw() {
        return danger.homeYaw();
    }

    MerchantDanger danger() {
        return danger;
    }

    /** Index de l'emplacement « Arme » dans l'onglet Tenue (après les 4 emplacements de vêtements). */
    public static final int WEAPON_SLOT = 4;

    /** Emplacements de tenue, dans l'ordre de l'écran admin : tête, haut, bas, chaussures. */
    public static final net.minecraft.world.entity.EquipmentSlot[] OUTFIT_SLOTS = {
            net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
            net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};

    /**
     * Habille le PNJ (menu admin) : met l'item dans l'emplacement, ou l'enlève avec minecraft:air.
     * Seuls les vêtements et armures qui vont à cet emplacement sont acceptés. Rien ne tombe à sa mort.
     */
    public void dress(int slotIndex, net.minecraft.resources.ResourceLocation id) {
        if (slotIndex == WEAPON_SLOT) {
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id);
            if (item != net.minecraft.world.item.Items.AIR && !MerchantDanger.weapon(item)) return;
            ItemStack old = weapon();
            entityData.set(WEAPON, item == net.minecraft.world.item.Items.AIR ? ItemStack.EMPTY : new ItemStack(item));
            // En plein combat : l'arme en main change aussi.
            ItemStack hand = getItemBySlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND);
            if (!old.isEmpty() && ItemStack.isSameItem(hand, old)) {
                setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, weapon().copy());
            }
            markChanged();
            return;
        }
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
