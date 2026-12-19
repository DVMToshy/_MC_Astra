package fr.pandoramc.tableau;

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

/**
 * Feuilles punaisées sur un tableau. Positions en pixels dans le repère du modèle tourné vers le nord :
 * x, y = centre de la feuille sur la face avant, z = profondeur de la surface touchée (planche ou tôle).
 */
public class TableauBlockEntity extends BlockEntity {
    public static final int MAX = 80;
    /** Taille d'une feuille sur le tableau, en pixels. */
    public static final float W = 4.4F, H = 5.7F;

    public record Sheet(ItemStack stack, float x, float y, float z, float angle) {}

    private final List<Sheet> sheets = new ArrayList<>();

    public TableauBlockEntity(BlockPos pos, BlockState state) {
        super(Tableaux.TABLEAU.get(), pos, state);
    }

    public List<Sheet> sheets() {
        return sheets;
    }

    /** Le point visé est sur la face avant du tableau (pas sur le toit, les pieds ou le dos). */
    static boolean onFront(float[] p) {
        return p[2] < 6.2F && p[2] > 4.5F && p[1] > 10 && p[1] < 46 && p[0] > -16 && p[0] < 32;
    }

    public boolean pin(ItemStack stack, float[] p, float random) {
        if (sheets.size() >= MAX) return false;
        // Feuille centrée sous le point visé, un peu en dessous pour que la punaise soit là où on clique.
        float x = Math.max(-15.5F + W / 2, Math.min(31.5F - W / 2, p[0]));
        float y = Math.max(12F + H / 2, Math.min(44.5F - H / 2, p[1] - H / 2 + 0.6F));
        float angle = (random - 0.5F) * 12F;
        sheets.add(new Sheet(stack, x, y, p[2], angle));
        changed();
        return true;
    }

    /** La feuille du dessus qui couvre le point visé, ou -1. */
    public int at(float[] p) {
        for (int i = sheets.size() - 1; i >= 0; i--) {
            Sheet s = sheets.get(i);
            if (Math.abs(p[0] - s.x()) <= W / 2 + 0.2F && Math.abs(p[1] - s.y()) <= H / 2 + 0.2F && p[2] < s.z() + 0.3F) return i;
        }
        return -1;
    }

    public ItemStack unpin(int i) {
        ItemStack stack = sheets.remove(i).stack();
        changed();
        return stack;
    }

    public List<ItemStack> drops() {
        List<ItemStack> out = new ArrayList<>();
        for (Sheet s : sheets) out.add(s.stack().copy());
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
        for (Sheet s : sheets) {
            CompoundTag t = new CompoundTag();
            t.put("Item", s.stack().save(registries));
            t.putFloat("X", s.x());
            t.putFloat("Y", s.y());
            t.putFloat("Z", s.z());
            t.putFloat("Angle", s.angle());
            list.add(t);
        }
        tag.put("Feuilles", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        sheets.clear();
        ListTag list = tag.getList("Feuilles", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            ItemStack stack = ItemStack.parseOptional(registries, t.getCompound("Item"));
            if (stack.isEmpty()) continue;
            sheets.add(new Sheet(stack, t.getFloat("X"), t.getFloat("Y"), t.getFloat("Z"), t.getFloat("Angle")));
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
