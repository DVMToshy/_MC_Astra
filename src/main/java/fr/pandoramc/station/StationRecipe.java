package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.food.Expiry;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

/**
 * Une recette : autant d'items donnés que voulu → autant d'items obtenus que voulu,
 * une durée et, pour une station, un mini-jeu (QTE) à réussir.
 * Pour un PNJ marchand, la durée et le QTE sont ignorés : l'achat est immédiat.
 */
public class StationRecipe {
    /** Durée maximale, en secondes (limite technique de l'affichage : ~9 h). */
    public static final int MAX_SECONDS = 32000;
    /** Prix maximal d'un article : 1 million de dollars (en centimes). */
    public static final long MAX_PRICE = 100_000_000L;

    /** Mini-jeux possibles pour une station. */
    public static final int QTE_NONE = 0;
    public static final int QTE_STRIKE = 1;   // Frappe : arrêter le curseur dans la zone
    public static final int QTE_SEQUENCE = 2; // Séquence : taper les touches dans l'ordre
    public static final int QTE_BALANCE = 3;  // Équilibre : garder la jauge dans la zone
    public static final int QTE_COUNT = 4;
    public static final String[] QTE_IDS = {"none", "frappe", "sequence", "equilibre"};
    public static final String[] QTE_NAMES = {"Aucun", "Frappe", "Séquence", "Équilibre"};

    /** Items non vides, dans l'ordre. */
    public final List<ItemStack> inputs = new ArrayList<>();
    public final List<ItemStack> outputs = new ArrayList<>();
    public int seconds = 0;
    public int qte = QTE_NONE;
    /** Prix en centimes de dollar (PNJ marchand). 0 = pas d'argent demandé. */
    public long price = 0;
    /** PNJ relié à une faction : nombre de ventes possibles avant rupture (réapprovisionné par ses membres). */
    public int stock = 0;

    public StationRecipe copy() {
        StationRecipe copy = new StationRecipe();
        for (ItemStack stack : inputs) copy.inputs.add(stack.copy());
        for (ItemStack stack : outputs) copy.outputs.add(stack.copy());
        copy.seconds = seconds;
        copy.qte = qte;
        copy.price = price;
        copy.stock = stock;
        return copy;
    }

    public List<ItemStack> side(boolean output) {
        return output ? outputs : inputs;
    }

    /** Une recette est proposée dès qu'elle donne au moins un item. */
    public boolean isUsable() {
        return !outputs.isEmpty();
    }

    /** Une machine a besoin d'au moins une entrée, sinon elle produirait à l'infini. */
    public boolean isUsableByMachine() {
        return isUsable() && !inputs.isEmpty();
    }

    /** Recette totalement vide (supprimée à la fermeture du menu de configuration). */
    public boolean isBlank() {
        return inputs.isEmpty() && outputs.isEmpty() && price == 0;
    }

    /** Durée en ticks (20 par seconde), au moins 1. */
    public int ticks() {
        return Math.max(1, seconds * 20);
    }

    public static String qteId(int qte) {
        return QTE_IDS[Math.floorMod(qte, QTE_COUNT)];
    }

    public static int qteFromId(String id) {
        for (int i = 0; i < QTE_COUNT; i++) if (QTE_IDS[i].equals(id)) return i;
        return QTE_NONE;
    }

    // --- Sauvegarde et réseau -----------------------------------------------------------

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("Inputs", saveList(inputs, registries));
        tag.put("Outputs", saveList(outputs, registries));
        tag.putInt("Seconds", seconds);
        tag.putInt("Qte", qte);
        if (price > 0) tag.putLong("Price", price);
        if (stock > 0) tag.putInt("Stock", stock);
        return tag;
    }

    private static ListTag saveList(List<ItemStack> stacks, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (ItemStack stack : stacks) if (!stack.isEmpty()) list.add(stack.save(registries));
        return list;
    }

    private static void loadList(ListTag list, List<ItemStack> into, HolderLookup.Provider registries) {
        for (int i = 0; i < list.size(); i++) {
            ItemStack stack = ItemStack.parseOptional(registries, list.getCompound(i));
            if (!stack.isEmpty()) into.add(stack);
        }
    }

    public static StationRecipe load(CompoundTag tag, HolderLookup.Provider registries) {
        StationRecipe recipe = new StationRecipe();
        loadList(tag.getList("Inputs", Tag.TAG_COMPOUND), recipe.inputs, registries);
        loadList(tag.getList("Outputs", Tag.TAG_COMPOUND), recipe.outputs, registries);
        if (tag.contains("Output")) { // ancien format (v0.1.8) : une seule sortie
            ItemStack old = ItemStack.parseOptional(registries, tag.getCompound("Output"));
            if (!old.isEmpty()) recipe.outputs.add(old);
        }
        recipe.seconds = Math.clamp(tag.getInt("Seconds"), 0, MAX_SECONDS);
        recipe.qte = Math.clamp(tag.getInt("Qte"), 0, QTE_COUNT - 1);
        recipe.price = Math.clamp(tag.getLong("Price"), 0L, MAX_PRICE);
        recipe.stock = Math.max(0, tag.getInt("Stock"));
        return recipe;
    }

    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(inputs.size());
        for (ItemStack stack : inputs) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
        buf.writeVarInt(outputs.size());
        for (ItemStack stack : outputs) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
        buf.writeVarInt(seconds);
        buf.writeVarInt(qte);
        buf.writeVarLong(price);
        buf.writeVarInt(stock);
    }

    public static StationRecipe read(RegistryFriendlyByteBuf buf) {
        StationRecipe recipe = new StationRecipe();
        int in = buf.readVarInt();
        for (int i = 0; i < in; i++) recipe.inputs.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
        int out = buf.readVarInt();
        for (int i = 0; i < out; i++) recipe.outputs.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
        recipe.seconds = buf.readVarInt();
        recipe.qte = buf.readVarInt();
        recipe.price = buf.readVarLong();
        recipe.stock = buf.readVarInt();
        return recipe;
    }

    // --- Vérification, retrait et ajout d'items ------------------------------------------

    /** Même item, en ignorant la date de péremption (un pain reste un pain). */
    public static boolean same(ItemStack a, ItemStack b) {
        return Expiry.sameIgnoringExpiry(a, b);
    }

    /** Vrai si {@code pool} contient tous les items demandés (en additionnant les piles). */
    public static boolean canAfford(List<ItemStack> required, List<ItemStack> pool) {
        for (ItemStack wanted : required) {
            if (wanted.isEmpty()) continue;
            int need = 0;
            for (ItemStack other : required) {
                if (!other.isEmpty() && same(other, wanted)) need += other.getCount();
            }
            int have = 0;
            for (ItemStack stack : pool) {
                if (!stack.isEmpty() && same(stack, wanted)) have += stack.getCount();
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
                if (!stack.isEmpty() && same(stack, wanted)) {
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
