package fr.pandoramc.station;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Menu de configuration d'une station (réservé aux OP).
 * Les 4 emplacements « fantômes » (3 entrées + 1 sortie) copient l'item qu'on y pose
 * sans le consommer : l'admin peut donc définir les recettes avec n'importe quel item.
 */
public class StationEditMenu extends AbstractContainerMenu {
    public static final int GHOST_SLOTS = StationRecipe.INPUTS + 1;

    // Boutons (envoyés au serveur par clickMenuButton).
    public static final int BUTTON_PREVIOUS = 0;
    public static final int BUTTON_NEXT = 1;
    public static final int BUTTON_MODE = 2;
    public static final int BUTTON_CLEAR = 3;
    public static final int BUTTON_TIME_MINUS_10 = 10;
    public static final int BUTTON_TIME_MINUS_1 = 11;
    public static final int BUTTON_TIME_PLUS_1 = 12;
    public static final int BUTTON_TIME_PLUS_10 = 13;

    // Positions dans l'écran (partagées avec StationEditScreen).
    public static final int GHOST_X = 30;
    public static final int GHOST_Y = 66;
    public static final int OUTPUT_X = 122;
    public static final int INV_X = 24;
    public static final int INV_Y = 140;

    /** Nom de la station au moment de l'ouverture (côté client, pour le champ de texte). */
    public final String initialName;
    private final StationBlockEntity station; // null côté client
    private final Container ghost;
    private final ContainerData data;
    private final ContainerLevelAccess access;
    private int page = 0;

    /** Côté client. */
    public StationEditMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, null, readName(buf), new SimpleContainer(GHOST_SLOTS), new SimpleContainerData(3),
                ContainerLevelAccess.NULL);
    }

    /** Côté serveur. */
    public StationEditMenu(int id, Inventory inventory, StationBlockEntity station) {
        this(id, inventory, station, station.config.name, null, null,
                ContainerLevelAccess.create(station.getLevel(), station.getBlockPos()));
    }

    private StationEditMenu(int id, Inventory inventory, StationBlockEntity station, String name, Container ghost,
                            ContainerData data, ContainerLevelAccess access) {
        super(StationRegistry.STATION_EDIT_MENU.get(), id);
        this.station = station;
        this.initialName = name;
        this.access = access;
        this.ghost = ghost != null ? ghost : new RecipeView();
        this.data = data != null ? data : new ContainerData() {
            @Override
            public int get(int index) {
                return switch (index) {
                    case 0 -> page;
                    case 1 -> recipe().seconds;
                    default -> StationEditMenu.this.station.config.mode;
                };
            }

            @Override
            public void set(int index, int value) {}

            @Override
            public int getCount() {
                return 3;
            }
        };

        for (int i = 0; i < StationRecipe.INPUTS; i++) {
            addSlot(new GhostSlot(this.ghost, i, GHOST_X + i * 18, GHOST_Y));
        }
        addSlot(new GhostSlot(this.ghost, StationRecipe.INPUTS, OUTPUT_X, GHOST_Y));

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, INV_X + col * 18, INV_Y + 58));
        }
        addDataSlots(this.data);
    }

    private static String readName(RegistryFriendlyByteBuf buf) {
        buf.readBlockPos();
        return StationConfig.read(buf).name;
    }

    public int page() {
        return data.get(0);
    }

    public int seconds() {
        return data.get(1);
    }

    public boolean isMachine() {
        return data.get(2) == StationConfig.MODE_MACHINE;
    }

    private StationRecipe recipe() {
        return station.config.recipes.get(page);
    }

    /** Renomme la station (appelé par le paquet envoyé quand l'écran se ferme). */
    public void rename(String name) {
        if (station == null) return;
        String clean = name.strip();
        if (clean.isEmpty()) clean = "Station";
        if (clean.length() > StationConfig.MAX_NAME_LENGTH) clean = clean.substring(0, StationConfig.MAX_NAME_LENGTH);
        station.config.name = clean;
        station.setChanged();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (station == null || !player.hasPermissions(2)) return false;
        StationRecipe recipe = recipe();
        switch (id) {
            case BUTTON_PREVIOUS -> page = (page + StationConfig.MAX_RECIPES - 1) % StationConfig.MAX_RECIPES;
            case BUTTON_NEXT -> page = (page + 1) % StationConfig.MAX_RECIPES;
            case BUTTON_MODE -> station.config.mode = station.config.isMachine()
                    ? StationConfig.MODE_TRADE : StationConfig.MODE_MACHINE;
            case BUTTON_CLEAR -> recipe.clear();
            case BUTTON_TIME_MINUS_10 -> recipe.seconds -= 10;
            case BUTTON_TIME_MINUS_1 -> recipe.seconds -= 1;
            case BUTTON_TIME_PLUS_1 -> recipe.seconds += 1;
            case BUTTON_TIME_PLUS_10 -> recipe.seconds += 10;
            default -> {
                return false;
            }
        }
        recipe.seconds = Math.clamp(recipe.seconds, 0, StationRecipe.MAX_SECONDS);
        station.setChanged();
        return true;
    }

    /**
     * Clic sur un emplacement fantôme :
     * clic gauche avec un item = copie la pile, clic droit avec un item = +1,
     * clic gauche main vide = vide l'emplacement, clic droit main vide = -1.
     */
    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (slotId < 0 || slotId >= GHOST_SLOTS) {
            super.clicked(slotId, button, clickType, player);
            return;
        }
        if (!player.hasPermissions(2)) return;
        Slot slot = slots.get(slotId);
        ItemStack current = slot.getItem();
        ItemStack carried = getCarried();
        if (clickType == ClickType.QUICK_MOVE) {
            slot.set(ItemStack.EMPTY);
        } else if (clickType == ClickType.PICKUP) {
            if (!carried.isEmpty()) {
                if (button == 0) {
                    slot.set(carried.copy());
                } else if (ItemStack.isSameItemSameComponents(current, carried)) {
                    slot.set(current.copyWithCount(Math.min(current.getCount() + 1, current.getMaxStackSize())));
                } else {
                    slot.set(carried.copyWithCount(1));
                }
            } else if (button == 0) {
                slot.set(ItemStack.EMPTY);
            } else if (!current.isEmpty()) {
                slot.set(current.copyWithCount(current.getCount() - 1));
            }
        }
    }

    /** Maj + clic sur un item de l'inventaire : le copie dans la première entrée libre. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < GHOST_SLOTS || !player.hasPermissions(2)) return ItemStack.EMPTY;
        ItemStack stack = slots.get(index).getItem();
        if (stack.isEmpty()) return ItemStack.EMPTY;
        for (int i = 0; i < StationRecipe.INPUTS; i++) {
            if (!slots.get(i).hasItem()) {
                slots.get(i).set(stack.copy());
                break;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return !(slot instanceof GhostSlot);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return !(slot instanceof GhostSlot);
    }

    @Override
    public boolean stillValid(Player player) {
        return player.hasPermissions(2) && stillValid(access, player, StationRegistry.STATION.get());
    }

    private static class GhostSlot extends Slot {
        GhostSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 99;
        }
    }

    /** Côté serveur : les 4 emplacements fantômes lisent et écrivent la recette affichée. */
    private class RecipeView implements Container {
        @Override
        public int getContainerSize() {
            return GHOST_SLOTS;
        }

        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public ItemStack getItem(int slot) {
            StationRecipe recipe = recipe();
            return slot < StationRecipe.INPUTS ? recipe.inputs[slot] : recipe.output;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            StationRecipe recipe = recipe();
            if (slot < StationRecipe.INPUTS) recipe.inputs[slot] = stack;
            else recipe.output = stack;
            setChanged();
        }

        @Override
        public void setChanged() {
            station.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {}
    }
}
