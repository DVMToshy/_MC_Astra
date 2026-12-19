package fr.pandoramc.faction;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Les factions, gardées dans la sauvegarde du monde (en JSON) : elles survivent aux redémarrages. */
public class FactionData extends SavedData {
    private static final String NAME = "pandoramc_factions";
    private String json = "";

    static FactionData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(FactionData::new, FactionData::load, null), NAME);
    }

    String json() {
        return json;
    }

    void store(String state) {
        json = state;
        setDirty();
    }

    private static FactionData load(CompoundTag tag, HolderLookup.Provider registries) {
        FactionData data = new FactionData();
        data.json = tag.getString("Factions");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("Factions", json);
        return tag;
    }
}
