package fr.pandoramc.cuisine;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Les ingrédients mis dans une marmite ou une poêle, dans l'ordre où on les a ajoutés. */
public class PotBlockEntity extends BlockEntity {
    private final List<ItemStack> items = new ArrayList<>();

    public PotBlockEntity(BlockPos pos, BlockState state) {
        super(Cuisine.POT.get(), pos, state);
    }

    public PotBlock.Spec spec() {
        return getBlockState().getBlock() instanceof PotBlock pot ? pot.spec() : null;
    }

    public int size() {
        return items.size();
    }

    public List<ItemStack> items() {
        return items;
    }

    void add(ItemStack stack) {
        items.add(stack);
        changed();
    }

    ItemStack removeLast() {
        ItemStack out = items.remove(items.size() - 1);
        changed();
        return out;
    }

    List<ItemStack> clear() {
        List<ItemStack> out = new ArrayList<>(items);
        items.clear();
        if (!out.isEmpty()) changed();
        return out;
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        for (ItemStack stack : items) if (!stack.isEmpty()) list.add(stack.save(registries));
        tag.put("Ingredients", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear();
        ListTag list = tag.getList("Ingredients", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            ItemStack stack = ItemStack.parseOptional(registries, list.getCompound(i));
            if (!stack.isEmpty()) items.add(stack);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
