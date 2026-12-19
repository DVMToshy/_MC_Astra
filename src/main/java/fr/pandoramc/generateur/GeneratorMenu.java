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
 * Interface du générateur : case 0 = jerrican, puis l'inventaire du joueur (9-35 puis 0-8). Les données suivies
 * (carburant, réservoir, conso, usure, état) arrivent par {@link ContainerData}. Places décidées par l'écran.
 */
public class GeneratorMenu extends AbstractContainerMenu {
    public static final int FUEL = 0, CAP = 1, CONSO = 2, USURE = 3, ETAT = 4, USURE_H = 5, DATA = 6;
    public static final int SIZE = 1;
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
        for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
        addDataSlots(data);
    }

    public int get(int i) {
        return data.get(i);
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
        else if (Carburant.isFuel(stack)) moved = moveItemStackTo(stack, 0, SIZE, false);
        else return ItemStack.EMPTY;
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
