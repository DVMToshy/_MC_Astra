package fr.pandoramc.content;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Modifications d'items faites en jeu, gardées dans la sauvegarde du monde (en JSON). */
public class ItemEditsData extends SavedData {
    private static final String NAME = "pandoramc_items";
    private String json = "";

    static ItemEditsData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ItemEditsData::new, ItemEditsData::load, null), NAME);
    }

    String state() {
        return json;
    }

    void store(String state) {
        json = state;
        setDirty();
    }

    private static ItemEditsData load(CompoundTag tag, HolderLookup.Provider registries) {
        ItemEditsData data = new ItemEditsData();
        data.json = tag.getString("Modifications");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("Modifications", json);
        return tag;
    }
}
