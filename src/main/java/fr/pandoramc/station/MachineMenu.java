package fr.pandoramc.station;

import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Menu joueur d'une station : 9 entrées, 9 sorties, avancement, liste des recettes
 * et mini-jeux (QTE) pour les recettes qui en ont un.
 */
public class MachineMenu extends BaseMenu implements ConfigMenu {
    private static final int PLAYER_START = StationBlockEntity.SLOTS;
    private static final int PLAYER_END = PLAYER_START + 36;

    // Actions envoyées par l'écran.
    public static final int ACTION_QTE_START = 0;
    public static final int ACTION_QTE_SUCCESS = 1;
    public static final int ACTION_QTE_FAIL = 2;

    // Positions dans l'écran (partagées avec MachineScreen).
    public static final int WIDTH = 230;
    public static final int INPUT_X = 30;
    public static final int OUTPUT_X = 146;
    public static final int MACHINE_Y = 22;
    public static final int LIST_Y = 88;
    public static final int INV_X = 34;
    public static final int INV_Y = 166;

    private StationConfig config;
    private final StationBlockEntity station; // null côté client
    private final ContainerData data;
    /** Mini-jeu lancé par le joueur : recette concernée et heure de début (côté serveur). */
    private int qteRecipe = -1;
    private long qteStart = 0;

    /** Côté client : les recettes arrivent ensuite par paquet. */
    public MachineMenu(int id, Inventory inventory) {
        this(id, inventory, null, new StationConfig("Station"), new SimpleContainer(StationBlockEntity.SLOTS),
                new SimpleContainerData(3));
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

        for (int i = 0; i < StationBlockEntity.INPUTS; i++) {
            addSlot(new Slot(machine, i, INPUT_X + (i % 3) * 18, MACHINE_Y + (i / 3) * 18));
        }
        for (int i = 0; i < StationBlockEntity.SLOTS - StationBlockEntity.FIRST_OUTPUT; i++) {
            addSlot(new Slot(machine, StationBlockEntity.FIRST_OUTPUT + i,
                    OUTPUT_X + (i % 3) * 18, MACHINE_Y + (i / 3) * 18) {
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

    /** Index de la recette qui attend son mini-jeu (-1 = aucune). */
    public int waitingQte() {
        return data.get(2) - 1;
    }

    /** Actions du mini-jeu. Exécuté côté serveur. */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (station == null) return false;
        long now = player.level().getGameTime();
        switch (id) {
            case ACTION_QTE_START -> {
                if (station.waitingQte() < 0) return false;
                qteRecipe = station.waitingQte();
                qteStart = now;
                return true;
            }
            case ACTION_QTE_SUCCESS -> {
                // Un mini-jeu dure au moins une seconde : une réponse plus rapide est refusée.
                if (qteRecipe < 0 || now - qteStart < 20) return false;
                station.qteSucceeded(qteRecipe);
                qteRecipe = -1;
                player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                        SoundSource.PLAYERS, 0.5F, 1.6F);
                return true;
            }
            case ACTION_QTE_FAIL -> {
                fail(player);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private void fail(Player player) {
        if (qteRecipe < 0 || station == null) return;
        station.qteFailed(qteRecipe);
        qteRecipe = -1;
        player.displayClientMessage(Component.literal("Raté… les ingrédients sont perdus."), true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 0.7F, 0.9F);
    }

    /** Fermer le menu pendant un mini-jeu compte comme un échec. */
    @Override
    public void removed(Player player) {
        super.removed(player);
        fail(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index < PLAYER_START) {
            if (!moveItemStackTo(stack, PLAYER_START, PLAYER_END, true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, 0, StationBlockEntity.INPUTS, false)) {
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
