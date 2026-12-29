package fr.pandoramc.generateur;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Interface du générateur : case 0 = jerrican, une case par {@link Piece}, puis l'inventaire du joueur (9-35 puis 0-8). Les données suivies
 * (carburant, réservoir, conso, usure, état) arrivent par {@link ContainerData}. Places décidées par l'écran.
 */
public class GeneratorMenu extends AbstractContainerMenu {
    public static final int FUEL = 0, CAP = 1, CONSO = 2, USURE = 3, ETAT = 4, CUVES = 5, CUVE = 6, CUVE_MAX = 7, VERROU = 8, MODELE = 9, DATA = 13;
    /** Pour l'amélioration : cases qui gênent le générateur plus grand, portée, consommation du moteur seul. */
    public static final int GENE = 10, PORTEE = 11, MOTEUR = 12;
    /** Boutons de l'amélioration : voir la place, puis {@code AMELIORER} + numéro de la taille voulue. */
    public static final int PLACE = 2, AMELIORER = 10;
    public static final int SIZE = 1 + Piece.values().length;
    private final Container box;
    private final ContainerData data;
    private final ServerLevel level;
    private final BlockPos pos;

    public static GeneratorMenu client(int id, Inventory inventory) {
        return new GeneratorMenu(id, inventory, new SimpleContainer(SIZE), new SimpleContainerData(DATA), null, BlockPos.ZERO);
    }

    public GeneratorMenu(int id, Inventory inventory, Container box, ContainerData data, ServerLevel level, BlockPos pos) {
        super(Carburant.MENU.get(), id);
        this.box = box;
        this.data = data;
        this.level = level;
        this.pos = pos;
        addSlot(new Slot(box, 0, 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return Carburant.isFuel(stack);
            }
        });
        for (Piece p : Piece.values()) addSlot(new Slot(box, p.slot(), 0, 0) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return !verrou() && p.est(stack);
            }

            @Override
            public boolean mayPickup(Player player) {
                return !verrou();
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        });
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
        addDataSlots(data);
    }

    public int get(int i) {
        return data.get(i);
    }

    /** Ce joueur n'a pas le droit de toucher au moteur. */
    private boolean verrou() {
        return data.get(VERROU) != 0;
    }

    /** Les pièces montées, un bit par pièce. */
    public int pieces() {
        int bits = 0;
        for (Piece p : Piece.values()) if (slots.get(p.slot()).hasItem()) bits |= 1 << p.ordinal();
        return bits;
    }

    public Modele modele() {
        return Modele.values()[Math.clamp(data.get(MODELE), 0, Modele.values().length - 1)];
    }

    public double fuel() {
        return data.get(FUEL) / 10.0;
    }

    public double usure() {
        return data.get(USURE) / 10.0;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (level != null && player instanceof ServerPlayer sp) Carburant.button(sp, level, pos, id);
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        boolean moved;
        if (index < SIZE) moved = moveItemStackTo(stack, SIZE, slots.size(), true);
        else moved = moveItemStackTo(stack, 0, SIZE, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        if (level == null) return true;
        return player.level() == level && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 100
                && level.getBlockState(pos).getBlock() instanceof GeneratorBlock;
    }
}
