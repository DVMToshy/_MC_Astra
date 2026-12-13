package fr.pandoramc.station;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Données d'une station posée dans le monde : sa configuration et, en mode Machine,
 * ses 3 emplacements d'entrée + 1 de sortie. Tout est sauvegardé avec le monde.
 */
public class StationBlockEntity extends BlockEntity {
    public static final int OUTPUT_SLOT = StationRecipe.INPUTS;

    public final StationConfig config = new StationConfig();
    public final SimpleContainer inventory = new SimpleContainer(StationRecipe.INPUTS + 1) {
        @Override
        public void setChanged() {
            super.setChanged();
            StationBlockEntity.this.setChanged();
        }
    };

    /** Recette en cours de transformation (-1 = aucune) et avancement en ticks. */
    private int activeRecipe = -1;
    private int progress = 0;

    /** Valeurs envoyées au menu pour afficher la barre de progression. */
    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            if (index == 0) {
                if (activeRecipe < 0) return 0;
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

    public static void serverTick(Level level, BlockPos pos, BlockState state, StationBlockEntity station) {
        station.tick();
    }

    private void tick() {
        if (!config.isMachine()) {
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
            ItemStack out = inventory.getItem(OUTPUT_SLOT);
            if (out.isEmpty()) {
                inventory.setItem(OUTPUT_SLOT, recipe.output.copy());
            } else {
                out.grow(recipe.output.getCount());
            }
            inventory.setChanged();
            activeRecipe = -1;
            progress = 0;
        }
    }

    private List<ItemStack> inputs() {
        return inventory.getItems().subList(0, StationRecipe.INPUTS);
    }

    private int findRecipe() {
        for (int i = 0; i < config.recipes.size(); i++) {
            if (canRun(i)) return i;
        }
        return -1;
    }

    private boolean canRun(int index) {
        StationRecipe recipe = config.recipes.get(index);
        if (!recipe.isUsableByMachine() || !StationRecipe.canAfford(recipe.inputList(), inputs())) return false;
        ItemStack out = inventory.getItem(OUTPUT_SLOT);
        return out.isEmpty() || (ItemStack.isSameItemSameComponents(out, recipe.output)
                && out.getCount() + recipe.output.getCount() <= out.getMaxStackSize());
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
    }
}
