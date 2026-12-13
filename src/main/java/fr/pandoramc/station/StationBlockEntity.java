package fr.pandoramc.station;

import java.util.List;

import fr.pandoramc.sync.GameDataSync;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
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
 * (4 entrées + 4 sorties). Elle transforme les items même menu fermé.
 * Tout est sauvegardé avec le monde.
 */
public class StationBlockEntity extends BlockEntity implements RecipeHost {
    public static final int FIRST_OUTPUT = StationRecipe.INPUTS;
    public static final int SLOTS = StationRecipe.INPUTS + StationRecipe.OUTPUTS;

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

    /** Valeurs envoyées au menu : avancement (0-100) et recette en cours (+1). */
    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            if (index == 0) {
                if (activeRecipe < 0 || activeRecipe >= config.recipes.size()) return 0;
                return progress * 100 / config.recipes.get(activeRecipe).ticks();
            }
            return activeRecipe + 1;
        }

        @Override
        public void set(int index, int value) {}

        @Override
        public int getCount() {
            return 2;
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
    public void applyRemote(StationConfig remote, int skin) {
        config.name = remote.name;
        config.recipes.clear();
        config.recipes.addAll(remote.recipes);
        activeRecipe = -1;
        progress = 0;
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
            return;
        }
        if (activeRecipe < 0 || !canRun(activeRecipe)) {
            activeRecipe = findRecipe();
            progress = 0;
            if (activeRecipe < 0) return;
        }
        StationRecipe recipe = config.recipes.get(activeRecipe);
        progress++;
        if (progress >= recipe.ticks()) {
            StationRecipe.consume(recipe.inputList(), inputs());
            StationRecipe.insertAll(recipe.outputList(), outputs(), false);
            inventory.setChanged();
            activeRecipe = -1;
            progress = 0;
        }
    }

    private List<ItemStack> inputs() {
        return inventory.getItems().subList(0, FIRST_OUTPUT);
    }

    private List<ItemStack> outputs() {
        return inventory.getItems().subList(FIRST_OUTPUT, SLOTS);
    }

    private int findRecipe() {
        for (int i = 0; i < config.recipes.size(); i++) {
            if (canRun(i)) return i;
        }
        return -1;
    }

    private boolean canRun(int index) {
        if (index >= config.recipes.size()) return false;
        StationRecipe recipe = config.recipes.get(index);
        return recipe.isUsableByMachine()
                && StationRecipe.canAfford(recipe.inputList(), inputs())
                && StationRecipe.insertAll(recipe.outputList(), outputs(), true);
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
        tag.put("Sync", sync.save());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        config.load(tag.getCompound("Station"), registries);
        inventory.clearContent();
        ContainerHelper.loadAllItems(tag.getCompound("Inventory"), inventory.getItems(), registries);
        activeRecipe = tag.contains("Active") ? tag.getInt("Active") : -1;
        if (activeRecipe >= config.recipes.size()) activeRecipe = -1;
        progress = tag.getInt("Progress");
        sync.load(tag.getCompound("Sync"));
    }
}
