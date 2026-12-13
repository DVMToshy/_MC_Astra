package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

/**
 * Une recette : jusqu'à 4 items donnés → jusqu'à 4 items obtenus, et une durée (machines).
 * Pour un PNJ marchand, la durée est ignorée : l'échange est immédiat.
 */
public class StationRecipe {
    public static final int INPUTS = 4;
    public static final int OUTPUTS = 4;
    /** Durée maximale, en secondes (limite technique de l'affichage : ~9 h). */
    public static final int MAX_SECONDS = 32000;

    public final ItemStack[] inputs = new ItemStack[INPUTS];
    public final ItemStack[] outputs = new ItemStack[OUTPUTS];
    public int seconds = 0;

    public StationRecipe() {
        Arrays.fill(inputs, ItemStack.EMPTY);
        Arrays.fill(outputs, ItemStack.EMPTY);
    }

    public StationRecipe copy() {
        StationRecipe copy = new StationRecipe();
        for (int i = 0; i < INPUTS; i++) copy.inputs[i] = inputs[i].copy();
        for (int i = 0; i < OUTPUTS; i++) copy.outputs[i] = outputs[i].copy();
        copy.seconds = seconds;
        return copy;
    }

    public List<ItemStack> inputList() {
        return Arrays.asList(inputs);
    }

    public List<ItemStack> outputList() {
        return Arrays.asList(outputs);
    }

    private static boolean any(ItemStack[] stacks) {
        for (ItemStack stack : stacks) if (!stack.isEmpty()) return true;
        return false;
    }

    /** Une recette est proposée dès qu'elle donne au moins un item. */
    public boolean isUsable() {
        return any(outputs);
    }

    /** Une machine a besoin d'au moins une entrée, sinon elle produirait à l'infini. */
    public boolean isUsableByMachine() {
        return isUsable() && any(inputs);
    }

    /** Recette totalement vide (supprimée à la fermeture du menu de configuration). */
    public boolean isBlank() {
        return !any(inputs) && !any(outputs);
    }

    /** Durée en ticks (20 par seconde), au moins 1. */
    public int ticks() {
        return Math.max(1, seconds * 20);
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("Inputs", saveList(inputs, registries));
        tag.put("Outputs", saveList(outputs, registries));
        tag.putInt("Seconds", seconds);
        return tag;
    }

    private static ListTag saveList(ItemStack[] stacks, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (ItemStack stack : stacks) list.add(stack.saveOptional(registries));
        return list;
    }

    private static void loadList(ListTag list, ItemStack[] into, HolderLookup.Provider registries) {
        for (int i = 0; i < into.length && i < list.size(); i++) {
            into[i] = ItemStack.parseOptional(registries, list.getCompound(i));
        }
    }

    public static StationRecipe load(CompoundTag tag, HolderLookup.Provider registries) {
        StationRecipe recipe = new StationRecipe();
        loadList(tag.getList("Inputs", Tag.TAG_COMPOUND), recipe.inputs, registries);
        loadList(tag.getList("Outputs", Tag.TAG_COMPOUND), recipe.outputs, registries);
        if (tag.contains("Output")) { // ancien format (v0.1.8) : une seule sortie
            recipe.outputs[0] = ItemStack.parseOptional(registries, tag.getCompound("Output"));
        }
        recipe.seconds = Math.clamp(tag.getInt("Seconds"), 0, MAX_SECONDS);
        return recipe;
    }

    public void write(RegistryFriendlyByteBuf buf) {
        for (ItemStack stack : inputs) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
        for (ItemStack stack : outputs) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
        buf.writeVarInt(seconds);
    }

    public static StationRecipe read(RegistryFriendlyByteBuf buf) {
        StationRecipe recipe = new StationRecipe();
        for (int i = 0; i < INPUTS; i++) recipe.inputs[i] = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        for (int i = 0; i < OUTPUTS; i++) recipe.outputs[i] = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        recipe.seconds = buf.readVarInt();
        return recipe;
    }

    // --- Vérification, retrait et ajout d'items ------------------------------------------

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

    /**
     * Range les items {@code stacks} dans les emplacements {@code slots}.
     * Avec {@code simulate}, ne modifie rien et dit seulement si tout rentre.
     */
    public static boolean insertAll(List<ItemStack> stacks, List<ItemStack> slots, boolean simulate) {
        List<ItemStack> target = slots;
        if (simulate) {
            target = new ArrayList<>();
            for (ItemStack stack : slots) target.add(stack.copy());
        }
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            int left = stack.getCount();
            for (ItemStack slot : target) {
                if (left <= 0) break;
                if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, stack)) {
                    int moved = Math.min(left, slot.getMaxStackSize() - slot.getCount());
                    if (moved > 0) {
                        slot.grow(moved);
                        left -= moved;
                    }
                }
            }
            for (int i = 0; i < target.size() && left > 0; i++) {
                if (target.get(i).isEmpty()) {
                    int moved = Math.min(left, stack.getMaxStackSize());
                    target.set(i, stack.copyWithCount(moved));
                    left -= moved;
                }
            }
            if (left > 0) return false;
        }
        return true;
    }
}
