package fr.pandoramc.station;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Menu de configuration (réservé aux OP) d'une station ou d'un PNJ marchand.
 * Les 8 emplacements « fantômes » (4 entrées + 4 sorties) copient l'item qu'on y pose
 * sans le consommer. Le nombre de recettes n'est pas limité : « > » après la dernière
 * ouvre une recette vide, qui est créée dès qu'on y pose un item.
 */
public class EditMenu extends BaseMenu implements ConfigMenu {
    public static final int GHOST_SLOTS = StationRecipe.INPUTS + StationRecipe.OUTPUTS;

    // Boutons (envoyés au serveur par clickMenuButton).
    public static final int BUTTON_PREVIOUS = 0;
    public static final int BUTTON_NEXT = 1;
    public static final int BUTTON_DELETE = 2;
    public static final int BUTTON_SKIN_PREVIOUS = 3;
    public static final int BUTTON_SKIN_NEXT = 4;
    public static final int BUTTON_ADD = 5;
    /** 1000 + n : sélectionne la recette n dans la liste. */
    public static final int BUTTON_SELECT = 1000;
    /** 10 à 15 : -60, -10, -1, +1, +10, +60 secondes. */
    public static final int BUTTON_TIME = 10;
    public static final int[] TIME_STEPS = {-60, -10, -1, 1, 10, 60};

    // Positions dans l'écran (partagées avec EditScreen) : liste à gauche, éditeur à droite.
    public static final int EDITOR_X = 182;
    public static final int INPUT_X = EDITOR_X + 16;
    public static final int OUTPUT_X = EDITOR_X + 142;
    public static final int GHOST_Y = 80;
    public static final int INV_X = EDITOR_X + 34;
    public static final int INV_Y = 146;

    private static final int FLAG_MACHINE = 1;
    private static final int FLAG_SKIN = 2;

    private final RecipeHost host; // null côté client
    private final ServerPlayer viewer; // null côté client
    /** Les recettes ont changé : à renvoyer au client pour mettre la liste à jour. */
    private boolean dirty = false;
    private final ContainerData data;
    private StationConfig clientConfig = new StationConfig("");
    private int page = 0;

    /** Ouvre le menu de configuration pour un OP. */
    public static void open(ServerPlayer player, RecipeHost host) {
        String what = host.isMachine() ? "la station" : "le PNJ";
        StationNetwork.open(player, new SimpleMenuProvider(
                (id, inventory, p) -> new EditMenu(id, inventory, host),
                Component.literal("Configurer " + what)), host.config());
    }

    /** Côté client. */
    public EditMenu(int id, Inventory inventory) {
        this(id, inventory, null, new SimpleContainer(GHOST_SLOTS), new SimpleContainerData(5));
    }

    /** Côté serveur. */
    public EditMenu(int id, Inventory inventory, RecipeHost host) {
        this(id, inventory, host, null, null);
    }

    private EditMenu(int id, Inventory inventory, RecipeHost host, Container ghost, ContainerData data) {
        super(StationRegistry.EDIT_MENU.get(), id);
        this.host = host;
        this.viewer = host != null && inventory.player instanceof ServerPlayer serverPlayer ? serverPlayer : null;
        Container slotsContainer = ghost != null ? ghost : new RecipeView();
        this.data = data != null ? data : new ContainerData() {
            @Override
            public int get(int index) {
                return switch (index) {
                    case 0 -> page;
                    case 1 -> page < recipes() ? EditMenu.this.host.config().recipes.get(page).seconds : 0;
                    case 2 -> recipes();
                    case 3 -> (EditMenu.this.host.isMachine() ? FLAG_MACHINE : 0)
                            | (EditMenu.this.host.hasSkin() ? FLAG_SKIN : 0);
                    default -> EditMenu.this.host.skin();
                };
            }

            @Override
            public void set(int index, int value) {}

            @Override
            public int getCount() {
                return 5;
            }
        };

        for (int i = 0; i < StationRecipe.INPUTS; i++) {
            addSlot(new GhostSlot(slotsContainer, i, INPUT_X + i * 18, GHOST_Y));
        }
        for (int i = 0; i < StationRecipe.OUTPUTS; i++) {
            addSlot(new GhostSlot(slotsContainer, StationRecipe.INPUTS + i, OUTPUT_X + i * 18, GHOST_Y));
        }
        addPlayerInventory(inventory, INV_X, INV_Y);
        addDataSlots(this.data);
    }

    // --- Valeurs lues par l'écran -------------------------------------------------------

    public int page() {
        return data.get(0);
    }

    public int seconds() {
        return data.get(1);
    }

    public int recipeCount() {
        return data.get(2);
    }

    public boolean isMachine() {
        return (data.get(3) & FLAG_MACHINE) != 0;
    }

    public boolean hasSkin() {
        return (data.get(3) & FLAG_SKIN) != 0;
    }

    public int skin() {
        return data.get(4);
    }

    @Override
    public StationConfig config() {
        return host != null ? host.config() : clientConfig;
    }

    @Override
    public void receiveConfig(StationConfig config) {
        this.clientConfig = config;
    }

    // --- Actions (côté serveur) ---------------------------------------------------------

    private int recipes() {
        return host.config().recipes.size();
    }

    /** Recette affichée ; la crée si on est sur la page « nouvelle recette ». */
    private StationRecipe recipe(boolean create) {
        var list = host.config().recipes;
        if (page < list.size()) return list.get(page);
        if (!create) return null;
        StationRecipe recipe = new StationRecipe();
        list.add(recipe);
        page = list.size() - 1;
        return recipe;
    }

    public void rename(String name) {
        if (host != null) host.rename(name);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (host == null || !player.hasPermissions(2)) return false;
        int count = recipes();
        if (id == BUTTON_PREVIOUS) {
            page = page == 0 ? count : page - 1;
        } else if (id == BUTTON_NEXT) {
            page = page >= count ? 0 : page + 1;
        } else if (id == BUTTON_ADD) {
            host.config().recipes.add(new StationRecipe());
            page = recipes() - 1;
        } else if (id >= BUTTON_SELECT) {
            page = Math.min(id - BUTTON_SELECT, count);
        } else if (id == BUTTON_DELETE) {
            if (page < count) host.config().recipes.remove(page);
            page = Math.min(page, recipes());
        } else if (id == BUTTON_SKIN_PREVIOUS || id == BUTTON_SKIN_NEXT) {
            host.cycleSkin(id == BUTTON_SKIN_NEXT ? 1 : -1);
        } else if (id >= BUTTON_TIME && id < BUTTON_TIME + TIME_STEPS.length) {
            StationRecipe recipe = recipe(true);
            recipe.seconds = Math.clamp(recipe.seconds + TIME_STEPS[id - BUTTON_TIME], 0, StationRecipe.MAX_SECONDS);
        } else {
            return false;
        }
        changed();
        return true;
    }

    private void changed() {
        host.markChanged();
        dirty = true;
    }

    /** Appelé à chaque tick côté serveur : renvoie la liste des recettes si elle a changé. */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (dirty && viewer != null) {
            dirty = false;
            StationNetwork.sendRecipes(viewer, containerId, host.config());
        }
    }

    /** À la fermeture : on retire les recettes restées vides. */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (host != null && host.config().recipes.removeIf(StationRecipe::isBlank)) host.markChanged();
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
                    slot.set(current.copyWithCount(Math.min(current.getCount() + 1, 99)));
                } else {
                    slot.set(carried.copyWithCount(1));
                }
            } else if (button == 0) {
                slot.set(ItemStack.EMPTY);
            } else if (!current.isEmpty()) {
                slot.set(current.getCount() > 1 ? current.copyWithCount(current.getCount() - 1) : ItemStack.EMPTY);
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
        return player.hasPermissions(2) && (host == null || host.stillValid(player));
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

    /** Côté serveur : les 8 emplacements fantômes lisent et écrivent la recette affichée. */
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
            StationRecipe recipe = recipe(false);
            if (recipe == null) return ItemStack.EMPTY;
            return slot < StationRecipe.INPUTS ? recipe.inputs[slot] : recipe.outputs[slot - StationRecipe.INPUTS];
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
            StationRecipe recipe = recipe(!stack.isEmpty());
            if (recipe == null) return;
            if (slot < StationRecipe.INPUTS) recipe.inputs[slot] = stack;
            else recipe.outputs[slot - StationRecipe.INPUTS] = stack;
        }

        @Override
        public void setChanged() {
            changed();
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {}
    }
}
