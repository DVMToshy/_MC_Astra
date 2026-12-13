package fr.pandoramc.station;

import java.util.Arrays;
import java.util.List;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

/**
 * Une recette de station : jusqu'à 3 items d'entrée, 1 item de sortie et une durée.
 * En mode Échange la durée est ignorée (l'échange est immédiat).
 */
public class StationRecipe {
    public static final int INPUTS = 3;
    /** Durée maximale réglable, en secondes (1 heure). */
    public static final int MAX_SECONDS = 3600;

    public final ItemStack[] inputs = new ItemStack[INPUTS];
    public ItemStack output = ItemStack.EMPTY;
    public int seconds = 0;

    public StationRecipe() {
        Arrays.fill(inputs, ItemStack.EMPTY);
    }

    public List<ItemStack> inputList() {
        return Arrays.asList(inputs);
    }

    public boolean hasAnyInput() {
        for (ItemStack stack : inputs) if (!stack.isEmpty()) return true;
        return false;
    }

    /** Une recette est affichée dès qu'elle a un item de sortie. */
    public boolean isUsable() {
        return !output.isEmpty();
    }

    /** Une machine a besoin d'au moins une entrée, sinon elle produirait à l'infini. */
    public boolean isUsableByMachine() {
        return isUsable() && hasAnyInput();
    }

    /** Durée en ticks (20 par seconde), au moins 1. */
    public int ticks() {
        return Math.max(1, seconds * 20);
    }

    public void clear() {
        Arrays.fill(inputs, ItemStack.EMPTY);
        output = ItemStack.EMPTY;
        seconds = 0;
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (ItemStack stack : inputs) list.add(stack.saveOptional(registries));
        tag.put("Inputs", list);
        tag.put("Output", output.saveOptional(registries));
        tag.putInt("Seconds", seconds);
        return tag;
    }

    public static StationRecipe load(CompoundTag tag, HolderLookup.Provider registries) {
        StationRecipe recipe = new StationRecipe();
        ListTag list = tag.getList("Inputs", Tag.TAG_COMPOUND);
        for (int i = 0; i < INPUTS && i < list.size(); i++) {
            recipe.inputs[i] = ItemStack.parseOptional(registries, list.getCompound(i));
        }
        recipe.output = ItemStack.parseOptional(registries, tag.getCompound("Output"));
        recipe.seconds = Math.clamp(tag.getInt("Seconds"), 0, MAX_SECONDS);
        return recipe;
    }

    public void write(RegistryFriendlyByteBuf buf) {
        for (ItemStack stack : inputs) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
        ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, output);
        buf.writeVarInt(seconds);
    }

    public static StationRecipe read(RegistryFriendlyByteBuf buf) {
        StationRecipe recipe = new StationRecipe();
        for (int i = 0; i < INPUTS; i++) recipe.inputs[i] = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        recipe.output = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        recipe.seconds = buf.readVarInt();
        return recipe;
    }

    // --- Vérification et retrait des items demandés -------------------------------------

    /** Vrai si {@code pool} contient tous les items demandés (en additionnant les piles). */
    public static boolean canAfford(List<ItemStack> required, List<ItemStack> pool) {
        for (ItemStack wanted : required) {
            if (wanted.isEmpty()) continue;
            int need = 0;
            for (ItemStack other : required) {
                if (!other.isEmpty() && ItemStack.isSameItemSameComponents(other, wanted)) need += other.getCount();
            }
            int have = 0;
            for (ItemStack stack : pool) {
                if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, wanted)) have += stack.getCount();
            }
            if (have < need) return false;
        }
        return true;
    }

    /** Retire de {@code pool} les items demandés. Appeler {@link #canAfford} avant. */
    public static void consume(List<ItemStack> required, List<ItemStack> pool) {
        for (ItemStack wanted : required) {
            if (wanted.isEmpty()) continue;
            int left = wanted.getCount();
            for (ItemStack stack : pool) {
                if (left <= 0) break;
                if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, wanted)) {
                    int taken = Math.min(left, stack.getCount());
                    stack.shrink(taken);
                    left -= taken;
                }
            }
        }
    }
}
