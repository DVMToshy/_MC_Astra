package fr.pandoramc.mob;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Réglages des monstres faits en jeu, gardés dans la sauvegarde du monde (en JSON). */
public class MobData extends SavedData {
    private static final String NAME = "pandoramc_mobs";
    private String json = "";

    static MobData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(MobData::new, MobData::load, null), NAME);
    }

    String state() {
        return json;
    }

    void store(String state) {
        json = state;
        setDirty();
    }

    private static MobData load(CompoundTag tag, HolderLookup.Provider registries) {
        MobData data = new MobData();
        data.json = tag.getString("Reglages");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("Reglages", json);
        return tag;
    }
}
