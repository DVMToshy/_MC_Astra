package fr.pandoramc.station;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Menu joueur d'une station : 4 entrées, 4 sorties, avancement, liste des recettes. */
public class MachineMenu extends BaseMenu implements ConfigMenu {
    private static final int PLAYER_START = StationBlockEntity.SLOTS;
    private static final int PLAYER_END = PLAYER_START + 36;

    // Positions dans l'écran (partagées avec MachineScreen).
    public static final int INPUT_X = 34;
    public static final int OUTPUT_X = 124;
    public static final int MACHINE_Y = 20;
    public static final int INV_X = 34;
    public static final int INV_Y = 146;

    private StationConfig config;
    private final StationBlockEntity station; // null côté client
    private final ContainerData data;

    /** Côté client : les recettes arrivent ensuite par paquet. */
    public MachineMenu(int id, Inventory inventory) {
        this(id, inventory, null, new StationConfig("Station"), new SimpleContainer(StationBlockEntity.SLOTS),
                new SimpleContainerData(2));
    }

    /** Côté serveur. */
    public MachineMenu(int id, Inventory inventory, StationBlockEntity station) {
        this(id, inventory, station, station.config, station.inventory, station.dataAccess);
    }

    private MachineMenu(int id, Inventory inventory, StationBlockEntity station, StationConfig config,
                        Container machine, ContainerData data) {
        super(StationRegistry.MACHINE_MENU.get(), id);
        this.station = station;
        this.config = config;
        this.data = data;

        for (int i = 0; i < StationRecipe.INPUTS; i++) {
            addSlot(new Slot(machine, i, INPUT_X + (i % 2) * 18, MACHINE_Y + (i / 2) * 18));
        }
        for (int i = 0; i < StationRecipe.OUTPUTS; i++) {
            addSlot(new Slot(machine, StationBlockEntity.FIRST_OUTPUT + i,
                    OUTPUT_X + (i % 2) * 18, MACHINE_Y + (i / 2) * 18) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return false;
                }
            });
        }
        addPlayerInventory(inventory, INV_X, INV_Y);
        addDataSlots(data);
    }

    @Override
    public StationConfig config() {
        return config;
    }

    @Override
    public void receiveConfig(StationConfig config) {
        this.config = config;
    }

    /** Avancement de la transformation en cours, de 0 à 100. */
    public int progress() {
        return data.get(0);
    }

    /** Index de la recette en cours (-1 = aucune). */
    public int activeRecipe() {
        return data.get(1) - 1;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index < PLAYER_START) {
            if (!moveItemStackTo(stack, PLAYER_START, PLAYER_END, true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, 0, StationRecipe.INPUTS, false)) {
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
        return station == null || station.stillValid(player);
    }
}
