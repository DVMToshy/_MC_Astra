package fr.pandoramc.loot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Catégories de loot créées en jeu, gardées dans la sauvegarde du monde (en JSON). */
public class LootData extends SavedData {
    private static final String NAME = "pandoramc_loot";
    private String json = "";

    static LootData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(LootData::new, LootData::load, null), NAME);
    }

    String state() {
        return json;
    }

    void store(String state) {
        json = state;
        setDirty();
    }

    private static LootData load(CompoundTag tag, HolderLookup.Provider registries) {
        LootData data = new LootData();
        data.json = tag.getString("Categories");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("Categories", json);
        return tag;
    }
}
