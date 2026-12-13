package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;

/**
 * Tout ce qu'un admin règle sur une station : son nom, son mode et ses recettes.
 * Sauvegardé avec le monde (côté serveur) et envoyé au joueur quand il ouvre la station.
 */
public class StationConfig {
    public static final int MAX_RECIPES = 8;
    public static final int MAX_NAME_LENGTH = 48;

    /** Échange : le joueur clique une offre, paie avec son inventaire et reçoit l'item tout de suite. */
    public static final int MODE_TRADE = 0;
    /** Machine : on pose les items dans la station, elle les transforme après la durée réglée. */
    public static final int MODE_MACHINE = 1;

    public String name = "Station";
    public int mode = MODE_TRADE;
    public final List<StationRecipe> recipes = new ArrayList<>();

    public StationConfig() {
        for (int i = 0; i < MAX_RECIPES; i++) recipes.add(new StationRecipe());
    }

    public boolean isMachine() {
        return mode == MODE_MACHINE;
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putInt("Mode", mode);
        ListTag list = new ListTag();
        for (StationRecipe recipe : recipes) list.add(recipe.save(registries));
        tag.put("Recipes", list);
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("Name")) name = tag.getString("Name");
        mode = tag.getInt("Mode") == MODE_MACHINE ? MODE_MACHINE : MODE_TRADE;
        ListTag list = tag.getList("Recipes", Tag.TAG_COMPOUND);
        for (int i = 0; i < MAX_RECIPES; i++) {
            recipes.set(i, i < list.size() ? StationRecipe.load(list.getCompound(i), registries) : new StationRecipe());
        }
    }

    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(name, MAX_NAME_LENGTH * 4);
        buf.writeVarInt(mode);
        for (StationRecipe recipe : recipes) recipe.write(buf);
    }

    public static StationConfig read(RegistryFriendlyByteBuf buf) {
        StationConfig config = new StationConfig();
        config.name = buf.readUtf(MAX_NAME_LENGTH * 4);
        config.mode = buf.readVarInt();
        for (int i = 0; i < MAX_RECIPES; i++) config.recipes.set(i, StationRecipe.read(buf));
        return config;
    }
}
