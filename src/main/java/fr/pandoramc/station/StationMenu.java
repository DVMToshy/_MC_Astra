package fr.pandoramc.station;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Menu qu'un joueur ouvre en cliquant sur une station.
 * Mode Échange : liste d'offres, un clic paie avec l'inventaire et donne l'item.
 * Mode Machine : 3 emplacements d'entrée, 1 de sortie, barre de progression.
 */
public class StationMenu extends AbstractContainerMenu {
    public static final int MACHINE_SLOTS = StationRecipe.INPUTS + 1;
    private static final int PLAYER_START = MACHINE_SLOTS;
    private static final int PLAYER_END = PLAYER_START + 36;

    // Positions dans l'écran (partagées avec StationScreen).
    public static final int INPUT_X = 122;
    public static final int MACHINE_Y = 32;
    public static final int OUTPUT_X = 212;
    public static final int INV_X = 116;
    public static final int INV_Y = 104;

    public final StationConfig config;
    public final Inventory playerInventory;
    private final ContainerData data;
    private final ContainerLevelAccess access;
    private final BlockPos pos;

    /** Côté client : les données arrivent du serveur. */
    public StationMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, buf.readBlockPos(), StationConfig.read(buf), new SimpleContainer(MACHINE_SLOTS),
                new SimpleContainerData(2), ContainerLevelAccess.NULL);
    }

    /** Côté serveur : on travaille directement sur la station du monde. */
    public StationMenu(int id, Inventory inventory, StationBlockEntity station) {
        this(id, inventory, station.getBlockPos(), station.config, station.inventory, station.dataAccess,
                ContainerLevelAccess.create(station.getLevel(), station.getBlockPos()));
    }

    private StationMenu(int id, Inventory inventory, BlockPos pos, StationConfig config, Container machine,
                        ContainerData data, ContainerLevelAccess access) {
        super(StationRegistry.STATION_MENU.get(), id);
        this.config = config;
        this.playerInventory = inventory;
        this.data = data;
        this.access = access;
        this.pos = pos;

        for (int i = 0; i < StationRecipe.INPUTS; i++) {
            addSlot(new MachineSlot(machine, i, INPUT_X + i * 18, MACHINE_Y, true));
        }
        addSlot(new MachineSlot(machine, StationBlockEntity.OUTPUT_SLOT, OUTPUT_X, MACHINE_Y, false));

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, INV_X + col * 18, INV_Y + 58));
        }
        addDataSlots(data);
    }

    /** Avancement de la transformation en cours, de 0 à 100. */
    public int progress() {
        return data.get(0);
    }

    /** Index de la recette en cours (-1 = aucune). */
    public int activeRecipe() {
        return data.get(1) - 1;
    }

    public boolean canAfford(StationRecipe recipe) {
        return StationRecipe.canAfford(recipe.inputList(), playerInventory.items);
    }

    /** Appelé quand le joueur clique une offre (mode Échange). Exécuté côté serveur. */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (config.isMachine() || id < 0 || id >= config.recipes.size()) return false;
        StationRecipe recipe = config.recipes.get(id);
        if (!recipe.isUsable()) return false;
        if (!canAfford(recipe)) {
            player.displayClientMessage(Component.literal("Il te manque des items pour cet échange."), true);
            return false;
        }
        StationRecipe.consume(recipe.inputList(), playerInventory.items);
        ItemStack reward = recipe.output.copy();
        if (!playerInventory.add(reward)) player.drop(reward, false);
        player.level().playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 1.0F);
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index < PLAYER_START) {
            if (!moveItemStackTo(stack, PLAYER_START, PLAYER_END, true)) return ItemStack.EMPTY;
        } else if (config.isMachine()) {
            if (!moveItemStackTo(stack, 0, StationRecipe.INPUTS, false)) return ItemStack.EMPTY;
        } else {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        if (stack.getCount() == original.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, StationRegistry.STATION.get());
    }

    /** Emplacement de la machine, caché en mode Échange. */
    private class MachineSlot extends Slot {
        private final boolean input;

        MachineSlot(Container container, int index, int x, int y, boolean input) {
            super(container, index, x, y);
            this.input = input;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return input && config.isMachine();
        }

        @Override
        public boolean mayPickup(Player player) {
            return config.isMachine();
        }

        @Override
        public boolean isActive() {
            return config.isMachine();
        }
    }
}
