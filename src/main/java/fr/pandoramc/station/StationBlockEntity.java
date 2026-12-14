package fr.pandoramc.station;

import java.util.List;

import fr.pandoramc.sync.GameDataSync;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Une station posée dans le monde : ses recettes et ses emplacements
 * (9 entrées + 9 sorties). Elle transforme les items même menu fermé.
 * Une recette avec mini-jeu (QTE) attend qu'un joueur le réussisse avant de démarrer.
 * Tout est sauvegardé avec le monde.
 */
public class StationBlockEntity extends BlockEntity implements RecipeHost {
    public static final int INPUTS = 9;
    public static final int FIRST_OUTPUT = INPUTS;
    public static final int SLOTS = INPUTS + 9;
    /** Version de la disposition des emplacements (1 = 4 + 4, avant la v0.1.12). */
    private static final int LAYOUT = 2;

    public final StationConfig config = new StationConfig("Station");
    private final SyncState sync = new SyncState();
    public final SimpleContainer inventory = new SimpleContainer(SLOTS) {
        @Override
        public void setChanged() {
            super.setChanged();
            StationBlockEntity.this.setChanged();
        }
    };

    /** Recette en cours (-1 = aucune) et avancement en ticks. */
    private int activeRecipe = -1;
    private int progress = 0;
    /** Recette à mini-jeu réussi, autorisée à démarrer (-1 = aucune). */
    private int approved = -1;
    /** Recette à mini-jeu prête mais pas encore réussie (-1 = aucune). */
    private int waiting = -1;

    /** Valeurs envoyées au menu : avancement (0-100), recette en cours (+1), recette en attente de QTE (+1). */
    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            if (index == 0) {
                if (activeRecipe < 0 || activeRecipe >= config.recipes.size()) return 0;
                return progress * 100 / config.recipes.get(activeRecipe).ticks();
            }
            return index == 1 ? activeRecipe + 1 : waiting + 1;
        }

        @Override
        public void set(int index, int value) {}

        @Override
        public int getCount() {
            return 3;
        }
    };

    public StationBlockEntity(BlockPos pos, BlockState state) {
        super(StationRegistry.STATION_BE.get(), pos, state);
    }

    // --- RecipeHost -------------------------------------------------------------------

    @Override
    public StationConfig config() {
        return config;
    }

    @Override
    public void markChanged() {
        activeRecipe = -1;
        progress = 0;
        approved = -1;
        waiting = -1;
        setChanged();
        GameDataSync.changed(this);
    }

    @Override
    public boolean isMachine() {
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        return !isRemoved() && player.distanceToSqr(Vec3.atCenterOf(worldPosition)) <= 64.0;
    }

    @Override
    public void rename(String name) {
        config.name = StationConfig.cleanName(name, "Station");
        setChanged();
        GameDataSync.changed(this);
    }

    // --- Synchronisation avec la plateforme ---------------------------------------------

    @Override
    public SyncState sync() {
        return sync;
    }

    @Override
    public String syncType() {
        return "machine";
    }

    @Override
    public String where() {
        String dim = level != null ? level.dimension().location().toString() : "?";
        return dim + " " + worldPosition.getX() + " " + worldPosition.getY() + " " + worldPosition.getZ();
    }

    @Override
    public void applyRemote(StationConfig remote) {
        config.name = remote.name;
        config.recipes.clear();
        config.recipes.addAll(remote.recipes);
        activeRecipe = -1;
        progress = 0;
        approved = -1;
        waiting = -1;
        setChanged();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) GameDataSync.register(this);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level != null && !level.isClientSide) GameDataSync.unregister(this);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) GameDataSync.unregister(this);
    }

    // --- Fonctionnement de la machine ---------------------------------------------------

    public static void serverTick(Level level, BlockPos pos, BlockState state, StationBlockEntity station) {
        station.tick();
    }

    private void tick() {
        if (inputs().stream().allMatch(ItemStack::isEmpty)) {
            activeRecipe = -1;
            progress = 0;
            waiting = -1;
            return;
        }
        if (activeRecipe < 0 || !canRun(activeRecipe)) {
            activeRecipe = findRecipe();
            progress = 0;
            if (activeRecipe < 0) {
                waiting = findWaiting();
                return;
            }
        }
        waiting = -1;
        StationRecipe recipe = config.recipes.get(activeRecipe);
        progress++;
        if (progress >= recipe.ticks()) {
            StationRecipe.consume(recipe.inputs, inputs());
            StationRecipe.insertAll(recipe.outputs, outputs(), false);
            inventory.setChanged();
            if (activeRecipe == approved) approved = -1;
            activeRecipe = -1;
            progress = 0;
            if (level != null) {
                level.playSound(null, worldPosition, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.4F, 1.4F);
            }
        }
    }

    /** Recette à mini-jeu qui attend qu'un joueur le réussisse (-1 = aucune). */
    public int waitingQte() {
        return waiting;
    }

    /** Le joueur a réussi le mini-jeu : la recette démarre. */
    public void qteSucceeded(int index) {
        if (index != waiting || !canRun(index)) return;
        approved = index;
        waiting = -1;
        activeRecipe = index;
        progress = 0;
        setChanged();
    }

    /** Le joueur a raté le mini-jeu : les ingrédients sont perdus. */
    public void qteFailed(int index) {
        if (index < 0 || index >= config.recipes.size()) return;
        StationRecipe recipe = config.recipes.get(index);
        if (!StationRecipe.canAfford(recipe.inputs, inputs())) return;
        StationRecipe.consume(recipe.inputs, inputs());
        inventory.setChanged();
        waiting = -1;
    }

    private List<ItemStack> inputs() {
        return inventory.getItems().subList(0, FIRST_OUTPUT);
    }

    private List<ItemStack> outputs() {
        return inventory.getItems().subList(FIRST_OUTPUT, SLOTS);
    }

    /** Première recette réalisable sans mini-jeu (ou dont le mini-jeu est réussi). */
    private int findRecipe() {
        for (int i = 0; i < config.recipes.size(); i++) {
            StationRecipe recipe = config.recipes.get(i);
            if ((recipe.qte == StationRecipe.QTE_NONE || i == approved) && canRun(i)) return i;
        }
        return -1;
    }

    private int findWaiting() {
        for (int i = 0; i < config.recipes.size(); i++) {
            if (config.recipes.get(i).qte != StationRecipe.QTE_NONE && canRun(i)) return i;
        }
        return -1;
    }

    private boolean canRun(int index) {
        if (index >= config.recipes.size()) return false;
        StationRecipe recipe = config.recipes.get(index);
        return recipe.isUsableByMachine()
                && StationRecipe.canAfford(recipe.inputs, inputs())
                && StationRecipe.insertAll(recipe.outputs, outputs(), true);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Station", config.save(registries));
        CompoundTag items = new CompoundTag();
        ContainerHelper.saveAllItems(items, inventory.getItems(), registries);
        tag.put("Inventory", items);
        tag.putInt("Active", activeRecipe);
        tag.putInt("Progress", progress);
        tag.putInt("Approved", approved);
        tag.putInt("Layout", LAYOUT);
        tag.put("Sync", sync.save());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        config.load(tag.getCompound("Station"), registries);
        inventory.clearContent();
        ContainerHelper.loadAllItems(tag.getCompound("Inventory"), inventory.getItems(), registries);
        if (tag.getInt("Layout") < LAYOUT) {
            // Ancienne disposition : 4 entrées (0-3) puis 4 sorties (4-7).
            for (int i = 0; i < 4; i++) {
                inventory.getItems().set(FIRST_OUTPUT + i, inventory.getItems().get(4 + i));
                inventory.getItems().set(4 + i, ItemStack.EMPTY);
            }
        }
        activeRecipe = tag.contains("Active") ? tag.getInt("Active") : -1;
        if (activeRecipe >= config.recipes.size()) activeRecipe = -1;
        progress = tag.getInt("Progress");
        approved = tag.contains("Approved") ? tag.getInt("Approved") : -1;
        sync.load(tag.getCompound("Sync"));
    }
}
